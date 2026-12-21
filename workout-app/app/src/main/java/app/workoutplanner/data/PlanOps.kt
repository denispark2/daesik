package app.workoutplanner.data

import android.content.Context
import app.workoutplanner.health.HealthRecords
import app.workoutplanner.planner.DoneRecord
import app.workoutplanner.planner.PlanJson
import app.workoutplanner.planner.PlanRequest
import app.workoutplanner.planner.alternate
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.RecordMatcher
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.WeekPlan
import app.workoutplanner.planner.WorkoutRecord
import app.workoutplanner.planner.mergeHistory
import app.workoutplanner.planner.planWeek
import app.workoutplanner.planner.sessionChanges
import app.workoutplanner.planner.withSessions
import app.workoutplanner.reminder.Reminders
import androidx.core.app.NotificationManagerCompat
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.listSep
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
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
    /** 화면·알림·아침 날씨가 같은 저장소를 동시에 고치지 않게. 이 안의 함수는 부르는 쪽이 잠그고 부름 */
    val lock = Mutex()

    private val AT: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d HH:mm")

    fun key(s: PlannedSession) = "${s.start}|${s.activity}"

    fun thisWeek(): LocalDate = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** 계획 속 '완료' 칸 → 엔진에 넣을 기록 (기록 시간 = 칸 길이 - 보정). */
    fun doneOf(sessions: List<PlannedSession>, rules: Rules): List<DoneRecord> = sessions.filter { it.done }.map {
        DoneRecord(it.activity, it.start, (it.minutes - rules.recordPaddingMinutes).coerceAtLeast(0), it.part, it.record, it.name)
    }

    suspend fun compute(
        r: Rules, week: LocalDate, done: List<DoneRecord>, replanFrom: LocalDateTime?, previous: List<PlannedSession>?,
        snap: Snapshot, keep: List<PlannedSession> = emptyList(),
    ): WeekPlan = withContext(Dispatchers.Default) {
        val weather = snap.weather?.hours.orEmpty()
        val recent = mergeHistory(snap.history, snap.plan).filter { it.done && it.date < week && it.date >= week.minusDays(21) }
        planWeek(PlanRequest(Catalog.required(r), week, weather = weather, done = done, replanFrom = replanFrom, previous = previous, recent = recent, keep = keep))
    }

    /** 계획 저장 + 한 운동 모으기 + 알림 다시 걸기 (지난번 건 알림 번호는 저장소에서 읽음). */
    suspend fun commit(ctx: Context, p: WeekPlan, rules: Rules): WeekPlan {
        val store = Store(ctx)
        val snap = store.read()
        // 주가 바뀌어 새 계획으로 덮기 전에 지난주 한 것도 모아 둠
        store.writeHistory(mergeHistory(mergeHistory(snap.history, snap.plan), p))
        store.writePlan(p)
        store.writeAlarms(Reminders.schedule(ctx, p.sessions, rules, snap.alarms, snap.restDay))
        return p
    }

    /**
     * 「오늘은 쉬기」를 누름(day = 오늘) / 취소(null). 누르자마자 그날 알림을 모두 끔 — [이걸로 바꾸기]를 아직 안 골랐어도 (12/21 사용자 결정).
     */
    suspend fun rest(ctx: Context, day: LocalDate?) {
        val store = Store(ctx)
        store.writeRestDay(day)
        val snap = store.read()
        val plan = snap.plan ?: return
        store.writeAlarms(Reminders.schedule(ctx, plan.sessions, snap.rules ?: DefaultRules.rules, snap.alarms, day))
        if (day != null) NotificationManagerCompat.from(ctx).cancel(Reminders.askId(day.toString()))
    }

    /**
     * from 이후만 다시 짬. 지난 칸 중 못 한 것은 그대로 남김 (이번 주 화면에서 '못 함'으로 보이게).
     * dropTodayFrom 이 있으면 그날 칸은 뺌 ('오늘은 못 해요').
     * 다시 짠 계획은 바로 쓰지 않고 '고르는 중'으로 저장 → [이걸로 바꾸기](accept) / [지금 계획 유지](keep).
     * keepFixed: dropTodayFrom 이어도 그날 아직 안 끝난 고정 일정(수영 강습 등)은 남김 (12/14 잠 부족 쉬기 권유)
     * 오늘 쉬기로 했으면 다른 이유(날씨·설정 등)로 다시 짜도 오늘은 비워 둠 (12/21).
     * onlyIfChanged: 남은 칸이 하나도 안 바뀌면 저장 안 하고 null (날씨 확인용).
     */
    suspend fun replan(
        ctx: Context, askedFrom: LocalDateTime, cause: String, rules: Rules?, dropDay: LocalDate?,
        onlyIfChanged: Boolean = false, keepFixedOnDrop: Boolean = false,
    ): Replan? {
        val store = Store(ctx)
        val snap = store.read()
        val resting = snap.restDay?.takeIf { dropDay == null && it == LocalDate.now() }
        val dropTodayFrom = dropDay ?: resting
        val from = if (resting == null) askedFrom else maxOf(askedFrom, resting.plusDays(1).atStartOfDay())
        // 쉬기를 아직 고르는 중이면 그때 정한 대로, 이미 바꿨으면 남아 있는 오늘 고정 일정은 그대로
        val keepFixed = if (resting == null) keepFixedOnDrop else snap.pending?.takeIf { it.dropTodayFrom == resting.toString() }?.keepFixed ?: true
        val old = snap.plan ?: return null
        val r = rules ?: snap.rules ?: return null
        val previous = old.sessions.filter { !it.done }
        val beforeFrom = dropTodayFrom?.atStartOfDay() ?: from
        // 시작했지만 안 끝난 칸 (지금 하는 중일 수 있음): 그대로 두고 새 계획이 횟수·간격에 셈 (12/13: 17:00 등 칸 옆에 17:30 헬스가 또 들어감)
        val keep = if (dropTodayFrom != null) {
            if (keepFixed) previous.filter { it.fixed && it.date == dropTodayFrom && it.end > LocalDateTime.now() } else emptyList()
        } else previous.filter { it.start < from && it.end > from }
        val result = compute(r, thisWeek(), doneOf(old.sessions, r), replanFrom = from, previous = previous, snap = snap, keep = keep)
        val missed = previous.filter { it.start < beforeFrom && it !in keep }
        val sessions = (missed + result.sessions).sortedBy { it.start }
        val before = previous.filter { it.start >= beforeFrom }
        val after = sessions.filter { !it.done && it.start >= beforeFrom }
        if (onlyIfChanged && before.map { it.start to it.activity } == after.map { it.start to it.activity }) return null
        val proposed = result.copy(sessions = sessions)
        store.writePending(PendingReplan(from.toString(), dropTodayFrom?.toString(), base = old, proposed = proposed, keepFixed = keepFixed))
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
            replan(ctx, from, rp?.cause ?: tr("다시 짜기", "replan"), r, p.dropTodayFrom?.let(LocalDate::parse), keepFixedOnDrop = p.keepFixed)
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
        val snap = store.read()
        val rp = snap.replan
        store.writePending(null)
        // 쉬기를 고르다 그만둠: 오늘 뺄 운동이 지금 계획에 그대로 있음 → 쉬기를 취소하고 알림을 다시 걺
        val day = snap.restDay
        if (day != null && snap.pending?.let { p -> p.base.sessions.any { !it.done && it.date == day && it !in p.proposed.sessions } } == true) rest(ctx, null)
        rp?.let { if (it.decision == null) store.writeReplan(it.copy(decision = "유지")) }
    }

    // ---------- 삼성헬스 연동 ----------

    /** 지난 기록도 이만큼은 다시 봄 (Health Connect 는 권한을 준 날의 30일 전부터 읽을 수 있음) */
    private const val LOOK_BACK_DAYS = 28L

    /** records = 읽은 기록, added·removed = 이번에 새로 들어온 것·삼성헬스에서 지워져 취소한 것, replanned = 다른 운동으로 대신해 다시 짠 이유 */
    class Synced(val records: List<WorkoutRecord>, val added: List<PlannedSession>, val removed: List<PlannedSession>, val replanned: String? = null)

    /**
     * 삼성헬스 기록을 읽어 이번 주 계획과 지난 기록에 맞춤 (추가·시간 수정·삭제 모두). 못 읽으면 아무것도 안 바꾸고 null.
     * 앱을 열 때, 운동 끝난 뒤 확인할 때, 매일 아침 부름.
     */
    suspend fun sync(ctx: Context): Synced? {
        val store = Store(ctx)
        val snap = store.read()
        val rules = snap.rules ?: return null
        val week = thisWeek()
        val from = minOf(week, LocalDate.now().minusDays(LOOK_BACK_DAYS))
        val records = runCatching { HealthRecords.read(ctx, from.atStartOfDay(), LocalDateTime.now().plusDays(1), rules) }.getOrNull() ?: return null

        val oldPast = mergeHistory(snap.history, snap.plan).filter { it.date < week }
        val at = LocalDateTime.now()
        val past = RecordMatcher.sync(oldPast, records.filter { it.start.toLocalDate() < week }, from, rules, at).filter { it.done }
        val plan = snap.plan?.takeIf { it.weekStart == week }
        // 기록 맞춘 뒤 남은 헬스 칸 부위를 실제로 한 부위 다음 차례로 (가슴·팔 → 등 …)
        val now = plan?.let { p -> rules.alternate(RecordMatcher.sync(p.sessions, records.filter { it.start.toLocalDate() >= week }, week, rules, at), past) }.orEmpty()

        if (past != oldPast) store.writeHistory(past + snap.history.filter { it.date >= week })
        if (plan != null && now != plan.sessions) {
            commit(ctx, withSessions(rules, plan, now), rules)
            now.mapNotNull { it.record?.slot }.forEach { settled(ctx, key(it)) }
        }
        val before = (oldPast + plan?.sessions.orEmpty()).filter { it.fromHealth }
        val after = (past + now).filter { it.fromHealth }
        fun ids(l: List<PlannedSession>) = l.flatMap { it.record!!.healthIds }.toSet()
        val (had, have) = ids(before) to ids(after)

        // 계획과 다른 운동으로 이번 주 칸을 새로 대신했으면 남은 계획을 바로 다시 짜서 바꿈 (12/13 사용자 결정: 묻지 않고 바로)
        val subbedBefore = ids(plan?.sessions.orEmpty().filter { it.insteadOf != null })
        val subbed = now.filter { s -> s.insteadOf != null && s.record!!.healthIds.none { it in subbedBefore } }
        var replanned: String? = null
        if (plan != null && subbed.isNotEmpty()) {
            val cause = subbed.joinToString(listSep) { s ->
                val o = s.insteadOf!!
                tr("${Reasons.at(o)} ${Reasons.what(o)} 대신 ${shownName(s.name)}", "${shownName(s.name)} instead of ${Reasons.what(o)}, ${Reasons.at(o)}")
            }
            if (replan(ctx, at, cause, rules, dropDay = null) != null && accept(ctx) == Accept.APPLIED) replanned = cause
        }
        return Synced(
            records,
            added = after.filter { s -> s.record!!.healthIds.none { it in had } },
            removed = before.filter { s -> s.record!!.healthIds.none { it in have } },
            replanned = replanned,
        )
    }

    /** 한 것으로 정해진 칸: "했어요?" 알림과 '운동 중' 표시를 지움 */
    private suspend fun settled(ctx: Context, slotKey: String) {
        NotificationManagerCompat.from(ctx).cancel(Reminders.askId(slotKey))
        val store = Store(ctx)
        if (store.read().started?.key == slotKey) store.writeStarted(null)
    }

    // ---------- 직접 입력·취소 (삼성헬스 기록이 없을 때) ----------

    /** 그 칸을 직접 입력한 실제 시각·시간으로 '함' (이미 직접 입력한 칸이면 고침). 저장된 계획을 새로 읽어 그 칸만 바꿈 */
    suspend fun record(ctx: Context, key: String, start: LocalDateTime, minutes: Int) = edit(ctx) { rules, list ->
        val s = list.firstOrNull { key(it) == key && !it.fromHealth } ?: return@edit null
        settled(ctx, key)
        list - s + RecordMatcher.done(s, start, minutes, rules)
    }

    /** 계획에 없던 운동을 직접 입력 */
    suspend fun recordExtra(ctx: Context, activity: String, part: String?, start: LocalDateTime, minutes: Int) = edit(ctx) { rules, list ->
        list + RecordMatcher.extra(activity, start, minutes, rules, part)
    }

    /** 「부위 바꾸기」: 한 운동(삼성헬스 기록 포함)의 실제 부위를 고침. 지난주 기록이면 모아 둔 기록에서 */
    suspend fun pickPart(ctx: Context, key: String, part: String) {
        fun change(list: List<PlannedSession>) = list.map { if (it.done && key(it) == key) RecordMatcher.pickPart(it, part) else it }
        val store = Store(ctx)
        store.writeHistory(change(store.read().history))
        edit(ctx) { _, list -> change(list) }
    }

    /** '함' 취소 → 원래 계획 칸으로 (계획에 없던 운동은 없앰). 삼성헬스 기록은 삼성헬스에서 지워야 취소됨 */
    suspend fun undo(ctx: Context, key: String) {
        val store = Store(ctx)
        store.writeHistory(store.read().history.filter { key(it) != key || it.fromHealth })
        edit(ctx) { _, list ->
            val s = list.firstOrNull { it.done && key(it) == key && !it.fromHealth } ?: return@edit null
            val slot = RecordMatcher.undone(s)
            slot?.let { store.removeChecked(key(it)) }
            list - s + listOfNotNull(slot)
        }
    }

    private suspend fun edit(ctx: Context, change: suspend (Rules, List<PlannedSession>) -> List<PlannedSession>?) {
        val snap = Store(ctx).read()
        val plan = snap.plan ?: return
        val rules = snap.rules ?: DefaultRules.rules
        val sessions = change(rules, plan.sessions) ?: return
        commit(ctx, withSessions(rules, plan, sessions.sortedBy { it.start }), rules)
    }

    suspend fun skip(ctx: Context, key: String) = Store(ctx).addChecked(key)
}
