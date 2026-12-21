package app.workoutplanner.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.workoutplanner.planner.Backup
import app.workoutplanner.planner.PlanJson
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.WeekPlan
import app.workoutplanner.planner.WeatherHour
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import app.workoutplanner.planner.SessionChange
import app.workoutplanner.widget.Widgets
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 다시 짠 기록 (다시 짜기 화면용): 언제·왜, 다시 짠 남은 계획, 이유 문장.
 * decision: null = 아직 안 고름, "바꿈" = 이 계획으로 바꿈, "유지" = 지금 계획 유지.
 */
@Serializable
data class Replan(
    val at: String,
    val cause: String,
    val before: List<PlannedSession>,
    val after: List<PlannedSession>,
    val reasons: List<String>,
    val decision: String? = null,
    /** 바뀐 칸마다 이유 (12/08). 예전 저장값에는 없음 */
    val changes: List<SessionChange> = emptyList(),
)

/** 「운동 시작」을 누른 칸 (key = PlanOps.key). at = 시작한 날짜·시각 (예전 저장값은 시각만) */
@Serializable
data class Started(val key: String, val at: String) {
    val time: LocalDateTime?
        get() = runCatching { LocalDateTime.parse(at) }.getOrNull() ?: runCatching { LocalDate.now().atTime(LocalTime.parse(at)) }.getOrNull()
}

/**
 * 다시 짠 계획 (사용자가 [이걸로 바꾸기]를 누르기 전까지는 적용 안 함).
 * base = 다시 짤 때의 계획. 누를 때 계획이 그사이 바뀌었으면 지금 계획으로 다시 짜서 다시 물음.
 * from·dropTodayFrom = ISO 문자열 (다시 짤 때 그대로 씀).
 */
@Serializable
data class PendingReplan(
    val from: String,
    val dropTodayFrom: String? = null,
    val base: WeekPlan,
    val proposed: WeekPlan,
    /** 그날 고정 일정은 남기고 쉼 (PlanOps.replan keepFixed) */
    val keepFixed: Boolean = false,
)

/** 받아 둔 날씨 (Open-Meteo 시간별 날씨·미세먼지). fetchedAt = "yyyy-MM-ddTHH:mm". */
@Serializable
data class WeatherCache(val fetchedAt: String, val hours: List<WeatherHour>, val note: String? = null)

/** 날씨 받을 위치 (폰 위치 한 번). adminArea = 시·도 이름 (화면 표시용). 폰 안에 저장, 예보를 물을 때 약 1km 단위로만 보냄. */
@Serializable
data class SavedLocation(val lat: Double, val lon: Double, val adminArea: String?)

/** 저장된 것 한 번에 읽기. 없거나 깨졌으면 null. */
data class Snapshot(
    val rules: Rules?,
    val plan: WeekPlan?,
    val replan: Replan?,
    val alarms: Set<Int>,
    /** 기록 확인을 끝낸 칸 (다시 안 물음) */
    val checked: Set<String> = emptySet(),
    /** 다시 짠 계획 (바꿀지 유지할지 고르는 중) */
    val pending: PendingReplan? = null,
    val weather: WeatherCache? = null,
    val location: SavedLocation? = null,
    /** 지금 계획에서 자동으로 바뀐 칸 (이유 표시용) */
    val changes: List<SessionChange> = emptyList(),
    val started: Started? = null,
    /** 지금까지 한 운동 (이번 달 기록·지난주 보기) */
    val history: List<PlannedSession> = emptyList(),
    /** 「오늘은 쉬기」를 누른 날. 그날은 알림이 안 오고, 다시 짜도 그날에는 안 넣음 (12/21) */
    val restDay: LocalDate? = null,
    /** 운동 확인 알림을 마지막으로 보낸 날 (하루 한 번만) */
    val askedDay: LocalDate? = null,
)

// 프로세스 안에서 하나만 (앱·BootReceiver 같이 씀)
private val Context.workoutStore: DataStore<Preferences> by preferencesDataStore(name = "workout")

/** 규칙·계획·알림 번호를 DataStore 에 JSON 문자열로 저장. */
class Store(context: Context) {
    private val app = context.applicationContext
    private val ds = app.workoutStore

    private object K {
        val RULES = stringPreferencesKey("rules")
        val PLAN = stringPreferencesKey("plan")
        val REPLAN = stringPreferencesKey("replan")
        val ALARMS = stringSetPreferencesKey("alarms")
        val CHECKED = stringSetPreferencesKey("checked")
        val BEFORE = stringPreferencesKey("before_replan") // 예전 되돌리기용 (지금은 안 씀, 남아 있으면 지움)
        val PENDING = stringPreferencesKey("pending_replan")
        val WEATHER = stringPreferencesKey("weather")
        val LOCATION = stringPreferencesKey("location")
        val CHANGES = stringPreferencesKey("changes")
        val STARTED = stringPreferencesKey("started")
        val HISTORY = stringPreferencesKey("history")
        val REST = stringPreferencesKey("rest_day")
        val ASKED = stringPreferencesKey("asked_day")
        val UPGRADES = stringSetPreferencesKey("upgrades")
        /** 오늘 화면 권유 중 이미 답한 것 (잠: "sleep:날짜", 운동 시각: TimeAdvice.key) */
        val ADVICE = stringSetPreferencesKey("advice_seen")
    }

    suspend fun read(): Snapshot {
        val p = ds.data.first()
        val j = PlanJson.json
        return Snapshot(
            rules = p[K.RULES]?.let { runCatching { PlanJson.rules(it) }.getOrNull() },
            // 예전 모양(칸의 leg 등)이면 PlanJson 이 새 모양으로 바꿔 읽음
            plan = p[K.PLAN]?.let { runCatching { PlanJson.plan(it) }.getOrNull() },
            replan = p[K.REPLAN]?.let { runCatching { PlanJson.decode(Replan.serializer(), it) }.getOrNull() },
            alarms = p[K.ALARMS].orEmpty().mapNotNull { it.toIntOrNull() }.toSet(),
            checked = p[K.CHECKED].orEmpty(),
            pending = p[K.PENDING]?.let { runCatching { PlanJson.decode(PendingReplan.serializer(), it) }.getOrNull() },
            weather = p[K.WEATHER]?.let { runCatching { j.decodeFromString(WeatherCache.serializer(), it) }.getOrNull() },
            location = p[K.LOCATION]?.let { runCatching { j.decodeFromString(SavedLocation.serializer(), it) }.getOrNull() },
            changes = p[K.CHANGES]?.let { runCatching { j.decodeFromString(CHANGES, it) }.getOrNull() }.orEmpty(),
            started = p[K.STARTED]?.let { runCatching { j.decodeFromString(Started.serializer(), it) }.getOrNull() },
            history = p[K.HISTORY]?.let { runCatching { j.decodeFromString(SESSIONS, it) }.getOrNull() }.orEmpty(),
            restDay = p[K.REST]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            askedDay = p[K.ASKED]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
    }

    /** 위젯에 보이는 것을 고침 → 홈 화면 위젯도 바로 새로 그림 */
    private suspend fun shown(change: suspend (MutablePreferences) -> Unit) {
        ds.edit(change)
        Widgets.refresh(app)
    }

    suspend fun writeRules(rules: Rules) = shown { it[K.RULES] = PlanJson.toJson(rules) }

    suspend fun writePlan(plan: WeekPlan) = shown { it[K.PLAN] = PlanJson.toJson(plan) }

    suspend fun writeReplan(replan: Replan) =
        ds.edit { it[K.REPLAN] = PlanJson.json.encodeToString(Replan.serializer(), replan) }

    suspend fun writeAlarms(codes: Set<Int>) = ds.edit { it[K.ALARMS] = codes.map(Int::toString).toSet() }

    suspend fun writeRestDay(d: LocalDate?) = ds.edit { if (d == null) it.remove(K.REST) else it[K.REST] = d.toString() }

    suspend fun writeAskedDay(d: LocalDate) = ds.edit { it[K.ASKED] = d.toString() }

    suspend fun addChecked(key: String) = shown { it[K.CHECKED] = it[K.CHECKED].orEmpty() + key }

    suspend fun removeChecked(key: String) = shown { it[K.CHECKED] = it[K.CHECKED].orEmpty() - key }

    suspend fun writePending(p: PendingReplan?) = shown {
        it.remove(K.BEFORE)
        if (p == null) it.remove(K.PENDING) else it[K.PENDING] = PlanJson.json.encodeToString(PendingReplan.serializer(), p)
    }

    suspend fun writeWeather(w: WeatherCache) =
        ds.edit { it[K.WEATHER] = PlanJson.json.encodeToString(WeatherCache.serializer(), w) }

    suspend fun writeLocation(l: SavedLocation) =
        ds.edit { it[K.LOCATION] = PlanJson.json.encodeToString(SavedLocation.serializer(), l) }

    suspend fun writeChanges(c: List<SessionChange>) = ds.edit { it[K.CHANGES] = PlanJson.json.encodeToString(CHANGES, c) }

    suspend fun writeStarted(s: Started?) = shown {
        if (s == null) it.remove(K.STARTED) else it[K.STARTED] = PlanJson.json.encodeToString(Started.serializer(), s)
    }

    suspend fun writeHistory(h: List<PlannedSession>) = ds.edit { it[K.HISTORY] = PlanJson.json.encodeToString(SESSIONS, h) }

    private companion object {
        val CHANGES = ListSerializer(SessionChange.serializer())
        val SESSIONS = ListSerializer(PlannedSession.serializer())
    }

    /** 규칙이 저장돼 있으면 첫 실행 질문을 끝낸 것 */
    /** 저장된 규칙을 앱 업데이트에 맞춰 한 번만 바꿨는지 */
    suspend fun upgraded(name: String): Boolean = name in ds.data.first()[K.UPGRADES].orEmpty()
    suspend fun markUpgraded(name: String) = ds.edit { it[K.UPGRADES] = it[K.UPGRADES].orEmpty() + name }

    suspend fun adviceSeen(): Set<String> = ds.data.first()[K.ADVICE].orEmpty()
    suspend fun addAdviceSeen(key: String) = ds.edit { it[K.ADVICE] = it[K.ADVICE].orEmpty() + key }

    /** 내보내기 파일 내용. 규칙이 없으면(첫 질문 전) null */
    suspend fun backup(at: String): Backup? {
        val p = ds.data.first()
        return Backup(
            exportedAt = at, rules = p[K.RULES] ?: return null, plan = p[K.PLAN], history = p[K.HISTORY],
            checked = p[K.CHECKED].orEmpty(), upgrades = p[K.UPGRADES].orEmpty(), adviceSeen = p[K.ADVICE].orEmpty(),
        )
    }

    /** 가져온 파일로 통째로 바꿈 (한 번에 저장). 이 폰의 위치·날씨·걸어 둔 알림 번호는 그대로 둠 */
    suspend fun restore(b: Backup) = shown { p ->
        p[K.RULES] = b.rules
        if (b.plan == null) p.remove(K.PLAN) else p[K.PLAN] = b.plan!!
        if (b.history == null) p.remove(K.HISTORY) else p[K.HISTORY] = b.history!!
        p[K.CHECKED] = b.checked
        p[K.UPGRADES] = b.upgrades
        p[K.ADVICE] = b.adviceSeen
        listOf(K.REPLAN, K.BEFORE, K.PENDING, K.CHANGES, K.STARTED, K.REST).forEach { p.remove(it) }
    }

    suspend fun hasRules(): Boolean = ds.data.first()[K.RULES] != null
}
