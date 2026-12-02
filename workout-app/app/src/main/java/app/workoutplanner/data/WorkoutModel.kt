package app.workoutplanner.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.workoutplanner.planner.Activity
import app.workoutplanner.planner.Category
import app.workoutplanner.planner.Reasons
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
    /** 규칙이 없으면 첫 실행 질문 화면부터 (null = 아직 읽는 중) */
    var needsOnboarding: Boolean? by mutableStateOf(null)
        private set
    /** 다시 짠 뒤 되돌릴 수 있음 */
    var canUndo: Boolean by mutableStateOf(false)
        private set
    /** 알림에서 열었을 때 보여줄 탭 */
    var requestedTab: Int? by mutableStateOf(null)

    init {
        scope.launch { load() }
    }

    private suspend fun load() = lock.withLock {
        val snap = store.read()
        alarms = snap.alarms
        replan = snap.replan
        canUndo = snap.beforeReplan != null
        if (snap.rules == null) {
            needsOnboarding = true
            return@withLock
        }
        rules = snap.rules
        val saved = snap.plan
        val week = thisWeek()
        // 새 주 계획은 지금 이후만 짬 (주 중간에 처음 열어도 지난 날을 '못 함'으로 채우지 않음)
        plan = if (saved != null && saved.weekStart == week) saved
        else commit(compute(rules, week, doneOf(saved), replanFrom = LocalDateTime.now(), previous = null))
        needsOnboarding = false
    }

    /** 앱으로 돌아올 때: 알림 버튼·자동 확인이 저장소를 바꿨을 수 있음. */
    fun reload() = scope.launch { load() }

    /** 첫 실행 질문 끝 → 규칙 저장 + 첫 주 계획. */
    fun finishOnboarding(r: Rules) = scope.launch {
        lock.withLock {
            rules = r
            store.writeRules(r)
        }
        load()
    }

    /**
     * 알림 [다시 짜기]: 그 칸은 안 한 걸로 두고(다른 종목 기록이 있으면 그걸로 한 걸로) 지금 이후를 다시 짬.
     * 다시 짜기 전 계획은 되돌리기용으로 남김.
     */
    fun replanAfterCheck(key: String, actual: Activity?) = scope.launch {
        lock.withLock {
            val p = plan ?: return@withLock
            store.writeBeforeReplan(p)
            canUndo = true
            store.addChecked(key)
            if (actual != null) {
                plan = p.copy(sessions = p.sessions.map {
                    if (PlanOps.key(it) == key) it.copy(done = true, activity = actual, leg = false) else it
                })
            }
        }
        val s = plan?.sessions?.firstOrNull { PlanOps.key(it) == key }
        val cause = when {
            s == null -> "운동 기록 확인"
            actual != null -> "${Reasons.what(s)} 대신 ${actual.label} 함"
            else -> "${Reasons.at(s)} ${Reasons.what(s)} 안 함"
        }
        replanFrom(LocalDateTime.now(), cause, rules, dropTodayFrom = null, saveUndo = false)
        requestedTab = 3
    }

    /** '내 규칙' → 처음 질문 다시 하기 (끝내면 규칙을 새로 저장하고 지금 이후 다시 짬). */
    fun restartOnboarding() {
        needsOnboarding = true
    }

    /** 다시 짠 계획이 마음에 안 들면 전 계획으로. */
    fun undoReplan() = scope.launch {
        lock.withLock {
            val before = store.read().beforeReplan ?: return@withLock
            plan = commit(before)
            store.writeBeforeReplan(null)
            canUndo = false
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

    private suspend fun replanFrom(
        from: LocalDateTime, cause: String, r: Rules, dropTodayFrom: LocalDate?, saveUndo: Boolean = true,
    ) = lock.withLock {
        val old = plan ?: return@withLock
        if (saveUndo) {
            store.writeBeforeReplan(old)
            canUndo = true
        }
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
        alarms = Reminders.schedule(context, p.sessions, rules, alarms)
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
