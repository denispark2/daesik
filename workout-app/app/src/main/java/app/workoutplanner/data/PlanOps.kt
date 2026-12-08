package app.workoutplanner.data

import android.content.Context
import app.workoutplanner.planner.DoneRecord
import app.workoutplanner.planner.PlanJson
import app.workoutplanner.planner.PlanRequest
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.WeekPlan
import app.workoutplanner.planner.def
import app.workoutplanner.planner.mergeHistory
import app.workoutplanner.planner.planWeek
import app.workoutplanner.planner.sessionChanges
import app.workoutplanner.reminder.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * 저장된 계획을 고치는 작업. 화면(WorkoutModel)과 화면 밖(알림 버튼·자동 확인·아침 날씨)이 같이 씀.
 * 화면 밖에서 바꾼 것은 앱을 열면 WorkoutModel.reload() 로 다시 읽음.
 */
object PlanOps {
    private val AT: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d HH:mm")

    fun key(s: PlannedSession) = "${s.start}|${s.activity}"

    fun thisWeek(): LocalDate = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** 계획 속 '완료' 칸 → 엔진에 넣을 기록 (기록 시간 = 칸 길이 - 보정). */
    fun doneOf(p: WeekPlan?, rules: Rules): List<DoneRecord> = p?.sessions.orEmpty().filter { it.done }.map {
        DoneRecord(it.activity, it.start, (it.minutes - rules.recordPaddingMinutes).coerceAtLeast(0), it.part)
    }

    suspend fun compute(
        r: Rules, week: LocalDate, done: List<DoneRecord>, replanFrom: LocalDateTime?, previous: List<PlannedSession>?,
        snap: Snapshot,
    ): WeekPlan = withContext(Dispatchers.Default) {
        val weather = snap.weather?.hours.orEmpty()
        planWeek(PlanRequest(r, week, weather = weather, done = done, replanFrom = replanFrom, previous = previous))
    }

    /** 계획 저장 + 한 운동 모으기 + 알림 다시 걸기 (지난번 건 알림 번호는 저장소에서 읽음). */
    suspend fun commit(ctx: Context, p: WeekPlan, rules: Rules): WeekPlan {
        val store = Store(ctx)
        val snap = store.read()
        // 주가 바뀌어 새 계획으로 덮기 전에 지난주 한 것도 모아 둠
        store.writeHistory(mergeHistory(mergeHistory(snap.history, snap.plan), p))
        store.writePlan(p)
        store.writeAlarms(Reminders.schedule(ctx, p.sessions, rules, snap.alarms))
        return p
    }

    /**
     * from 이후만 다시 짬. 지난 칸 중 못 한 것은 그대로 남김 (이번 주 화면에서 '못 함'으로 보이게).
     * dropTodayFrom 이 있으면 그날 칸은 뺌 ('오늘은 못 해요').
     * 다시 짠 계획은 바로 쓰지 않고 '고르는 중'으로 저장 → [이걸로 바꾸기](accept) / [지금 계획 유지](keep).
     * onlyIfChanged: 남은 칸이 하나도 안 바뀌면 저장 안 하고 null (날씨 확인용).
     */
    suspend fun replan(
        ctx: Context, from: LocalDateTime, cause: String, rules: Rules?, dropTodayFrom: LocalDate?,
        onlyIfChanged: Boolean = false,
    ): Replan? {
        val store = Store(ctx)
        val snap = store.read()
        val old = snap.plan ?: return null
        val r = rules ?: snap.rules ?: return null
        val previous = old.sessions.filter { !it.done }
        val beforeFrom = dropTodayFrom?.atStartOfDay() ?: from
        val result = compute(r, thisWeek(), doneOf(old, r), replanFrom = from, previous = previous, snap = snap)
        val missed = previous.filter { it.start < beforeFrom }
        val sessions = (missed + result.sessions).sortedBy { it.start }
        val before = previous.filter { it.start >= beforeFrom }
        val after = sessions.filter { !it.done && it.start >= beforeFrom }
        if (onlyIfChanged && before.map { it.start to it.activity } == after.map { it.start to it.activity }) return null
        val proposed = result.copy(sessions = sessions)
        store.writePending(PendingReplan(from.toString(), dropTodayFrom?.toString(), base = old, proposed = proposed))
        val rp = Replan(
            at = LocalDateTime.now().format(AT),
            cause = cause,
            before = before,
            after = proposed.sessions.filter { !it.done },
            reasons = proposed.reasons,
            changes = sessionChanges(before, after, r, snap.weather?.hours.orEmpty(), cause, dropTodayFrom),
        )
        store.writeReplan(rp)
        return rp
    }

    /** 고르는 중인 다시 짠 계획이 지난주 것이면 버림. */
    suspend fun dropStalePending(ctx: Context) {
        val store = Store(ctx)
        val p = store.read().pending ?: return
        if (p.proposed.weekStart != thisWeek()) store.writePending(null)
    }

    enum class Accept { APPLIED, REPLANNED_AGAIN, NOTHING }

    /**
     * [이걸로 바꾸기]. 다시 짠 뒤 계획이 그대로면 바로 바꿈.
     * 그사이 계획이 바뀌었으면(운동 완료 표시 등) 지금 계획으로 같은 조건에서 다시 짜서 다시 물음.
     */
    suspend fun accept(ctx: Context): Accept {
        val store = Store(ctx)
        val snap = store.read()
        val p = snap.pending ?: return Accept.NOTHING
        val rp = snap.replan
        val r = snap.rules ?: DefaultRules.rules
        if (p.proposed.weekStart != thisWeek()) {
            store.writePending(null)
            return Accept.NOTHING
        }
        val current = snap.plan
        if (current != null && PlanJson.toJson(current) != PlanJson.toJson(p.base)) {
            val from = maxOf(LocalDateTime.parse(p.from), LocalDateTime.now())
            replan(ctx, from, rp?.cause ?: "다시 짜기", r, p.dropTodayFrom?.let(LocalDate::parse))
            return Accept.REPLANNED_AGAIN
        }
        commit(ctx, p.proposed, r)
        // 바뀐 칸 이유를 남김. 전에 바뀐 칸도 이번 계획에 그대로 있으면 이유 유지
        val fresh = rp?.changes.orEmpty()
        store.writeChanges(fresh + snap.changes.filter { c -> fresh.none { it.start == c.start } && p.proposed.sessions.any(c::isFor) })
        store.writePending(null)
        rp?.let { store.writeReplan(it.copy(decision = "바꿈")) }
        return Accept.APPLIED
    }

    /** [지금 계획 유지]. 다시 짠 계획은 버림. */
    suspend fun keep(ctx: Context) {
        val store = Store(ctx)
        val rp = store.read().replan
        store.writePending(null)
        rp?.let { if (it.decision == null) store.writeReplan(it.copy(decision = "유지")) }
    }

    /**
     * 그 칸을 '함'으로. actual 이 있으면 다른 종목으로 바꿔서 한 것. 저장된 계획을 새로 읽어 그 칸만 바꿈
     * → 직접 표시와 워치 기록이 겹쳐도 한 번만 셈 (이미 '함'이면 그대로 둠).
     */
    suspend fun markDone(ctx: Context, key: String, actual: String? = null, fromWatch: Boolean = false) {
        val store = Store(ctx)
        val snap = store.read()
        val plan = snap.plan ?: return
        if (plan.sessions.none { key(it) == key && !it.done }) return
        val sessions = plan.sessions.map {
            if (key(it) == key) {
                if (actual == null) it.copy(done = true)
                else it.copy(done = true, activity = actual, part = null, name = (snap.rules ?: DefaultRules.rules).def(actual).name)
            } else it
        }
        store.addChecked(key)
        if (fromWatch) store.addFromWatch(if (actual == null) key else "${key.substringBefore('|')}|$actual")
        if (snap.started?.key == key) store.writeStarted(null)
        commit(ctx, plan.copy(sessions = sessions), snap.rules ?: DefaultRules.rules)
    }

    suspend fun skip(ctx: Context, key: String) = Store(ctx).addChecked(key)
}
