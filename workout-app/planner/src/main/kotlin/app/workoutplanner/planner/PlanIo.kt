package app.workoutplanner.planner

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

/** 규칙·요청·결과 JSON 저장/읽기. */
object PlanJson {
    val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /** 규칙 읽기. 예전 모양(종목 고정·하체 규칙 따로)이면 새 모양으로 바꿔 읽음. */
    fun rules(text: String): Rules = json.decodeFromJsonElement(Rules.serializer(), Migration.rules(json.parseToJsonElement(text)))
        .let { it.copy(reminderMinutesBefore = if (it.reminderMinutesBefore > 0) REMINDER_MINUTES else 0) }
    fun toJson(rules: Rules): String = json.encodeToString(Rules.serializer(), rules)
    /** 요청 읽기 (규칙·기록·이전 계획 모두 예전 모양이면 바꿈). */
    fun request(text: String): PlanRequest {
        val obj = json.parseToJsonElement(text).jsonObject
        val rules = obj["rules"]?.let { Migration.rules(it) }
        val upgraded = Migration.sessions(JsonObject(if (rules == null) obj else obj + ("rules" to rules)))
        return json.decodeFromJsonElement(PlanRequest.serializer(), upgraded)
    }
    fun toJson(plan: WeekPlan): String = json.encodeToString(WeekPlan.serializer(), plan)
    /** 저장된 계획 읽기 (예전 모양 칸: leg → part "하체", 이름 채움). */
    fun plan(text: String): WeekPlan = decode(WeekPlan.serializer(), text)
    /** 계획 칸이 들어 있는 아무 저장값 읽기 (예전 모양 칸 바꿈). */
    fun <T> decode(serializer: KSerializer<T>, text: String): T =
        json.decodeFromJsonElement(serializer, Migration.sessions(json.parseToJsonElement(text)))
}

/**
 * 예전 저장 모양 → 새 모양.
 * 예전: 종목 고정(SWIM_LESSON·FREE_SWIM·GYM·RUN), minimums(종목별), legs(하체 규칙), fill.extraOrder 기본값, 칸의 leg.
 * 새로: 운동 목록(id 는 예전 이름 그대로), 규칙 틀(count·gap·exclude), 우선순위(러닝 → 하체 → 헬스), 칸의 part.
 */
object Migration {
    const val LEG = "하체"

    /** 예전 종목 → (이름, 묶음, 워치 기록 종류, 부위). 워치 종류는 예전 HealthRecords.activityOf 와 같음 */
    private val OLD = mapOf(
        "SWIM_LESSON" to OldActivity("수영 강습", "수영", emptyList(), emptyList()),
        "FREE_SWIM" to OldActivity("자유수영", "수영", listOf("SWIMMING_POOL", "SWIMMING_OPEN_WATER"), emptyList()),
        "GYM" to OldActivity("헬스", "헬스", listOf("STRENGTH_TRAINING", "WEIGHTLIFTING"), listOf(LEG)),
        "RUN" to OldActivity("러닝", "러닝", listOf("RUNNING", "RUNNING_TREADMILL"), emptyList()),
    )
    private val OLD_GROUP = mapOf("SWIM" to "수영", "GYM" to "헬스", "RUN" to "러닝")

    private data class OldActivity(val name: String, val group: String, val health: List<String>, val parts: List<String>)

    fun isOldRules(o: JsonObject): Boolean =
        "minimums" in o || "legs" in o ||
            (o["activities"] as? JsonArray)?.any { (it as? JsonObject)?.containsKey("activity") == true } == true

    fun rules(e: JsonElement): JsonElement {
        val o = temp(e as? JsonObject ?: return e)
        if (!isOldRules(o)) return o
        val out = o.toMutableMap()
        out.remove("minimums")
        out.remove("legs")

        // 운동 목록: 예전 ActivityRule → ActivityDef (id 는 예전 이름 그대로라 저장된 계획 칸도 그대로 맞음)
        out["activities"] = JsonArray(o.arr("activities").map { a ->
            val ao = a.jsonObject
            val id = ao.str("activity") ?: "GYM"
            val old = OLD[id]
            buildJsonObject {
                put("id", id)
                put("name", old?.name ?: id)
                old?.group?.let { put("group", it) }
                put("outdoor", ao["outdoor"]?.jsonPrimitive?.booleanOrNull ?: false)
                ao.str("facility")?.let { put("facility", it) }
                put("minutes", ao["preferredMinutes"]?.jsonPrimitive?.intOrNull ?: 60)
                put("healthTypes", JsonArray(old?.health.orEmpty().map { JsonPrimitive(it) }))
                put("parts", JsonArray(old?.parts.orEmpty().map { JsonPrimitive(it) }))
            }
        })

        // 예전 기본값 (없으면 LegRules() = 하체 주 2회, 최대 2회, 하체 날·다음 날 러닝 안 함, 사이 24시간)
        val legs = o["legs"] as? JsonObject
        val legMin = legs?.int("minPerWeek") ?: 2
        val legMax = legs?.int("maxPerWeek") ?: 2
        val noRun = legs?.get("noRunOnLegDayAndNextDay")?.jsonPrimitive?.booleanOrNull ?: true
        val legGap = legs?.int("minHoursBetween") ?: 24
        val leg = target(activity = "GYM", part = LEG)

        val constraints = mutableListOf<JsonElement>()
        o.arr("minimums").forEach { m ->
            val mo = m.jsonObject
            val group = OLD_GROUP[mo.str("category")] ?: mo.str("category") ?: return@forEach
            constraints += buildJsonObject {
                put("type", "count"); put("target", target(group = group)); put("min", mo.int("perWeek") ?: 0)
            }
        }
        if (legMin > 0 || legMax > 0) constraints += buildJsonObject {
            put("type", "count"); put("target", leg); put("min", legMin); put("max", legMax)
        }
        if (legGap > 0 && legMax > 0) constraints += buildJsonObject {
            put("type", "gap"); put("target", leg); put("hours", legGap)
        }
        if (noRun && legMax > 0) constraints += buildJsonObject {
            put("type", "exclude"); put("first", leg); put("then", target(activity = "RUN")); put("days", 1)
        }
        out["constraints"] = JsonArray(constraints)

        // 예전 채우는 순서: 최소 횟수 = 러닝 → 하체 → 헬스 (수영은 빈 시간 채우기로만)
        out["priority"] = JsonArray(listOf(target(activity = "RUN"), leg, target(activity = "GYM")))
        val fill = (o["fill"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
        if ("extraOrder" !in fill) fill["extraOrder"] = JsonArray(listOf("FREE_SWIM", "GYM", "RUN").map { JsonPrimitive(it) })
        out["fill"] = JsonObject(fill)
        return JsonObject(out)
    }

    /** 예전 추위(미만)·폭염(이상) 기준 → 기온 범위. '절대 안 함'만 범위와 같은 뜻이라 옮기고, '가능하면 피함'은 안 고른 것으로 */
    private fun temp(o: JsonObject): JsonObject {
        val w = o["weather"] as? JsonObject ?: return o
        if ("temp" in w) return o
        fun limit(k: String) = (w[k] as? JsonObject)?.takeIf { it.str("severity") == Severity.FORBID.name }
            ?.get("thresholdC")?.jsonPrimitive?.doubleOrNull
        val cold = limit("cold")?.let { ceil(it).toInt() }
        val heat = limit("heat")?.let { ceil(it).toInt() - 1 }
        if (cold == null && heat == null) return o
        val range = buildJsonObject { put("min", cold ?: TempChoices.MIN); put("max", heat ?: TempChoices.MAX) }
        return JsonObject(o + ("weather" to JsonObject(w + ("temp" to range))))
    }

    /** 계획 칸·기록(activity + start 가 있는 것): leg → part, name 없으면 채움. 안쪽까지 모두. */
    fun sessions(e: JsonElement): JsonElement = when (e) {
        is JsonArray -> JsonArray(e.map { sessions(it) })
        is JsonObject -> {
            val m = e.mapValues { (_, v) -> sessions(v) }.toMutableMap()
            val act = (m["activity"] as? JsonPrimitive)?.contentOrNull
            if (act != null && "start" in m && "day" !in m) {
                val leg = (m.remove("leg") as? JsonPrimitive)?.booleanOrNull == true
                if (leg && m["part"] == null) m["part"] = JsonPrimitive(LEG)
                if ("recordedMinutes" !in m && "name" !in m) m["name"] = JsonPrimitive(OLD[act]?.name ?: act)
            }
            JsonObject(m)
        }
        else -> e
    }

    private fun target(group: String? = null, activity: String? = null, part: String? = null) = buildJsonObject {
        group?.let { put("group", it) }
        activity?.let { put("activity", it) }
        part?.let { put("part", it) }
    }

    private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty()
    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
}

/** 사람이 읽는 표 (마크다운). */
fun WeekPlan.toMarkdown(rules: Rules): String = buildString {
    val hm = DateTimeFormatter.ofPattern("HH:mm")
    appendLine("| 날짜 | 1차 | 2차 |")
    appendLine("|---|---|---|")
    for (i in 0L..6L) {
        val d = weekStart.plusDays(i)
        val list = sessions.filter { it.date == d }.sortedBy { it.start }
        val cells = list.map { s ->
            val mark = if (s.done) "✔ " else ""
            val rec = if (s.done) "기록 ${s.record?.minutes ?: (s.minutes - rules.recordPaddingMinutes)}분"
            else "기록 ${s.minutes - rules.recordPaddingMinutes}분까지"
            "$mark${s.start.format(hm)}~${s.end.format(hm)} ${Reasons.what(s)} ($rec)"
        }
        appendLine("| ${Reasons.day(d)} | ${cells.getOrElse(0) { "-" }} | ${cells.drop(1).joinToString(" / ").ifEmpty { "-" }} |")
    }
    appendLine()
    appendLine("| 규칙 | 결과 | 내용 |")
    appendLine("|---|---|---|")
    checks.forEach { appendLine("| ${it.rule} | ${it.status.mark} | ${it.detail} |") }
    if (reasons.isNotEmpty()) {
        appendLine()
        appendLine("바꾼 이유")
        reasons.forEach { appendLine("- $it") }
    }
    if (unmet.isNotEmpty()) {
        appendLine()
        appendLine("지킬 수 없는 규칙")
        unmet.forEach { appendLine("- ${it.rule}: ${it.reason}") }
    }
}
