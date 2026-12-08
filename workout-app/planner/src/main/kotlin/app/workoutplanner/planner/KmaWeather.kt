package app.workoutplanner.planner

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * 날씨 예보 → 엔진 입력(WeatherHour).
 * - 기상청 단기예보 (공공데이터포털 VilageFcstInfoService_2.0 / getVilageFcst): 기온(TMP)·강수형태(PTY). 가까운 날은 1시간, 2024-11에 늘어난 뒤쪽(최대 5일)은 3시간 간격
 * - 에어코리아 대기질 예보통보 (ArpltnInforInqireSvc / getMinuDustFrcstDspth): 지역별 PM10·PM2.5 등급, 오늘~모레
 * 네트워크는 앱이 하고, 여기서는 주소 만들기·응답 읽기·합치기만 (폰 없이 테스트).
 */
class WeatherApiException(message: String) : Exception(message)

/** 기상청 격자 (위경도 → nx, ny). 기상청 활용가이드의 람베르트 정각원추 변환. */
object KmaGrid {
    data class Point(val nx: Int, val ny: Int)

    fun toGrid(lat: Double, lon: Double): Point {
        val re = 6371.00877 / 5.0
        val deg = PI / 180.0
        val slat1 = 30.0 * deg
        val slat2 = 60.0 * deg
        val olon = 126.0 * deg
        val olat = 38.0 * deg
        var sn = tan(PI * 0.25 + slat2 * 0.5) / tan(PI * 0.25 + slat1 * 0.5)
        sn = ln(cos(slat1) / cos(slat2)) / ln(sn)
        var sf = tan(PI * 0.25 + slat1 * 0.5)
        sf = sf.pow(sn) * cos(slat1) / sn
        val ro = re * sf / tan(PI * 0.25 + olat * 0.5).pow(sn)
        val ra = re * sf / tan(PI * 0.25 + lat * deg * 0.5).pow(sn)
        var theta = lon * deg - olon
        if (theta > PI) theta -= 2.0 * PI
        if (theta < -PI) theta += 2.0 * PI
        theta *= sn
        val x = floor(ra * sin(theta) + 43 + 0.5).toInt()
        val y = floor(ro - ra * cos(theta) + 136 + 0.5).toInt()
        return Point(x, y)
    }
}

private val lenient = Json { ignoreUnknownKeys = true }

private fun parseRoot(text: String, what: String): JsonObject {
    val t = text.trim()
    // 키 오류 등은 JSON 이 아니라 XML 로 옴
    if (!t.startsWith("{")) throw WeatherApiException("$what 응답이 JSON 이 아님: ${t.take(200)}")
    val root = lenient.parseToJsonElement(t).jsonObject
    val resp = root["response"]?.jsonObject ?: throw WeatherApiException("$what 응답 형식 다름: ${t.take(200)}")
    val header = resp["header"]?.jsonObject
    val code = header?.get("resultCode")?.jsonPrimitive?.content
    if (code != null && code != "00") {
        throw WeatherApiException("$what 오류 $code ${header["resultMsg"]?.jsonPrimitive?.content.orEmpty()}")
    }
    return resp["body"]?.jsonObject ?: JsonObject(emptyMap())
}

/** body.items 가 배열이거나 { item: [...] } 인 두 가지 모양 다 읽음 */
private fun items(body: JsonObject): List<JsonObject> {
    val items: JsonElement = body["items"] ?: return emptyList()
    val arr: JsonArray = when (items) {
        is JsonArray -> items
        is JsonObject -> items["item"]?.jsonArray ?: return emptyList()
        else -> return emptyList()
    }
    return arr.map { it.jsonObject }
}

private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.content

private fun enc(key: String) = URLEncoder.encode(key, Charsets.UTF_8)

object KmaForecast {
    private const val URL = "https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0/getVilageFcst"
    /** 단기예보 발표 시각 (02·05·08·11·14·17·20·23시), 발표 후 약 10분 뒤부터 받을 수 있음 */
    private val BASE_HOURS = listOf(2, 5, 8, 11, 14, 17, 20, 23)
    private val D = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val T = DateTimeFormatter.ofPattern("HHmm")

    /** now 기준 받을 수 있는 가장 최근 발표 시각 (15분 여유). */
    fun baseTime(now: LocalDateTime): LocalDateTime {
        val t = now.minusMinutes(15)
        val h = BASE_HOURS.lastOrNull { it <= t.hour }
        return if (h != null) t.toLocalDate().atTime(h, 0) else t.toLocalDate().minusDays(1).atTime(23, 0)
    }

    /** serviceKey 는 공공데이터포털의 일반 인증키(Decoding). 여기서 인코딩함. */
    fun url(serviceKey: String, base: LocalDateTime, grid: KmaGrid.Point, page: Int = 1): String =
        "$URL?serviceKey=${enc(serviceKey)}&pageNo=$page&numOfRows=$ROWS&dataType=JSON" +
            "&base_date=${base.format(D)}&base_time=${base.format(T)}&nx=${grid.nx}&ny=${grid.ny}"

    private const val ROWS = 1000

    /** 5일치는 한 쪽(1000줄)을 넘을 수 있어 몇 쪽인지 (첫 쪽 응답의 totalCount) */
    fun pages(firstPage: String): Int {
        val total = parseRoot(firstPage, "기상청 단기예보").str("totalCount")?.toIntOrNull() ?: 0
        return ((total + ROWS - 1) / ROWS).coerceIn(1, 5)
    }

    /**
     * TMP(기온) + PTY(강수형태: 0 없음, 1 비, 2 비/눈, 3 눈, 4 소나기) → 시간별.
     * 기온이 없는 시간은 뺌. 3시간 간격인 날은 사이 시간도 채움.
     */
    fun parse(vararg pages: String): List<WeatherHour> {
        val temp = mutableMapOf<LocalDateTime, Double>()
        val pty = mutableMapOf<LocalDateTime, Int>()
        for (it in pages.flatMap { items(parseRoot(it, "기상청 단기예보")) }) {
            val date = it.str("fcstDate") ?: continue
            val time = it.str("fcstTime") ?: continue
            val at = LocalDateTime.of(LocalDate.parse(date, D), java.time.LocalTime.parse(time, T))
            val v = it.str("fcstValue") ?: continue
            when (it.str("category")) {
                "TMP" -> v.toDoubleOrNull()?.let { t -> temp[at] = t }
                "PTY" -> v.toIntOrNull()?.let { p -> pty[at] = p }
            }
        }
        return fillGaps(temp.keys.sorted().map { at -> WeatherHour(at, (pty[at] ?: 0) != 0, temp.getValue(at)) })
    }

    /**
     * 3시간 간격 예보의 사이 두 시간: 기온은 앞뒤를 이어서, 비·눈은 앞뒤 중 하나라도 있으면 있음(안전한 쪽).
     * 맨 끝 3시간 칸은 끝 값 그대로 두 시간 더. 3시간보다 크게 빈 곳은 예보 없음으로 둠.
     */
    private fun fillGaps(list: List<WeatherHour>): List<WeatherHour> {
        val out = mutableListOf<WeatherHour>()
        var step = 1L
        list.forEachIndexed { i, a ->
            out += a
            val b = list.getOrNull(i + 1)
            if (b != null) step = ChronoUnit.HOURS.between(a.time, b.time)
            if (step !in 2L..3L) return@forEachIndexed
            for (h in 1 until step) out += WeatherHour(
                a.time.plusHours(h), a.precipitation || b?.precipitation == true,
                if (b == null) a.tempC else a.tempC + (b.tempC - a.tempC) * h / step,
            )
        }
        return out
    }
}

object AirKoreaForecast {
    private const val URL = "https://apis.data.go.kr/B552584/ArpltnInforInqireSvc/getMinuDustFrcstDspth"
    private val BAD = setOf("나쁨", "매우나쁨")

    /** InformCode 를 안 주면 PM10·PM25·O3 가 같이 옴 → parse 에서 거름 */
    fun url(serviceKey: String, date: LocalDate): String =
        "$URL?serviceKey=${enc(serviceKey)}&returnType=json&numOfRows=100&pageNo=1&searchDate=$date"

    /**
     * 주소의 시·도 이름 → 예보 권역 이름. 경기·강원은 권역이 둘이라 둘 다 (나쁜 쪽을 따름).
     * 모르면 빈 목록 (미세먼지 기준 안 씀).
     */
    fun regionsOf(adminArea: String?): List<String> {
        val a = adminArea?.replace(" ", "") ?: return emptyList()
        val table = listOf(
            "서울" to listOf("서울"), "부산" to listOf("부산"), "대구" to listOf("대구"), "인천" to listOf("인천"),
            "광주" to listOf("광주"), "대전" to listOf("대전"), "울산" to listOf("울산"), "세종" to listOf("세종"),
            "제주" to listOf("제주"), "경기" to listOf("경기북부", "경기남부"), "강원" to listOf("영서", "영동"),
            "충청북" to listOf("충북"), "충북" to listOf("충북"), "충청남" to listOf("충남"), "충남" to listOf("충남"),
            "전라북" to listOf("전북"), "전북" to listOf("전북"), "전라남" to listOf("전남"), "전남" to listOf("전남"),
            "경상북" to listOf("경북"), "경북" to listOf("경북"), "경상남" to listOf("경남"), "경남" to listOf("경남"),
        )
        return table.firstOrNull { a.startsWith(it.first) }?.second.orEmpty()
    }

    /**
     * 날짜별 "나쁨 이상" 여부. PM10·PM2.5 중 하나라도, 권역 중 하나라도 나쁨이면 true.
     * 같은 날짜 예보가 여러 번 발표되면 가장 늦은 발표(dataTime)를 씀.
     */
    fun parse(json: String, regions: List<String>): Map<LocalDate, Boolean> {
        if (regions.isEmpty()) return emptyMap()
        val body = parseRoot(json, "에어코리아 예보")
        val latest = mutableMapOf<Pair<String, String>, JsonObject>() // (코드, 날짜) → 최신 발표
        for (it in items(body)) {
            val code = it.str("informCode") ?: continue
            if (code != "PM10" && code != "PM25") continue
            val date = it.str("informData") ?: continue
            val k = code to date
            val prev = latest[k]
            if (prev == null || (it.str("dataTime") ?: "") > (prev.str("dataTime") ?: "")) latest[k] = it
        }
        val out = mutableMapOf<LocalDate, Boolean>()
        for ((k, item) in latest) {
            val date = runCatching { LocalDate.parse(k.second) }.getOrNull() ?: continue
            val grades = (item.str("informGrade") ?: "").split(",").mapNotNull {
                val p = it.split(":")
                if (p.size == 2) p[0].trim() to p[1].trim() else null
            }.toMap()
            val bad = regions.any { grades[it] in BAD }
            out[date] = (out[date] ?: false) || bad
        }
        return out
    }
}

/** 기상청 시간별 날씨에 날짜별 미세먼지 나쁨을 얹음. */
fun mergeDust(hours: List<WeatherHour>, dustBad: Map<LocalDate, Boolean>): List<WeatherHour> =
    hours.map { it.copy(dustBad = dustBad[it.time.toLocalDate()] == true) }

/**
 * 계획을 다시 짤 만큼 날씨가 바뀌었나: 앞으로의 시간 중 고른 조건(비·눈, 미세먼지, 기온 범위 밖)이 하나라도 달라지면 true.
 * (안 고른 조건이나, 범위 안에서 기온이 바뀐 것만으로는 다시 안 짬)
 */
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
