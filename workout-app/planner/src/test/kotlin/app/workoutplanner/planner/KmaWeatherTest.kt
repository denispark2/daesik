package app.workoutplanner.planner

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 기상청·에어코리아 응답은 공공데이터포털 문서 모양을 본뜬 예시 (실제 응답으로는 폰·집 컴퓨터에서 확인). */
class KmaWeatherTest {
    @Test
    fun `서울시청 위경도는 기상청 격자 60,127`() {
        assertEquals(KmaGrid.Point(60, 127), KmaGrid.toGrid(37.5665, 126.9780))
    }

    @Test
    fun `발표 시각은 15분 여유 두고 가장 최근 것`() {
        assertEquals(LocalDateTime.of(2026, 12, 2, 5, 0), KmaForecast.baseTime(LocalDateTime.of(2026, 12, 2, 7, 59)))
        assertEquals(LocalDateTime.of(2026, 12, 2, 5, 0), KmaForecast.baseTime(LocalDateTime.of(2026, 12, 2, 8, 14)))
        assertEquals(LocalDateTime.of(2026, 12, 2, 8, 0), KmaForecast.baseTime(LocalDateTime.of(2026, 12, 2, 8, 15)))
        assertEquals(LocalDateTime.of(2026, 12, 1, 23, 0), KmaForecast.baseTime(LocalDateTime.of(2026, 12, 2, 2, 10)))
    }

    @Test
    fun `주소에 키 인코딩과 격자가 들어감`() {
        val u = KmaForecast.url("a+b/c==", LocalDateTime.of(2026, 12, 2, 5, 0), KmaGrid.Point(58, 74))
        assertTrue("serviceKey=a%2Bb%2Fc%3D%3D" in u, u)
        assertTrue("base_date=20261202&base_time=0500&nx=58&ny=74" in u, u)
    }

    private fun item(cat: String, date: String, time: String, v: String) =
        """{"baseDate":"20261202","baseTime":"0500","category":"$cat","fcstDate":"$date","fcstTime":"$time","fcstValue":"$v","nx":58,"ny":74}"""

    @Test
    fun `단기예보 TMP·PTY 를 시간별로 읽음`() {
        val json = """{"response":{"header":{"resultCode":"00","resultMsg":"NORMAL_SERVICE"},
            "body":{"dataType":"JSON","items":{"item":[
            ${item("TMP", "20261202", "0600", "-1")},${item("PTY", "20261202", "0600", "0")},${item("SKY", "20261202", "0600", "1")},
            ${item("TMP", "20261202", "0700", "2")},${item("PTY", "20261202", "0700", "3")},
            ${item("PTY", "20261202", "0800", "1")}
            ]},"pageNo":1,"numOfRows":1000,"totalCount":6}}}"""
        val hours = KmaForecast.parse(json)
        assertEquals(
            listOf(
                WeatherHour(LocalDateTime.of(2026, 12, 2, 6, 0), false, -1.0),
                WeatherHour(LocalDateTime.of(2026, 12, 2, 7, 0), true, 2.0),
            ),
            hours,
        )
    }

    @Test
    fun `3시간 간격인 날은 사이 시간을 채우고, 여러 쪽을 합침`() {
        fun page(total: Int, vararg rows: String) =
            """{"response":{"header":{"resultCode":"00"},"body":{"items":{"item":[${rows.joinToString(",")}]},"totalCount":$total}}}"""
        fun at(d: Int, h: Int) = LocalDateTime.of(2026, 12, d, h, 0)
        val one = page(1168, item("TMP", "20261205", "2300", "0"), item("TMP", "20261206", "0000", "3"), item("PTY", "20261206", "0000", "0"))
        val two = page(1168, item("TMP", "20261206", "0300", "6"), item("PTY", "20261206", "0300", "1"), item("TMP", "20261207", "0300", "9"))
        assertEquals(2, KmaForecast.pages(one))
        assertEquals(1, KmaForecast.pages(page(1000)))
        assertEquals(1, KmaForecast.pages(page(0)))
        assertEquals(
            listOf(
                WeatherHour(at(5, 23), false, 0.0), WeatherHour(at(6, 0), false, 3.0),
                WeatherHour(at(6, 1), true, 4.0), WeatherHour(at(6, 2), true, 5.0), WeatherHour(at(6, 3), true, 6.0),
                WeatherHour(at(7, 3), false, 9.0), // 하루가 통째로 비면 안 채움
            ),
            KmaForecast.parse(one, two),
        )
        // 마지막 3시간 칸은 끝까지
        val tail = KmaForecast.parse(page(2, item("TMP", "20261206", "1800", "3"), item("TMP", "20261206", "2100", "0")))
        assertEquals((18..23).map { at(6, it) }, tail.map { it.time })
        assertEquals(0.0, tail.last().tempC)
    }

    @Test
    fun `오류 코드나 XML 응답은 예외`() {
        assertFailsWith<WeatherApiException> {
            KmaForecast.parse("""{"response":{"header":{"resultCode":"03","resultMsg":"NO_DATA"}}}""")
        }
        assertFailsWith<WeatherApiException> {
            KmaForecast.parse("<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg></cmmMsgHeader></OpenAPI_ServiceResponse>")
        }
    }

    @Test
    fun `시도 이름을 예보 권역으로`() {
        assertEquals(listOf("광주"), AirKoreaForecast.regionsOf("광주광역시"))
        assertEquals(listOf("경기북부", "경기남부"), AirKoreaForecast.regionsOf("경기도"))
        assertEquals(listOf("전남"), AirKoreaForecast.regionsOf("전라남도"))
        assertEquals(emptyList(), AirKoreaForecast.regionsOf(null))
    }

    @Test
    fun `미세먼지 예보 최신 발표 기준, PM10·PM25 중 하나라도 나쁨이면 나쁨`() {
        fun row(code: String, date: String, time: String, grade: String) =
            """{"informCode":"$code","informData":"$date","dataTime":"$time","informGrade":"$grade"}"""
        val json = """{"response":{"body":{"totalCount":5,"items":[
            ${row("PM10", "2026-12-02", "2026-12-02 05시 발표", "서울 : 보통,광주 : 나쁨,제주 : 좋음")},
            ${row("PM10", "2026-12-02", "2026-12-02 11시 발표", "서울 : 보통,광주 : 보통,제주 : 좋음")},
            ${row("PM25", "2026-12-02", "2026-12-02 11시 발표", "서울 : 보통,광주 : 보통,제주 : 좋음")},
            ${row("PM25", "2026-12-03", "2026-12-02 11시 발표", "서울 : 좋음,광주 : 매우나쁨,제주 : 좋음")},
            ${row("O3", "2026-12-04", "2026-12-02 11시 발표", "서울 : 나쁨,광주 : 나쁨")}
            ],"pageNo":1,"numOfRows":100},"header":{"resultMsg":"NORMAL_CODE","resultCode":"00"}}}"""
        val dust = AirKoreaForecast.parse(json, listOf("광주"))
        assertEquals(mapOf(LocalDate.of(2026, 12, 2) to false, LocalDate.of(2026, 12, 3) to true), dust)

        val hours = listOf(WeatherHour(LocalDateTime.of(2026, 12, 3, 18, 0), false, 5.0))
        assertTrue(mergeDust(hours, dust).single().dustBad)
    }

    @Test
    fun `기준을 넘는 변화만 다시 짤 이유`() {
        val rules = WeatherRules(temp = TempRange(0, 28))
        val from = LocalDateTime.of(2026, 12, 2, 12, 0)
        val t = LocalDateTime.of(2026, 12, 2, 18, 0)
        val old = listOf(WeatherHour(t, false, 5.0))
        assertFalse(weatherChanged(old, listOf(WeatherHour(t, false, 3.0)), rules, from))
        assertTrue(weatherChanged(old, listOf(WeatherHour(t, true, 5.0)), rules, from))
        assertTrue(weatherChanged(old, listOf(WeatherHour(t, false, -1.0)), rules, from))
        // 안 고른 조건은 바뀌어도 다시 안 짬
        assertFalse(weatherChanged(old, listOf(WeatherHour(t, true, -9.0, dustBad = true)), WeatherRules.NONE, from))
        // 새로 생긴 시간: 문제없는 날씨면 안 바뀐 것, 비면 바뀐 것
        assertFalse(weatherChanged(old, old + WeatherHour(t.plusDays(1), false, 5.0), rules, from))
        assertTrue(weatherChanged(old, old + WeatherHour(t.plusDays(1), true, 5.0), rules, from))
        // 지난 시간은 안 봄
        assertFalse(weatherChanged(listOf(WeatherHour(t.minusDays(1), false, 5.0)), listOf(WeatherHour(t.minusDays(1), true, 5.0)), rules, from))
    }
}
