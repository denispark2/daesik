package app.workoutplanner.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.net.Uri
import app.workoutplanner.planner.Backup
import app.workoutplanner.planner.Condition
import app.workoutplanner.planner.CountRule
import app.workoutplanner.planner.SleepAdvice
import app.workoutplanner.planner.TimeAdvice
import app.workoutplanner.planner.matches
import app.workoutplanner.planner.minimumRules
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.DoneRecord
import app.workoutplanner.planner.REMINDER_MINUTES
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.WeekPlan
import app.workoutplanner.health.HealthRecords
import app.workoutplanner.planner.MoveOption
import app.workoutplanner.planner.RecordMatcher
import app.workoutplanner.planner.SessionChange
import app.workoutplanner.planner.WeatherHour
import app.workoutplanner.planner.listSep
import app.workoutplanner.planner.mergeHistory
import app.workoutplanner.planner.order
import app.workoutplanner.planner.moveOptions
import app.workoutplanner.planner.moveSession
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.simplified
import app.workoutplanner.planner.tr
import app.workoutplanner.weather.WeatherSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 「기록 확인」에서 삼성헬스 기록을 못 찾았을 때 물어볼 것 */
data class RecordAsk(val session: PlannedSession, val text: String)

/** 직접 입력 창. session = 이 칸의 기록 (null = 계획에 없던 운동) */
data class ManualEntry(val session: PlannedSession?)

/**
 * 화면과 규칙 엔진·저장소를 잇는 상태.
 * - 처음: 저장된 규칙(없으면 예시 규칙)으로 이번 주 남은 시간 계획을 짬
 * - 주가 바뀌면 지난주 기록을 넣어 새로 짬 (하체 간격 등 이어서 지킴)
 * - 규칙 저장 / 오늘 못 함 / 알림 [다시 짜기] / 날씨 → 남은 시간만 다시 짜서 보여주고,
 *   [이걸로 바꾸기]를 눌러야 계획이 바뀜 ([지금 계획 유지]면 그대로)
 * - 삼성헬스: 앱 열 때마다 기록을 맞춤 — 새 기록·시간 수정·삭제가 그대로 앱 기록이 됨 (PlanOps.sync)
 * - 날씨: 앱 열 때·매일 아침 Open-Meteo 예보를 받아 기준이 바뀌면 남은 시간 다시 짬 (WeatherSync)
 */
class WorkoutModel(private val context: Context) {
    private val store = Store(context)
    private val scope = MainScope()
    private val lock = PlanOps.lock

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
    /** '안 함'으로 정한 칸 (다시 짜기·넘기기, 다른 운동으로 대신함) */
    var checked: Set<String> by mutableStateOf(emptySet())
        private set
    /** 「오늘은 쉬기」를 누른 날 (그날은 알림이 안 옴) */
    var restDay: LocalDate? by mutableStateOf(null)
        private set
    /** 삼성헬스 연결 상태 (null = 확인 중) */
    var health: HealthRecords.Link? by mutableStateOf(null)
        private set
    /** 마지막으로 기록을 맞춘 시각, 바뀐 것 안내 */
    var syncedAt: LocalTime? by mutableStateOf(null)
        private set
    var syncNote: String? by mutableStateOf(null)
        private set
    /** 질문을 이미 한 번 끝냈는지 (다시 하기면 지금 규칙을 채워서 보여줌) */
    var hasRules: Boolean by mutableStateOf(false)
        private set
    private var pastDone: List<PlannedSession> by mutableStateOf(emptyList())
    /** 지금까지 한 운동 (이번 주 포함, 시간순) */
    val history: List<PlannedSession> get() = mergeHistory(pastDone, plan)
    /** 어젯밤 잠이 평소보다 적음 → 오늘 쉬기 권유 (답했으면 null) */
    var sleepAdvice: SleepAdvice? by mutableStateOf(null)
        private set
    /** 실제 운동 시각이 계획과 자주 다름 → 그 시간에 먼저 넣자는 권유 (답했으면 null) */
    var timeAdvice: TimeAdvice? by mutableStateOf(null)
        private set
    /** 잠 기록 권한 (null = 확인 중) */
    var sleepAllowed: Boolean? by mutableStateOf(null)
        private set
    var recordAsk: RecordAsk? by mutableStateOf(null)
    var manual: ManualEntry? by mutableStateOf(null)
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

    /** sync = 삼성헬스 기록부터 맞춤 */
    private suspend fun load(sync: Boolean = true) = lock.withLock {
        PlanOps.dropStalePending(context)
        // 12/10 주 운동 설정 + 12/11 헬스 기록 부위 구분 없앰을 저장된 규칙에 한 번 반영
        if (!store.upgraded("1211b")) {
            val saved = store.read().rules
            if (saved != null) {
                val first = !store.upgraded("1210")
                val up = Catalog.gymParts(if (first) Catalog.upgrade1210(saved) else saved)
                store.writeRules(up)
                rules = up
                // 계획 규칙이 바뀌었을 때만 남은 계획을 다시 짜서 고르게 함 (기록 구분만 없앤 폰은 계획 그대로)
                val planChanged = up.constraints != saved.constraints || up.priority != saved.priority || up.fixed != saved.fixed || up.fill != saved.fill
                if (planChanged && store.read().plan != null) PlanOps.replan(context, LocalDateTime.now(), tr("주 운동 설정 바뀜", "main workouts updated"), up, dropDay = null)
            }
            store.markUpgraded("1210")
            store.markUpgraded("1211b")
        }
        // 12/15 조건을 순서·쉬기 두 가지로: 예전에 저장한 번갈아 하기·사이 간격을 한 번 옮기고 남은 계획을 다시 짜서 고르게 함
        store.read().let { s ->
            val saved = s.rules ?: return@let
            val up = saved.simplified()
            if (up == saved) return@let
            store.writeRules(up)
            rules = up
            if (s.plan?.weekStart == thisWeek()) PlanOps.replan(context, LocalDateTime.now(), tr("운동 규칙이 순서·쉬기로 바뀜", "rules are now order and rest"), up, dropDay = null)
        }
        // 12/16 횟수를 정한 운동은 모두 그 횟수부터 채움: 빠진 운동(자유수영 등)이 있던 폰은 남은 계획을 한 번 다시 짜서 고르게 함
        if (!store.upgraded("1216required")) {
            val s = store.read()
            val r = s.rules
            if (r != null && Catalog.required(r) != r && s.plan?.weekStart == thisWeek()) PlanOps.replan(context, LocalDateTime.now(), tr("정한 주 횟수를 모두 채우게 바뀜", "weekly goals are now all planned"), r, dropDay = null)
            store.markUpgraded("1216required")
        }
        // 12/21 다른 운동으로 대신해도 못 한 부위를 안 건너뜀: 부위 순서를 쓰는 폰은 남은 계획을 한 번 다시 짜서 고르게 함
        if (!store.upgraded("1221order")) {
            val s = store.read()
            val r = s.rules
            if (r?.order?.steps?.any { it.part != null } == true && s.plan?.weekStart == thisWeek()) PlanOps.replan(context, LocalDateTime.now(), tr("못 한 헬스 부위를 안 건너뛰게 바뀜", "skipped body parts now come next"), r, dropDay = null)
            store.markUpgraded("1221order")
        }
        // 앱을 새로 켰으면 저장된 계획부터 (맞추기 전후를 비교해야 같은 축하가 두 번 안 뜸)
        if (plan == null) store.read().let { s ->
            if (s.rules != null && s.plan?.weekStart == thisWeek()) {
                rules = s.rules
                plan = s.plan
            }
        }
        val before = goals()
        val synced = if (sync) withContext(Dispatchers.IO) { PlanOps.sync(context) } else null
        if (sync) health = HealthRecords.link(context)
        if (sync) readSleep()
        if (synced != null) {
            syncedAt = LocalTime.now()
            val names = { l: List<PlannedSession> -> l.map { shownName(it.name) }.distinct().joinToString(listSep) }
            if (synced.removed.isNotEmpty()) syncNote = tr("삼성헬스에서 지운 ${names(synced.removed)} 기록을 여기서도 취소했어요", "Removed (deleted in Samsung Health): ${names(synced.removed)}")
            else if (synced.added.isNotEmpty()) syncNote = tr("삼성헬스에서 ${names(synced.added)} 기록을 가져왔어요", "Synced from Samsung Health: ${names(synced.added)}")
            // 읽었지만 어느 운동인지 못 정해 안 센 기록 (이번 주) → 종류를 보여줘서 바로 고칠 수 있게
            val unknown = synced.records.filter { it.activity == null && it.type !in HealthRecords.IGNORED && it.start.toLocalDate() >= thisWeek() }
            // 헬스 기록인데 부위를 못 알아봄 (삼성헬스가 운동 이름을 넘기지 않은 경우) → 계획 칸 부위로 둠
            val noPart = synced.records.filter { r -> r.part == null && r.start.toLocalDate() >= thisWeek() && rules.activities.any { it.id == r.activity && it.partHints.isNotEmpty() } }
            if (noPart.isNotEmpty()) syncNote = listOfNotNull(syncNote, tr(
                "부위를 못 알아본 기록(계획 칸 부위로 둠): " + noPart.joinToString { "${it.start.format(UNKNOWN_AT)} (${it.type})" },
                "Body part unknown (kept planned part): " + noPart.joinToString { "${it.start.format(UNKNOWN_AT)} (${it.type})" },
            )).joinToString("\n")
            if (unknown.isNotEmpty()) syncNote = listOfNotNull(syncNote, tr(
                "삼성헬스 기록 중 어떤 운동인지 몰라 안 센 것: " + unknown.joinToString { "${it.start.format(UNKNOWN_AT)} (${it.type})" },
                "Not counted (unknown workout type): " + unknown.joinToString { "${it.start.format(UNKNOWN_AT)} (${it.type})" },
            )).joinToString("\n")
        }
        synced?.replanned?.let {
            syncNote = listOfNotNull(syncNote, tr("$it — 다른 운동도 운동이에요! 그날 할 운동을 한 걸로 치고 남은 계획을 다시 짰어요", "$it. Still a workout! Counted it for that day and updated the rest of your plan")).joinToString("\n")
        }
        val snap = store.read()
        checked = snap.checked
        restDay = snap.restDay
        replan = snap.replan
        pending = snap.pending != null
        location = snap.location
        weatherAt = snap.weather?.fetchedAt
        weatherHours = snap.weather?.hours.orEmpty()
        changes = snap.changes
        started = snap.started
        pastDone = mergeHistory(snap.history, snap.plan)
        val seen = store.adviceSeen()
        if ("sleep:${LocalDate.now()}" in seen) sleepAdvice = null
        timeAdvice = snap.rules?.let { Condition.timeAdvice(it, pastDone, LocalDate.now(), seen) }
        if (weatherNote == null) weatherNote = snap.weather?.note
        if (snap.rules == null) {
            needsOnboarding = true
            return@withLock
        }
        rules = snap.rules
        hasRules = true
        val saved = snap.plan
        val week = thisWeek()
        // 새 주 계획은 지금 이후만 짬 (주 중간에 처음 열어도 지난 날을 '못 함'으로 채우지 않음)
        plan = if (saved != null && saved.weekStart == week) saved
        else busy(tr("이번 주 계획 짜는 중…", "Planning this week…")) {
            // 이번 주에 이미 한 운동(삼성헬스)과 지난주 기록을 넣고 짬 (하체 간격 등)
            val done = pastDone.filter { it.date >= week.minusDays(7) && it.date < week } +
                RecordMatcher.sync(emptyList(), synced?.records.orEmpty(), week, rules)
            commit(compute(rules, week, PlanOps.doneOf(done, rules), replanFrom = LocalDateTime.now(), previous = null))
        }
        needsOnboarding = askingAgain
        // 방금 가져온 기록으로 목표를 채웠으면 축하
        if (synced?.added?.any { it.date == LocalDate.now() } == true || synced?.replanned != null) cheer(before)
    }

    /** 이번 주 목표를 채웠는지, 오늘 계획한 운동을 다 했는지 (다른 운동으로 대신한 것 포함) */
    private fun goals() = weekMet() to todayMet()

    /** 오늘 칸이 있고 모두 '함' (12/13: 계획과 다른 운동으로 대신해도 그날 횟수를 채우면 달성) */
    fun todayMet(): Boolean = plan?.sessions.orEmpty().filter { it.date == LocalDate.now() }.let { it.isNotEmpty() && it.all { s -> s.done } }

    /** 방금 새로 채운 것만 축하 (이미 채운 뒤 기록을 고친 것은 아님) */
    private fun cheer(before: Pair<Boolean, Boolean>) {
        celebrate = when {
            !before.first && weekMet() -> Celebrate.WEEK
            !before.second && todayMet() -> Celebrate.DAY
            else -> null
        }
    }

    /** 최근 2주 잠 기록 → 오늘 쉬기 권유. 오늘 이미 답했으면 안 띄움 */
    private suspend fun readSleep() {
        sleepAllowed = HealthRecords.sleepAllowed(context)
        val today = LocalDate.now()
        val sleeps = withContext(Dispatchers.IO) {
            HealthRecords.readSleep(context, today.minusDays(Condition.SLEEP_DAYS + 1L).atStartOfDay(), LocalDateTime.now())
        }
        sleepAdvice = sleeps?.let { Condition.sleepAdvice(it, today) }?.takeIf { "sleep:$today" !in store.adviceSeen() }
    }

    /** 잠 부족 [오늘은 쉬기]: 오늘 남은 운동은 빼고 내일부터 다시 짬. 고정 일정(수영 강습 등)은 그대로 둠 */
    fun restForSleep() = scope.launch {
        if (working != null) return@launch
        store.addAdviceSeen("sleep:${LocalDate.now()}")
        sleepAdvice = null
        lock.withLock {
            if (plan == null) return@withLock
            restToday()
            val rp = busy(tr("계획 다시 짜는 중…", "Replanning…")) {
                PlanOps.replan(context, LocalDate.now().plusDays(1).atStartOfDay(), tr("잠이 부족해 오늘 쉼", "resting after short sleep"), rules, dropDay = LocalDate.now(), keepFixedOnDrop = true)
            } ?: return@withLock
            replan = rp
            pending = true
            replanNote = null
            checked = store.read().checked
        }
    }

    /** 잠 부족 [그대로 하기]: 오늘은 다시 안 물음 */
    fun keepAfterSleep() = scope.launch {
        store.addAdviceSeen("sleep:${LocalDate.now()}")
        sleepAdvice = null
    }

    /** 운동 시각 [이 시간으로 짜기]: 규칙에 먼저 쓸 시각을 넣고 지금 이후를 다시 짬 (고르는 중으로) */
    fun acceptTime(a: TimeAdvice) {
        scope.launch { store.addAdviceSeen(a.key) }
        timeAdvice = null
        saveRules(Condition.applyTime(rules, a), tr("실제 운동 시각에 맞춤", "matched to when you actually work out"))
    }

    /** 운동 시각 [괜찮아요]: 같은 권유는 다시 안 함 */
    fun dismissTime(a: TimeAdvice) = scope.launch {
        store.addAdviceSeen(a.key)
        timeAdvice = null
    }

    /** 「지금 맞추기」, 권한을 준 뒤 */
    fun syncNow() = scope.launch {
        syncNote = null
        load()
        if (syncNote == null && syncedAt != null) syncNote = tr("새로 바뀐 기록이 없어요", "Already up to date")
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
        if (loc == null) weatherNote = tr("위치를 못 받았어요. 위치(GPS)를 켜고 다시 눌러 주세요", "Couldn't get your location. Turn on GPS and try again")
        location = loc ?: location
        refresh(force = true)
    }

    private suspend fun refresh(force: Boolean) {
        if (needsOnboarding != false) return
        val out = lock.withLock { WeatherSync.refresh(context, force) }
        weatherNote = out.message
        load(sync = false)
    }

    /** 기록 내보내기·가져오기 결과 문장 (화면을 닫으면 지움) */
    var backupNote: String? by mutableStateOf(null)

    /** 규칙·계획·기록을 고른 파일로 저장 */
    fun exportTo(uri: Uri) = scope.launch {
        backupNote = null
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val text = store.backup(LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).toString())!!.toJson()
                context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
        }
        backupNote = if (ok) tr("기록을 파일로 저장했어요", "Your data was saved to the file") else tr("파일을 저장하지 못했어요. 다른 위치를 골라 주세요", "Couldn't save the file. Try another location")
    }

    /** 고른 파일의 기록으로 바꿈. 이 앱 파일이 아니거나 깨졌으면 아무것도 안 바꿈 */
    fun importFrom(uri: Uri) = scope.launch {
        if (working != null) return@launch
        backupNote = null
        val b = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()?.let { Backup.read(it) }
        }
        if (b == null) {
            backupNote = tr("운동 계획에서 내보낸 파일이 아니에요. 지금 기록은 그대로예요", "That isn't a Workout Planner backup. Nothing was changed")
            return@launch
        }
        lock.withLock {
            store.restore(b)
            val snap = store.read()
            rules = snap.rules ?: return@withLock
            askingAgain = false
            // 이번 주 계획이면 이 폰에 알림을 새로 걺. 지난주 것이면 load 가 이번 주를 새로 짬
            plan = snap.plan?.takeIf { it.weekStart == thisWeek() }?.let { commit(it) }
        }
        load()
        backupNote = tr("기록을 가져왔어요", "Your data was restored")
        refresh(force = false)
    }

    /** 첫 실행 질문 끝 → 규칙 저장 + 첫 주 계획. */
    fun finishOnboarding(r: Rules) = scope.launch {
        if (working != null) return@launch // 계산 중에 또 누름
        val again = hasRules && plan != null
        busy(if (again) tr("계획 다시 짜는 중…", "Replanning…") else tr("첫 주 계획 짜는 중…", "Planning your first week…")) {
            lock.withLock {
                rules = r
                store.writeRules(r)
            }
            askingAgain = false
            load()
            // 다시 한 질문이면 이번 주 계획이 이미 있음 → 남은 시간만 다시 짜서 고르게 함
            if (again) {
                replanFrom(LocalDateTime.now(), tr("조건 바뀜", "settings changed"), r, dropTodayFrom = null)
                requestedTab = TAB_PLAN
            }
        }
    }

    /** 처음 질문을 다시 하는 중 (삼성헬스 권한 창에 다녀와도 질문 화면 유지) */
    private var askingAgain = false

    fun cancelOnboarding() {
        askingAgain = false
        needsOnboarding = false
    }

    /** 알림 [다시 짜기]: 그 칸은 안 한 걸로 두고 지금 이후를 다시 짬. 다시 짠 계획은 [이걸로 바꾸기] 전까지 안 씀. */
    fun replanAfterCheck(keys: List<String>) = scope.launch {
        load()
        val s = lock.withLock {
            keys.forEach { store.addChecked(it) }
            store.read().plan?.sessions?.firstOrNull { PlanOps.key(it) in keys && !it.done }
        }
        val cause = if (s == null) tr("운동 기록 확인", "missed workout") else tr("${Reasons.at(s)} ${Reasons.what(s)} 안 함", "missed ${Reasons.what(s)}, ${Reasons.at(s)}")
        replanFrom(LocalDateTime.now(), cause, rules, dropTodayFrom = null)
        requestedTab = TAB_PLAN
    }

    /** '내 설정' → 처음 질문 다시 하기 (끝내면 규칙을 새로 저장하고 지금 이후 다시 짬). */
    fun restartOnboarding() {
        askingAgain = true
        needsOnboarding = true
    }

    /** [이걸로 바꾸기] → 다시 짠 계획으로 바꿈. 그사이 계획이 바뀌었으면 다시 짜서 다시 물음. */
    fun acceptReplan() = scope.launch {
        val result = lock.withLock { PlanOps.accept(context) }
        replanNote = when (result) {
            PlanOps.Accept.APPLIED -> null
            PlanOps.Accept.REPLANNED_AGAIN -> tr("그사이 계획이 바뀌어 지금 계획으로 다시 짰어요. 확인하고 다시 골라 주세요", "Your plan changed, so we made a new suggestion. Review and choose again")
            PlanOps.Accept.NOTHING -> tr("고를 계획이 없어요 (지난주 계획이었거나 이미 골랐어요)", "This plan is no longer available")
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

    private var previewKey: Any? = null
    private var previewPlan: WeekPlan? = null

    /**
     * 다음 주 미리보기 (12/13 사용자 요청). 이번 주 남은 계획은 할 것으로 보고 다음 주를 짬 (하체 간격·번갈아 이어가려고).
     * 저장하지 않음. 실제 다음 주 계획은 그 주에 앱을 열면 그때 기록·날씨로 새로 짬.
     */
    suspend fun nextWeekPreview(): WeekPlan? {
        val p = plan ?: return null
        val key = listOf(rules, p, weatherHours)
        if (key == previewKey) return previewPlan
        val now = LocalDateTime.now()
        val carry = p.sessions.filter { it.done || it.end > now }.map { if (it.done) it else it.copy(done = true) }
        val next = compute(rules, p.weekStart.plusWeeks(1), PlanOps.doneOf(carry, rules), replanFrom = null, previous = null)
        previewKey = key
        previewPlan = next
        return next
    }

    private fun weekMet() = rules.minimumRules.all { m -> progress(m).let { (h, n) -> h >= n } }

    /** 「운동 시작」 — 시작한 시각만 기억 (계획 시간은 그대로). */
    fun start(s: PlannedSession) = scope.launch {
        val st = Started(PlanOps.key(s), LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString())
        lock.withLock { store.writeStarted(st) }
        started = st
    }

    /** 위젯 [운동 시작]. 오늘 아직 안 한 칸일 때만 (위젯이 옛 모습이면 앱만 열림) */
    fun startFor(key: String) = scope.launch {
        load()
        val s = todo(key) ?: return@launch
        requestedTab = TAB_TODAY
        if (started?.key != key) start(s)
    }

    /** 위젯 [기록 확인] */
    fun checkFor(key: String) = scope.launch {
        load()
        val s = todo(key) ?: return@launch
        requestedTab = TAB_TODAY
        checkRecord(s)
    }

    private fun todo(key: String) = plan?.sessions?.firstOrNull { PlanOps.key(it) == key && !it.done && it.date == LocalDate.now() && key !in checked }

    /** 「시작 취소」 — 시작 안 한 것으로. 계획·기록은 그대로 */
    fun cancelStart() = scope.launch {
        lock.withLock { store.writeStarted(null) }
        started = null
    }

    /** 「운동 시작」을 누른 시각 */
    val startedAt: LocalDateTime?
        get() = started?.time

    /** 「운동 끝」 — 시작을 누른 때부터 지금까지를 기록. 삼성헬스 기록이 있으면(나중에 와도) 그 시각·시간으로 바뀜 */
    fun finish(s: PlannedSession) = scope.launch {
        val now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        val from = (startedAt ?: s.start).truncatedTo(ChronoUnit.MINUTES)
        save { PlanOps.record(context, PlanOps.key(s), from, ChronoUnit.MINUTES.between(from, now).toInt().coerceAtLeast(1)) }
    }

    /** 직접 입력 저장. s = null 이면 계획에 없던 운동 */
    fun saveManual(s: PlannedSession?, activity: String, part: String?, start: LocalDateTime, minutes: Int) = scope.launch {
        manual = null
        save {
            if (s == null) PlanOps.recordExtra(context, activity, part, start, minutes)
            else PlanOps.record(context, PlanOps.key(s), start, minutes)
        }
    }

    private suspend fun save(block: suspend () -> Unit) {
        val before = goals()
        lock.withLock { block() }
        load()
        cheer(before)
    }

    /** 「완료 취소」 (직접 입력한 기록만. 삼성헬스 기록은 삼성헬스에서 지우면 같이 취소됨) */
    fun undo(s: PlannedSession) = scope.launch {
        lock.withLock { PlanOps.undo(context, PlanOps.key(s)) }
        load()
    }

    /** 「부위 바꾸기」 — 실제로 한 부위로 고치고, 남은 헬스 부위를 다시 짜서 고르게 함 */
    fun pickPart(s: PlannedSession, part: String) = scope.launch {
        if (working != null || part == s.part) return@launch
        lock.withLock { PlanOps.pickPart(context, PlanOps.key(s), part) }
        load()
        replanFrom(LocalDateTime.now(), tr("${Reasons.at(s)} ${shownName(s.name)} 부위 바꿈: $part", "${shownName(s.name)}, ${Reasons.at(s)}, changed to ${shownName(part)}"), rules, dropTodayFrom = null)
        requestedTab = TAB_PLAN
    }

    /** 알림 [직접 입력] */
    fun enterFor(key: String) = scope.launch {
        val s = lock.withLock { store.read().plan?.sessions?.firstOrNull { PlanOps.key(it) == key && !it.done } }
        if (s != null) manual = ManualEntry(s)
    }

    /** 「기록 확인」 — 삼성헬스 기록을 지금 맞춤. 있으면 바로 '함', 없으면 직접 입력할지 물어봄. */
    fun checkRecord(s: PlannedSession) = scope.launch {
        load()
        val list = plan?.sessions.orEmpty()
        val left = list.firstOrNull { PlanOps.key(it) == PlanOps.key(s) && !it.done } ?: return@launch
        val readable = health == HealthRecords.Link.ON || health == HealthRecords.Link.PARTIAL
        recordAsk = RecordAsk(
            left,
            if (readable) RecordMatcher.question(left, list, rules)
            else tr("삼성헬스와 연결되지 않아 기록을 볼 수 없어요. '기록' 탭에서 연결하거나 직접 입력해 주세요.", "Samsung Health isn't connected. Connect it in the History tab or log your workout manually."),
        )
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
            // 쉬는 날로 옮기면 그날 다시 운동하는 것
            if (to.session.date == store.read().restDay) {
                store.writeRestDay(null)
                restDay = null
            }
            plan = commit(moveSession(rules, p, s, to.session))
        }
    }

    /** 운동 30분 전 알림 켜기·끄기. 계획은 그대로 두고 알림만 다시 걺. 폰 권한이 바뀐 뒤에도 부름 */
    fun setReminder(on: Boolean) = scope.launch {
        lock.withLock {
            rules = rules.copy(reminderMinutesBefore = if (on) REMINDER_MINUTES else 0)
            store.writeRules(rules)
            store.read().plan?.let { plan = commit(it) }
        }
    }

    /** 쉬기로 함: 오늘 알림부터 끔 (계획을 바꿀지는 그다음에 고름) */
    private suspend fun restToday() {
        val today = LocalDate.now()
        PlanOps.rest(context, today)
        restDay = today
    }

    /** '오늘은 쉬기' — 오늘 남은 운동은 빼고 내일부터 다시 짬. 오늘 알림은 누르자마자 끔 (12/21). */
    fun skipToday() = scope.launch {
        if (working != null) return@launch
        lock.withLock { restToday() }
        replanFrom(LocalDate.now().plusDays(1).atStartOfDay(), tr("오늘 운동 못 함", "rest day today"), rules, dropTodayFrom = LocalDate.now())
    }

    /** 규칙 저장 → 지금 이후만 다시 짬. */
    fun saveRules(r: Rules, cause: String = tr("조건 바뀜", "settings changed")) = scope.launch {
        lock.withLock {
            rules = r
            store.writeRules(r)
        }
        replanFrom(LocalDateTime.now(), cause, r, dropTodayFrom = null)
    }

    /** 다시 짜서 '고르는 중'으로 저장 (지금 계획은 그대로). */
    private suspend fun replanFrom(
        from: LocalDateTime, cause: String, r: Rules, dropTodayFrom: LocalDate?,
    ) = lock.withLock {
        if (plan == null) return@withLock
        val rp = busy(tr("계획 다시 짜는 중…", "Replanning…")) { PlanOps.replan(context, from, cause, r, dropTodayFrom) } ?: return@withLock
        replan = rp
        pending = true
        replanNote = null
        checked = store.read().checked
    }

    /** 계획 저장 + 알림 다시 걸기. */
    private suspend fun commit(p: WeekPlan): WeekPlan = PlanOps.commit(context, p, rules)

    private suspend fun compute(
        r: Rules, week: LocalDate, done: List<DoneRecord>, replanFrom: LocalDateTime?, previous: List<PlannedSession>?,
    ): WeekPlan = PlanOps.compute(r, week, done, replanFrom, previous, store.read())

    private val UNKNOWN_AT = java.time.format.DateTimeFormatter.ofPattern("M/d HH:mm")
    private fun thisWeek(): LocalDate = PlanOps.thisWeek()

    companion object {
        /** 탭 번호: 오늘 0 / 플랜 1 / 기록 2 / 내 설정 3 */
        const val TAB_TODAY = 0
        const val TAB_PLAN = 1
        const val TAB_SETTINGS = 3
    }
}
