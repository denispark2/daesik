package app.workoutplanner.planner

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OpenMeteoTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private fun at(h: Int) = LocalDateTime.of(2026, 12, 9, h, 0)
    private fun times(from: LocalDateTime, n: Int, zone: ZoneId) = (0 until n).joinToString(",") { "${from.atZone(zone).toEpochSecond() + it * 3600}" }

    @Test
    fun `주소에는 1km 정도로 줄인 위치와 시간대`() {
        val u = OpenMeteo.weatherUrl(37.56653, 126.97796, seoul)
        assertTrue("latitude=37.57&longitude=126.98&" in u, u)
        assertTrue("timezone=Asia%2FSeoul" in u, u)
        assertTrue("latitude=-33.87&longitude=151.21&" in OpenMeteo.airUrl(-33.8688, 151.2093, seoul))
    }

    @Test
    fun `강수량은 직전 1시간 합이라 한 칸 앞 시간의 비`() {
        val json = """{"hourly":{"time":[${times(at(17), 5, seoul)}],"temperature_2m":[5.0,4.0,null,2.0,1.0],"precipitation":[0.5,0.0,0.1,0.0,0.0]}}"""
        // 17시 값 0.5 = 16~17시 비 → 17시 칸은 비 아님. 19시 값 0.1 = 18~19시 비 → 18시 칸이 비
        assertEquals(
            listOf(WeatherHour(at(17), false, 5.0), WeatherHour(at(18), true, 4.0), WeatherHour(at(20), false, 2.0)),
            OpenMeteo.weather(json, seoul),
        )
    }

    @Test
    fun `비 올 확률 60% 이상이면 비, 확률이 없는 시간만 강수량으로`() {
        // 한 칸 당김: 17시 칸 = 18시 값 60% → 비. 18시 칸 = 59%, 강수량 0.3 있어도 비 아님. 19시 칸 = 확률 없음 + 강수량 0.1 → 비
        val json = """{"hourly":{"time":[${times(at(17), 5, seoul)}],"temperature_2m":[5.0,4.0,3.0,2.0,1.0],
            "precipitation":[0.0,0.0,0.3,0.1,0.0],"precipitation_probability":[100,60,59,null,0]}}"""
        assertEquals(listOf(true, false, true, false), OpenMeteo.weather(json, seoul).map { it.precipitation })
        assertTrue("precipitation_probability" in OpenMeteo.weatherUrl(37.5, 127.0, seoul))
    }

    @Test
    fun `미세먼지는 시간마다 PM10 81 이상이나 PM2_5 36 이상이면 나쁨`() {
        val json = """{"hourly":{"time":[${times(at(6), 4, seoul)}],"pm10":[80.9,81.0,10.0,null],"pm2_5":[35.9,10.0,36.0,null]}}"""
        val bad = OpenMeteo.dustBad(json, seoul)
        assertEquals(setOf(at(7), at(8)), bad)
        assertEquals(listOf(false, true), withDust(listOf(WeatherHour(at(6), false, 1.0), WeatherHour(at(7), false, 1.0)), bad).map { it.dustBad })
    }

    @Test
    fun `서머타임이 끝나는 날에도 현지 시각`() {
        val ny = ZoneId.of("America/New_York")
        val start = LocalDateTime.of(2026, 11, 1, 0, 0) // 02시에 01시로 돌아감 → 하루 25시간
        val n = 26
        val json = """{"hourly":{"time":[${times(start, n, ny)}],"temperature_2m":[${List(n) { "1.0" }.joinToString(",")}],"precipitation":[${List(n) { "0" }.joinToString(",")}]}}"""
        assertEquals(LocalDateTime.of(2026, 11, 1, 23, 0), OpenMeteo.weather(json, ny).last().time)
    }

    @Test
    fun `오류 응답은 예외`() {
        assertFailsWith<WeatherApiException> { OpenMeteo.weather("""{"reason":"Latitude must be in range","error":true}""", seoul) }
        assertFailsWith<WeatherApiException> { OpenMeteo.weather("<html>Bad Gateway</html>", seoul) }
        assertFailsWith<WeatherApiException> { OpenMeteo.dustBad("{}", seoul) }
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

    @Test
    fun `전날 예보로 짠 18시 러닝에 비가 오면 걸림, 실내 운동·한 운동·지난 칸은 안 걸림`() {
        val r = Rules(availability = emptyList(), activities = listOf(ActivityDef("RUN", "러닝", outdoor = true), ActivityDef("GYM", "헬스")), weather = WeatherRules())
        val day = LocalDateTime.of(2026, 12, 14, 0, 0)
        val rain = (17..19).map { WeatherHour(day.withHour(it), it == 18, 5.0) }
        val run = r.session("RUN", day.withHour(18), 60)
        val sessions = listOf(run, r.session("GYM", day.withHour(18), 60), r.session("RUN", day.withHour(18), 60, done = true))
        assertEquals(listOf(run), weatherBlocked(r, sessions, rain, day.withHour(15)))
        assertTrue(weatherBlocked(r, sessions, rain, day.withHour(18).plusMinutes(1)).isEmpty())
        assertTrue(weatherBlocked(r.copy(weather = WeatherRules.NONE), sessions, rain, day.withHour(15)).isEmpty())
    }
}
