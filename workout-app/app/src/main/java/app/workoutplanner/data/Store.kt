package app.workoutplanner.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.workoutplanner.planner.PlanJson
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.WeekPlan
import app.workoutplanner.planner.WeatherHour
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** 다시 짠 기록 (변경 화면용): 언제·왜, 전→후, 이유 문장. */
@Serializable
data class Replan(
    val at: String,
    val cause: String,
    val before: List<PlannedSession>,
    val after: List<PlannedSession>,
    val reasons: List<String>,
)

/** 받아 둔 날씨 (기상청 시간별 + 에어코리아 미세먼지). fetchedAt = "yyyy-MM-ddTHH:mm". */
@Serializable
data class WeatherCache(val fetchedAt: String, val hours: List<WeatherHour>, val note: String? = null)

/** 날씨 받을 위치 (폰 위치 한 번). adminArea = 시·도 이름 (미세먼지 권역용). 폰 안에만 저장. */
@Serializable
data class SavedLocation(val lat: Double, val lon: Double, val adminArea: String?)

/** 저장된 것 한 번에 읽기. 없거나 깨졌으면 null. */
data class Snapshot(
    val rules: Rules?,
    val plan: WeekPlan?,
    val replan: Replan?,
    val alarms: Set<Int>,
    /** 워치 기록 확인을 끝낸 칸 (다시 안 물음) */
    val checked: Set<String> = emptySet(),
    /** 다시 짜기 전 계획 (되돌리기용) */
    val beforeReplan: WeekPlan? = null,
    val weather: WeatherCache? = null,
    val location: SavedLocation? = null,
)

// 프로세스 안에서 하나만 (앱·BootReceiver 같이 씀)
private val Context.workoutStore: DataStore<Preferences> by preferencesDataStore(name = "workout")

/** 규칙·계획·알림 번호를 DataStore 에 JSON 문자열로 저장. */
class Store(context: Context) {
    private val ds = context.applicationContext.workoutStore

    private object K {
        val RULES = stringPreferencesKey("rules")
        val PLAN = stringPreferencesKey("plan")
        val REPLAN = stringPreferencesKey("replan")
        val ALARMS = stringSetPreferencesKey("alarms")
        val CHECKED = stringSetPreferencesKey("checked")
        val BEFORE = stringPreferencesKey("before_replan")
        val WEATHER = stringPreferencesKey("weather")
        val LOCATION = stringPreferencesKey("location")
    }

    suspend fun read(): Snapshot {
        val p = ds.data.first()
        val j = PlanJson.json
        return Snapshot(
            rules = p[K.RULES]?.let { runCatching { PlanJson.rules(it) }.getOrNull() },
            plan = p[K.PLAN]?.let { runCatching { j.decodeFromString(WeekPlan.serializer(), it) }.getOrNull() },
            replan = p[K.REPLAN]?.let { runCatching { j.decodeFromString(Replan.serializer(), it) }.getOrNull() },
            alarms = p[K.ALARMS].orEmpty().mapNotNull { it.toIntOrNull() }.toSet(),
            checked = p[K.CHECKED].orEmpty(),
            beforeReplan = p[K.BEFORE]?.let { runCatching { j.decodeFromString(WeekPlan.serializer(), it) }.getOrNull() },
            weather = p[K.WEATHER]?.let { runCatching { j.decodeFromString(WeatherCache.serializer(), it) }.getOrNull() },
            location = p[K.LOCATION]?.let { runCatching { j.decodeFromString(SavedLocation.serializer(), it) }.getOrNull() },
        )
    }

    suspend fun writeRules(rules: Rules) = ds.edit { it[K.RULES] = PlanJson.toJson(rules) }

    suspend fun writePlan(plan: WeekPlan) = ds.edit { it[K.PLAN] = PlanJson.toJson(plan) }

    suspend fun writeReplan(replan: Replan) =
        ds.edit { it[K.REPLAN] = PlanJson.json.encodeToString(Replan.serializer(), replan) }

    suspend fun writeAlarms(codes: Set<Int>) = ds.edit { it[K.ALARMS] = codes.map(Int::toString).toSet() }

    suspend fun addChecked(key: String) = ds.edit { it[K.CHECKED] = it[K.CHECKED].orEmpty() + key }

    suspend fun writeBeforeReplan(plan: WeekPlan?) = ds.edit {
        if (plan == null) it.remove(K.BEFORE) else it[K.BEFORE] = PlanJson.toJson(plan)
    }

    suspend fun writeWeather(w: WeatherCache) =
        ds.edit { it[K.WEATHER] = PlanJson.json.encodeToString(WeatherCache.serializer(), w) }

    suspend fun writeLocation(l: SavedLocation) =
        ds.edit { it[K.LOCATION] = PlanJson.json.encodeToString(SavedLocation.serializer(), l) }

    /** 규칙이 저장돼 있으면 첫 실행 질문을 끝낸 것 */
    suspend fun hasRules(): Boolean = ds.data.first()[K.RULES] != null
}
