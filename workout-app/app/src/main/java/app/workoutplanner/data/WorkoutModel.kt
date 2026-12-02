package app.workoutplanner.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.workoutplanner.planner.Category
import app.workoutplanner.planner.DoneRecord
import app.workoutplanner.planner.PlanRequest
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.WeekPlan
import app.workoutplanner.planner.planWeek
import app.workoutplanner.reminder.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * 화면과 규칙 엔진·저장소를 잇는 상태.
 * - 처음: 저장된 규칙(없으면 예시 규칙)으로 이번 주 남은 시간 계획을 짬
 * - 주가 바뀌면 지난주 기록을 넣어 새로 짬 (하체 간격 등 이어서 지킴)
 * - 규칙 저장 / 오늘 못 함 → 남은 시간만 다시 짜고 전→후를 replan 에 남김
 * 날씨·워치 기록은 아직 없음 (3단계). 완료는 '끝!' 버튼으로 표시.
 */
class WorkoutModel(private val context: Context) {
    private val store = Store(context)
    private val scope = MainScope()
    private val lock = Mutex()
    private var alarms: Set<Int> = emptySet()

    var rules: Rules by mutableStateOf(DefaultRules.rules)
        private set
    var plan: WeekPlan? by mutableStateOf(null)
        private set
    var replan: Replan? by mutableStateOf(null)
        private set
    var celebrate: Celebrate? by mutableStateOf(null)

    init {
        scope.launch {
            lock.withLock {
                val snap = store.read()
                alarms = snap.alarms
                replan = snap.replan
                rules = snap.rules ?: DefaultRules.rules.also { store.writeRules(it) }
                val saved = snap.plan
                val week = thisWeek()
                // 새 주 계획은 지금 이후만 짬 (주 중간에 처음 열어도 지난 날을 '못 함'으로 채우지 않음)
                plan = if (saved != null && saved.weekStart == week) saved
                else commit(compute(rules, week, doneOf(saved), replanFrom = LocalDateTime.now(), previous = null))
            }
        }
    }

    /** 종목별 (이번 주 한 횟수, 주 최소 횟수). */
    fun progress(c: Category): Pair<Int, Int> {
        val have = plan?.sessions?.count { it.done && it.activity.category == c } ?: 0
        val need = rules.minimums.firstOrNull { it.category == c }?.perWeek ?: 0
        return have to need
    }

    private fun weekMet() = rules.minimums.all { m -> progress(m.category).let { (h, n) -> h >= n } }

    /** '끝!' — 계획한 칸 그대로 한 걸로 표시. */
    fun markDone(s: PlannedSession) = scope.launch {
        lock.withLock {
            val p = plan ?: return@withLock
            val metBefore = weekMet()
            val sessions = p.sessions.map { if (it == s) it.copy(done = true) else it }
            plan = commit(p.copy(sessions = sessions))
            val today = sessions.filter { it.date == s.date }
            celebrate = when {
                !metBefore && weekMet() -> Celebrate.WEEK
                today.all { it.done } -> Celebrate.DAY
                else -> null
            }
        }
    }

    /** '오늘은 못 해요' — 오늘 남은 운동은 빼고 내일부터 다시 짬. */
    fun skipToday() = scope.launch {
        replanFrom(LocalDate.now().plusDays(1).atStartOfDay(), "오늘 운동 못 함", rules, dropTodayFrom = LocalDate.now())
    }

    /** 규칙 저장 → 지금 이후만 다시 짬. */
    fun saveRules(r: Rules) = scope.launch {
        lock.withLock {
            rules = r
            store.writeRules(r)
        }
        replanFrom(LocalDateTime.now(), "규칙 바뀜", r, dropTodayFrom = null)
    }

    private suspend fun replanFrom(from: LocalDateTime, cause: String, r: Rules, dropTodayFrom: LocalDate?) = lock.withLock {
        val old = plan ?: return@withLock
        val week = thisWeek()
        val previous = old.sessions.filter { !it.done }
        val beforeFrom = dropTodayFrom?.atStartOfDay() ?: from
        val result = compute(r, week, doneOf(old), replanFrom = from, previous = previous)
        // 지난 칸 중 못 한 것은 그대로 남김 (이번 주 화면에서 '못 함'으로 보이게). 오늘 못 함이면 오늘 칸은 뺌
        val missed = previous.filter { it.start < beforeFrom }
        val next = commit(result.copy(sessions = (missed + result.sessions).sortedBy { it.start }))
        val rp = Replan(
            at = LocalDateTime.now().format(AT),
            cause = cause,
            before = previous.filter { it.start >= beforeFrom },
            after = next.sessions.filter { !it.done },
            reasons = next.reasons,
        )
        plan = next
        replan = rp
        store.writeReplan(rp)
    }

    /** 계획 저장 + 알림 다시 걸기. */
    private suspend fun commit(p: WeekPlan): WeekPlan {
        store.writePlan(p)
        alarms = Reminders.schedule(context, p.sessions, rules.recordPaddingMinutes, alarms)
        store.writeAlarms(alarms)
        return p
    }

    private suspend fun compute(
        r: Rules, week: LocalDate, done: List<DoneRecord>, replanFrom: LocalDateTime?, previous: List<PlannedSession>?,
    ): WeekPlan = withContext(Dispatchers.Default) {
        planWeek(PlanRequest(r, week, weather = emptyList(), done = done, replanFrom = replanFrom, previous = previous))
    }

    /** 계획 속 '완료' 칸 → 엔진에 넣을 기록 (기록 시간 = 칸 길이 - 보정). */
    private fun doneOf(p: WeekPlan?): List<DoneRecord> = p?.sessions.orEmpty().filter { it.done }.map {
        DoneRecord(it.activity, it.start, (it.minutes - rules.recordPaddingMinutes).coerceAtLeast(0), it.leg)
    }

    private fun thisWeek(): LocalDate = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private companion object {
        val AT: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d HH:mm")
    }
}
