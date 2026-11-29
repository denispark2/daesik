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

/** 저장된 것 한 번에 읽기. 없거나 깨졌으면 null. */
data class Snapshot(
    val rules: Rules?,
    val plan: WeekPlan?,
    val replan: Replan?,
    val alarms: Set<Int>,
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
    }

    suspend fun read(): Snapshot {
        val p = ds.data.first()
        val j = PlanJson.json
        return Snapshot(
            rules = p[K.RULES]?.let { runCatching { PlanJson.rules(it) }.getOrNull() },
            plan = p[K.PLAN]?.let { runCatching { j.decodeFromString(WeekPlan.serializer(), it) }.getOrNull() },
            replan = p[K.REPLAN]?.let { runCatching { j.decodeFromString(Replan.serializer(), it) }.getOrNull() },
            alarms = p[K.ALARMS].orEmpty().mapNotNull { it.toIntOrNull() }.toSet(),
        )
    }

    suspend fun writeRules(rules: Rules) = ds.edit { it[K.RULES] = PlanJson.toJson(rules) }

    suspend fun writePlan(plan: WeekPlan) = ds.edit { it[K.PLAN] = PlanJson.toJson(plan) }

    suspend fun writeReplan(replan: Replan) =
        ds.edit { it[K.REPLAN] = PlanJson.json.encodeToString(Replan.serializer(), replan) }

    suspend fun writeAlarms(codes: Set<Int>) = ds.edit { it[K.ALARMS] = codes.map(Int::toString).toSet() }
}
