package app.workoutplanner.data

import android.content.Context
import app.workoutplanner.planner.Activity
import app.workoutplanner.planner.DoneRecord
import app.workoutplanner.planner.PlanRequest
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.WeekPlan
import app.workoutplanner.planner.planWeek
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

    fun key(s: PlannedSession) = "${s.start}|${s.activity.name}"

    fun thisWeek(): LocalDate = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** 계획 속 '완료' 칸 → 엔진에 넣을 기록 (기록 시간 = 칸 길이 - 보정). */
    fun doneOf(p: WeekPlan?, rules: Rules): List<DoneRecord> = p?.sessions.orEmpty().filter { it.done }.map {
        DoneRecord(it.activity, it.start, (it.minutes - rules.recordPaddingMinutes).coerceAtLeast(0), it.leg)
    }

    suspend fun compute(
        r: Rules, week: LocalDate, done: List<DoneRecord>, replanFrom: LocalDateTime?, previous: List<PlannedSession>?,
        snap: Snapshot,
    ): WeekPlan = withContext(Dispatchers.Default) {
        val weather = snap.weather?.hours.orEmpty()
        planWeek(PlanRequest(r, week, weather = weather, done = done, replanFrom = replanFrom, previous = previous))
    }

    /** 계획 저장 + 알림 다시 걸기 (지난번 건 알림 번호는 저장소에서 읽음). */
    suspend fun commit(ctx: Context, p: WeekPlan, rules: Rules): WeekPlan {
        val store = Store(ctx)
        store.writePlan(p)
        store.writeAlarms(Reminders.schedule(ctx, p.sessions, rules, store.read().alarms))
        return p
    }

    /**
     * from 이후만 다시 짬. 지난 칸 중 못 한 것은 그대로 남김 (이번 주 화면에서 '못 함'으로 보이게).
     * dropTodayFrom 이 있으면 그날 칸은 뺌 ('오늘은 못 해요').
     * onlyIfChanged: 남은 칸이 하나도 안 바뀌면 저장 안 하고 null (날씨 확인용).
     */
    suspend fun replan(
        ctx: Context, from: LocalDateTime, cause: String, rules: Rules?, dropTodayFrom: LocalDate?,
        saveUndo: Boolean = true, onlyIfChanged: Boolean = false,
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
        if (saveUndo) store.writeBeforeReplan(old)
        val next = commit(ctx, result.copy(sessions = sessions), r)
        val rp = Replan(
            at = LocalDateTime.now().format(AT),
            cause = cause,
            before = before,
            after = next.sessions.filter { !it.done },
            reasons = next.reasons,
        )
        store.writeReplan(rp)
        return rp
    }

    /** 그 칸을 '함'으로. actual 이 있으면 다른 종목으로 바꿔서 한 것. */
    suspend fun markDone(ctx: Context, key: String, actual: Activity? = null) {
        val store = Store(ctx)
        val snap = store.read()
        val plan = snap.plan ?: return
        val sessions = plan.sessions.map {
            if (key(it) == key) it.copy(done = true, activity = actual ?: it.activity, leg = if (actual == null) it.leg else false) else it
        }
        store.addChecked(key)
        commit(ctx, plan.copy(sessions = sessions), snap.rules ?: DefaultRules.rules)
    }

    suspend fun skip(ctx: Context, key: String) = Store(ctx).addChecked(key)
}
