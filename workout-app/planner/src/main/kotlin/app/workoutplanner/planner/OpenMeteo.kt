package app.workoutplanner.planner

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

class WeatherApiException(message: String) : Exception(message)

/**
 * Open-Meteo 예보 → 엔진 입력(WeatherHour). 전 세계, 인증키 없음, 무료는 비상업용만 (12/09 기상청·에어코리아에서 바꿈).
 * - 날씨: 시간별 기온·강수량·비 올 확률 8일 (일요일에 봐도 다음 주 일요일까지)
 * - 미세먼지: 시간별 PM10·PM2.5 약 5일 (CAMS 모델 값, 측정소 값 아님)
 * 네트워크는 앱이 하고, 여기서는 주소 만들기·응답 읽기만 (폰 없이 테스트).
 */
object OpenMeteo {
    /** 한국 예보 등급 '나쁨' 시작 (㎍/㎥). 원래 하루 평균 기준인데 시간마다 씀 → 나쁜 시간만 피할 수 있음 */
    private const val PM10_BAD = 81.0
    private const val PM25_BAD = 36.0

    fun weatherUrl(lat: Double, lon: Double, zone: ZoneId) =
        "https://api.open-meteo.com/v1/forecast?${at(lat, lon, zone)}&hourly=temperature_2m,precipitation,precipitation_probability&forecast_days=8"

    /** 비 올 확률이 이 이상이면 비·눈으로 봄 (12/14 사용자 결정: 60%) */
    const val RAIN_PROBABILITY = 60.0

    fun airUrl(lat: Double, lon: Double, zone: ZoneId) =
        "https://air-quality-api.open-meteo.com/v1/air-quality?${at(lat, lon, zone)}&hourly=pm10,pm2_5&forecast_days=7"

    /** 위치는 소수 둘째 자리(약 1km)까지만 보냄. 시각은 초로 받아 폰 시간대로 바꿈 (서머타임이 바뀌는 주에도 맞게) */
    private fun at(lat: Double, lon: Double, zone: ZoneId) =
        "latitude=%.2f&longitude=%.2f".format(Locale.ROOT, lat, lon) + "&timeformat=unixtime&timezone=" + URLEncoder.encode(zone.id, "UTF-8")

    /**
     * 강수량·비 올 확률은 '직전 1시간' 값이라 한 칸 당김: 18시 칸(18~19시)의 비 = 19시 값.
     * 비·눈 = 비 올 확률 60% 이상 (12/14: 예전엔 예보 강수량이 있을 때만 → 사실상 확실할 때만 비로 봤음).
     * 확률이 없는 시간만 예전처럼 강수량이 조금이라도 있으면 비·눈.
     * 다음 값이 없는 마지막 시간과 기온이 없는 시간은 뺌 (예보 없음).
     */
    fun weather(json: String, zone: ZoneId): List<WeatherHour> {
        val h = hourly(json, tr("날씨", "Weather"))
        val times = times(h, zone)
        val temp = h.numbers("temperature_2m")
        val rain = h.numbers("precipitation")
        val chance = h.numbers("precipitation_probability")
        return times.indices.mapNotNull { i ->
            val t = temp.getOrNull(i) ?: return@mapNotNull null
            val p = chance.getOrNull(i + 1)
            val r = rain.getOrNull(i + 1)
            if (p == null && r == null) return@mapNotNull null
            WeatherHour(times[i], if (p != null) p >= RAIN_PROBABILITY else r!! > 0.0, t)
        }
    }

    /** 미세먼지 나쁨 이상인 시간 (PM10·PM2.5 중 하나라도). 예보가 없는 시간은 나쁘지 않은 것으로 봄 */
    fun dustBad(json: String, zone: ZoneId): Set<LocalDateTime> {
        val h = hourly(json, tr("미세먼지", "Air quality"))
        val pm10 = h.numbers("pm10")
        val pm25 = h.numbers("pm2_5")
        return times(h, zone).filterIndexed { i, _ ->
            (pm10.getOrNull(i) ?: 0.0) >= PM10_BAD || (pm25.getOrNull(i) ?: 0.0) >= PM25_BAD
        }.toSet()
    }

    private fun hourly(text: String, what: String): JsonObject {
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: throw WeatherApiException(tr("$what 응답을 못 읽음: ${text.take(100)}", "$what: couldn't read response: ${text.take(100)}"))
        if (root["error"]?.jsonPrimitive?.booleanOrNull == true) throw WeatherApiException(tr("$what 오류: ", "$what error: ") + root["reason"]?.jsonPrimitive?.contentOrNull)
        return root["hourly"]?.jsonObject ?: throw WeatherApiException(tr("$what 응답에 시간별 예보가 없음", "$what: no hourly forecast in response"))
    }

    private fun JsonObject.numbers(key: String) = this[key]?.jsonArray?.map { it.jsonPrimitive.doubleOrNull }.orEmpty()

    /** 엔진은 정시만 봄 (30분 단위 시간대인 나라도 정시로) */
    private fun times(h: JsonObject, zone: ZoneId) = h["time"]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.longOrNull }
        .map { LocalDateTime.ofInstant(Instant.ofEpochSecond(it), zone).truncatedTo(ChronoUnit.HOURS) }
}

/** 시간별 날씨에 미세먼지 나쁜 시간을 얹음. */
fun withDust(hours: List<WeatherHour>, bad: Set<LocalDateTime>): List<WeatherHour> = hours.map { it.copy(dustBad = it.time in bad) }

/**
 * 계획을 다시 짤 만큼 날씨가 바뀌었나: 앞으로의 시간 중 고른 조건(비·눈, 미세먼지, 기온 범위 밖)이 하나라도 달라지면 true.
 * (안 고른 조건이나, 범위 안에서 기온이 바뀐 것만으로는 다시 안 짬)
 */
/**
 * 앞으로 할 계획 칸 중 지금 날씨로 '절대 안 함' 조건(비·눈 등)에 걸리는 것.
 * 예보는 안 바뀌었어도 계획이 예전 예보로 짜여 있으면 다시 짜야 해서 (12/14: 전날 예보로 짠 18시 러닝에 비)
 */
fun weatherBlocked(rules: Rules, sessions: List<PlannedSession>, weather: List<WeatherHour>, from: LocalDateTime): List<PlannedSession> {
    val logic = RuleLogic(rules, weather)
    return sessions.filter { !it.done && it.start >= from && logic.hits(it.activity, it.start, it.end).forbidden != null }
}

fun weatherChanged(old: List<WeatherHour>, new: List<WeatherHour>, rules: WeatherRules, from: LocalDateTime): Boolean {
    fun flags(w: WeatherHour) = listOf(
        w.precipitation && rules.precipitation != Severity.IGNORE,
        w.dustBad && rules.dust != Severity.IGNORE,
        rules.temp?.let { w.tempC < it.min || w.tempC > it.max } ?: false,
    )
    // 예보가 없던 시간 = 문제없는 날씨로 봄 (엔진과 같음)
    val fine = listOf(false, false, false)
    val before = old.filter { it.time >= from }.associate { it.time to flags(it) }
    val after = new.filter { it.time >= from }.associate { it.time to flags(it) }
    return after.any { (t, f) -> (before[t] ?: fine) != f } || before.any { (t, f) -> t !in after && f != fine }
}
