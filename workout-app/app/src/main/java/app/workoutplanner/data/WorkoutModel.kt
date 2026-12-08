package app.workoutplanner.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.workoutplanner.planner.CountRule
import app.workoutplanner.planner.def
import app.workoutplanner.planner.matches
import app.workoutplanner.planner.minimumRules
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.DoneRecord
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.WeekPlan
import app.workoutplanner.health.HealthRecords
import app.workoutplanner.planner.MoveOption
import app.workoutplanner.planner.RecordMatcher
import app.workoutplanner.planner.SessionChange
import app.workoutplanner.planner.Verdict
import app.workoutplanner.planner.WeatherHour
import app.workoutplanner.planner.mergeHistory
import app.workoutplanner.planner.moveOptions
import app.workoutplanner.planner.moveSession
import app.workoutplanner.weather.WeatherSync
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 「기록 확인」 질문. actual = 그 시간에 한 다른 운동 (있으면) */
data class RecordAsk(val session: PlannedSession, val text: String, val actual: String?)

/**
 * 화면과 규칙 엔진·저장소를 잇는 상태.
 * - 처음: 저장된 규칙(없으면 예시 규칙)으로 이번 주 남은 시간 계획을 짬
 * - 주가 바뀌면 지난주 기록을 넣어 새로 짬 (하체 간격 등 이어서 지킴)
 * - 규칙 저장 / 오늘 못 함 / 알림 [다시 짜기] / 날씨 → 남은 시간만 다시 짜서 보여주고,
 *   [이걸로 바꾸기]를 눌러야 계획이 바뀜 ([지금 계획 유지]면 그대로)
 * - 날씨: 앱 열 때·매일 아침 기상청·에어코리아 예보를 받아 기준이 바뀌면 남은 시간 다시 짬 (WeatherSync)
 */
class WorkoutModel(private val context: Context) {
    private val store = Store(context)
    private val scope = MainScope()
    private val lock = Mutex()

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
    /** 다시 짠 계획을 바꿀지 유지할지 고르는 중 */
    var pending: Boolean by mutableStateOf(false)
        private set
    /** [이걸로 바꾸기] 뒤 안내 문장 (그사이 계획이 바뀌어 다시 짰을 때 등) */
    var replanNote: String? by mutableStateOf(null)
        private set
    /** 알림에서 열었을 때 보여줄 탭 */
    var requestedTab: Int? by mutableStateOf(null)
    /** 날씨 받을 위치 (없으면 위치 권한·받기 필요) */
    var location: SavedLocation? by mutableStateOf(null)
        private set
    /** 마지막으로 날씨 받은 시각, 상태 문장 */
    var weatherAt: String? by mutableStateOf(null)
        private set
    var weatherNote: String? by mutableStateOf(null)
        private set
    /** 계획 짜는 중이면 화면에 보여줄 문장 (12/04 집 확인: 계산하는 동안 화면 변화가 없어 버튼을 여러 번 누름) */
    var working: String? by mutableStateOf(null)
        private set
    /** 자동으로 바뀐 칸과 이유 */
    var changes: List<SessionChange> by mutableStateOf(emptyList())
        private set
    /** 「운동 시작」을 누른 칸 */
    var started: Started? by mutableStateOf(null)
        private set
    /** 워치 기록으로 '함'이 된 칸 */
    var fromWatch: Set<String> by mutableStateOf(emptySet())
        private set
    private var pastDone: List<PlannedSession> by mutableStateOf(emptyList())
    /** 지금까지 한 운동 (이번 주 포함, 시간순) */
    val history: List<PlannedSession> get() = mergeHistory(pastDone, plan)
    /** 「기록 확인」에서 같은 운동 기록을 못 찾았을 때 물어볼 것 */
    var recordAsk: RecordAsk? by mutableStateOf(null)
    private var weatherHours: List<WeatherHour> = emptyList()

    /** 안쪽에서 또 부르면 바깥 문장 그대로 두고, 바깥이 끝날 때만 지움 */
    private suspend fun <T> busy(text: String, block: suspend () -> T): T {
        val outer = working != null
        if (!outer) working = text
        try { return block() } finally { if (!outer) working = null }
    }

    init {
        scope.launch { load() }
    }

    private suspend fun load() = lock.withLock {
        PlanOps.dropStalePending(context)
        val snap = store.read()
        replan = snap.replan
        pending = snap.pending != null
        location = snap.location
        weatherAt = snap.weather?.fetchedAt
        weatherHours = snap.weather?.hours.orEmpty()
        changes = snap.changes
        started = snap.started
        fromWatch = snap.fromWatch
        pastDone = mergeHistory(snap.history, snap.plan)
        if (weatherNote == null) weatherNote = snap.weather?.note
        if (snap.rules == null) {
            needsOnboarding = true
            return@withLock
        }
        rules = snap.rules
        val saved = snap.plan
        val week = thisWeek()
        // 새 주 계획은 지금 이후만 짬 (주 중간에 처음 열어도 지난 날을 '못 함'으로 채우지 않음)
        plan = if (saved != null && saved.weekStart == week) saved
        else busy("이번 주 계획 짜는 중…") { commit(compute(rules, week, doneOf(saved), replanFrom = LocalDateTime.now(), previous = null)) }
        needsOnboarding = false
    }

    /** 앱으로 돌아올 때: 알림 버튼·자동 확인이 저장소를 바꿨을 수 있음. */
    fun reload() = scope.launch {
        load()
        refresh(force = false)
    }

    /** 날씨 받기 (force = 30분 안에 받았어도 다시). 기준이 바뀌어 다시 짰으면 계획·변경 화면도 새로. */
    fun refreshWeather(force: Boolean = true) = scope.launch { refresh(force) }

    /** 위치 권한 받은 뒤: 폰 위치 한 번 새로 받고 날씨 받기. */
    fun locateAndRefreshWeather() = scope.launch {
        val loc = WeatherSync.locate(context)
        if (loc == null) weatherNote = "위치를 못 받았어요. 위치(GPS)를 켜고 다시 눌러 주세요"
        location = loc ?: location
        refresh(force = true)
    }

    private suspend fun refresh(force: Boolean) {
        if (needsOnboarding != false) return
        val out = lock.withLock { WeatherSync.refresh(context, force) }
        weatherNote = out.message
        load()
    }

    /** 첫 실행 질문 끝 → 규칙 저장 + 첫 주 계획. */
    fun finishOnboarding(r: Rules) = scope.launch {
        if (working != null) return@launch // 계산 중에 또 누름
        busy("첫 주 계획 짜는 중…") {
            lock.withLock {
                rules = r
                store.writeRules(r)
            }
            load()
        }
    }

    /**
     * 알림 [다시 짜기]: 그 칸은 안 한 걸로 두고(다른 종목 기록이 있으면 그걸로 한 걸로) 지금 이후를 다시 짬.
     * 다시 짠 계획은 [이걸로 바꾸기] 전까지 안 씀.
     */
    fun replanAfterCheck(key: String, actual: String?) = scope.launch {
        // 바꿔서 한 칸은 운동이 바뀌어 key 도 바뀜 → 바꾸기 전에 찾아 둠
        val s = plan?.sessions?.firstOrNull { PlanOps.key(it) == key }
        lock.withLock {
            val p = plan ?: return@withLock
            store.addChecked(key)
            if (actual != null) {
                store.addFromWatch("${key.substringBefore('|')}|$actual")
                fromWatch = store.read().fromWatch
                plan = commit(p.copy(sessions = p.sessions.map {
                    if (PlanOps.key(it) == key) it.copy(done = true, activity = actual, part = null, name = rules.def(actual).name) else it
                }))
            }
        }
        val cause = when {
            s == null -> "운동 기록 확인"
            actual != null -> "${Reasons.at(s)} ${Reasons.what(s)} 대신 ${rules.def(actual).name} 함"
            else -> "${Reasons.at(s)} ${Reasons.what(s)} 안 함"
        }
        replanFrom(LocalDateTime.now(), cause, rules, dropTodayFrom = null)
        requestedTab = TAB_PLAN
    }

    /** '내 설정' → 처음 질문 다시 하기 (끝내면 규칙을 새로 저장하고 지금 이후 다시 짬). */
    fun restartOnboarding() {
        needsOnboarding = true
    }

    /** [이걸로 바꾸기] → 다시 짠 계획으로 바꿈. 그사이 계획이 바뀌었으면 다시 짜서 다시 물음. */
    fun acceptReplan() = scope.launch {
        val result = lock.withLock { PlanOps.accept(context) }
        replanNote = when (result) {
            PlanOps.Accept.APPLIED -> null
            PlanOps.Accept.REPLANNED_AGAIN -> "그사이 계획이 바뀌어 지금 계획으로 다시 짰어요. 확인하고 다시 골라 주세요"
            PlanOps.Accept.NOTHING -> "고를 계획이 없어요 (지난주 계획이었거나 이미 골랐어요)"
        }
        load()
    }

    /** [지금 계획 유지] → 다시 짠 계획은 버림. */
    fun keepPlan() = scope.launch {
        lock.withLock { PlanOps.keep(context) }
        replanNote = null
        load()
    }

    /** 최소 횟수 규칙별 (이번 주 한 횟수, 주 최소 횟수). */
    fun progress(c: CountRule): Pair<Int, Int> {
        val have = plan?.sessions?.count { it.done && rules.matches(c.target, it) } ?: 0
        return have to c.min
    }

    private fun weekMet() = rules.minimumRules.all { m -> progress(m).let { (h, n) -> h >= n } }

    /** 「운동 시작」 — 시작한 시각만 기억 (계획 시간은 그대로). */
    fun start(s: PlannedSession) = scope.launch {
        val st = Started(PlanOps.key(s), LocalDateTime.now().format(HM))
        store.writeStarted(st)
        started = st
    }

    /** 직접 '함' 표시 — 계획한 칸 그대로 한 걸로. 저장된 계획을 새로 읽어 바꾸므로 워치 기록과 겹쳐도 한 번만 셈. */
    fun markDone(s: PlannedSession) = scope.launch { finish(s, fromWatch = false) }

    private suspend fun finish(s: PlannedSession, fromWatch: Boolean) {
        val metBefore = weekMet()
        lock.withLock { PlanOps.markDone(context, PlanOps.key(s), fromWatch = fromWatch) }
        NotificationManagerCompat.from(context).cancel(PlanOps.key(s).hashCode()) // "했어요?" 알림이 남아 있으면 지움
        load()
        val today = plan?.sessions.orEmpty().filter { it.date == s.date }
        celebrate = when {
            !metBefore && weekMet() -> Celebrate.WEEK
            s.date == LocalDate.now() && today.all { it.done } -> Celebrate.DAY
            else -> null
        }
    }

    /** 「기록 확인」 — 워치 기록을 지금 봄. 같은 운동이 있으면 바로 '함', 없으면 물어봄. */
    fun checkRecord(s: PlannedSession) = scope.launch {
        val records = runCatching { HealthRecords.read(context, s.start.minusHours(2), s.end.plusHours(2), rules) }.getOrNull()
        if (records == null) {
            recordAsk = RecordAsk(s, "워치 기록을 볼 수 없어요. ${Reasons.at(s)} ${Reasons.what(s)} 했어요?", null)
            return@launch
        }
        // 확인 대기 시간(삼성헬스 동기화)이 안 지났어도 직접 눌렀으니 지금 봄
        val v = RecordMatcher.check(listOf(s), records, maxOf(LocalDateTime.now(), RecordMatcher.dueAt(s, rules)), rules).firstOrNull()
        when {
            v == null -> Unit
            v.verdict == Verdict.DONE -> finish(s, fromWatch = true)
            else -> recordAsk = RecordAsk(s, v.question ?: "${Reasons.what(s)} 했어요?", v.record?.activity)
        }
    }

    /** 이 칸을 옮길 수 있는 시간 (규칙을 안 깨는 것만). */
    suspend fun moveChoices(s: PlannedSession): List<MoveOption> {
        val p = plan ?: return emptyList()
        return withContext(Dispatchers.Default) { moveOptions(rules, p, s, weatherHours, LocalDateTime.now()) }
    }

    /** 「시간 변경」 — 고른 시간으로 바로 바꿈 (알림도 새로 걺). */
    fun move(s: PlannedSession, to: MoveOption) = scope.launch {
        lock.withLock {
            val p = store.read().plan ?: return@withLock
            if (p.sessions.none { PlanOps.key(it) == PlanOps.key(s) && !it.done }) return@withLock
            plan = commit(moveSession(rules, p, s, to.session))
        }
    }

    /** 운동 전 알림 시간 (0 = 끔). 계획은 그대로 두고 알림만 다시 걺. 폰 권한이 바뀐 뒤에도 부름 */
    fun setReminder(minutes: Int) = scope.launch {
        lock.withLock {
            rules = rules.copy(reminderMinutesBefore = minutes)
            store.writeRules(rules)
            store.read().plan?.let { plan = commit(it) }
        }
    }

    /** '오늘은 쉬기' — 오늘 남은 운동은 빼고 내일부터 다시 짬. */
    fun skipToday() = scope.launch {
        if (working != null) return@launch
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

    /** 다시 짜서 '고르는 중'으로 저장 (지금 계획은 그대로). */
    private suspend fun replanFrom(
        from: LocalDateTime, cause: String, r: Rules, dropTodayFrom: LocalDate?,
    ) = lock.withLock {
        if (plan == null) return@withLock
        val rp = busy("계획 다시 짜는 중…") { PlanOps.replan(context, from, cause, r, dropTodayFrom) } ?: return@withLock
        replan = rp
        pending = true
        replanNote = null
    }

    /** 계획 저장 + 알림 다시 걸기. */
    private suspend fun commit(p: WeekPlan): WeekPlan = PlanOps.commit(context, p, rules)

    private suspend fun compute(
        r: Rules, week: LocalDate, done: List<DoneRecord>, replanFrom: LocalDateTime?, previous: List<PlannedSession>?,
    ): WeekPlan = PlanOps.compute(r, week, done, replanFrom, previous, store.read())

    private fun doneOf(p: WeekPlan?): List<DoneRecord> = PlanOps.doneOf(p, rules)

    private fun thisWeek(): LocalDate = PlanOps.thisWeek()

    companion object {
        /** 탭 번호: 오늘 0 / 플랜 1 / 기록 2 / 내 설정 3 */
        const val TAB_PLAN = 1
        const val TAB_SETTINGS = 3
        private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
