package app.workoutplanner.planner

import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertTrue

/** 12/03 집 확인에서 찾은 것: 주 중간(목 19:39)에 처음 짜면 느리고, 시작 시각이 19:39처럼 어긋남 */
class MidWeekTest {
    private val week = LocalDate.of(2027, 3, 1) // 월요일
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private val leg = Target(activity = "GYM", part = "하체")

    private val rules = Rules(
        availability = listOf(
            DayWindows(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), listOf(TimeWindow(t(6, 30), t(8)), TimeWindow(t(18), t(22), origin = Area.WORK))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(20), origin = Area.HOME))),
        ),
        activities = listOf(
            ActivityDef("RUN", "러닝", minutes = 60, outdoor = true, place = "park"),
            ActivityDef("GYM", "헬스", minutes = 60, place = "gym", parts = listOf("하체")),
            ActivityDef("FREE_SWIM", "자유수영", group = "수영", minutes = 60, place = "gym"),
            ActivityDef("custom_1", "Jumprope", minutes = 30),
        ),
        constraints = listOf(
            CountRule(Target(group = "헬스"), 4), CountRule(Target(group = "러닝"), 2), CountRule(Target(group = "수영"), 2),
            CountRule(Target(group = "Jumprope"), 1),
            CountRule(leg, 2, 2), GapRule(leg, 24), ExcludeRule(leg, Target(activity = "RUN"), 1),
        ),
        priority = listOf(Target(activity = "RUN"), leg, Target(activity = "GYM"), Target(activity = "FREE_SWIM"), Target(activity = "custom_1")),
        fill = FillRules(extraOrder = listOf("RUN", "GYM", "FREE_SWIM", "custom_1")),
        places = listOf(Place("gym", "회사 앞 헬스장", Area.WORK, travelMinutes = 10), Place("park", "집 앞 공원", Area.HOME, travelMinutes = 10)),
        commuteMinutes = 30,
    )

    private val weather = (0L until 9 * 24L).map { week.minusDays(1).atStartOfDay().plusHours(it) }.map { WeatherHour(it, false, 10.0) }

    @Test
    fun `목 19시39분에 처음 짜도 빨리 끝나고 시작은 30분 단위`() {
        val from = week.plusDays(3).atTime(19, 39)
        val t0 = System.nanoTime()
        val p = planWeek(PlanRequest(rules, week, weather, emptyList(), from, null))
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("걸린 시간 ${ms}ms\n${p.toMarkdown(rules)}")
        assertTrue(ms < 1500, "느림: ${ms}ms")
        assertTrue(p.sessions.all { !it.start.isBefore(from) })
        // 잘린 시각(지금)에서는 30분 단위로 맞춤. 이동 시간 도착 시각(예: 18:10)만 그대로
        p.sessions.forEach { assertTrue(it.start.minute % 10 == 0, "어긋난 시작: $it") }
        // 다 못 넣으면 순서 아래(실내)부터 뺌 → 맨 위 러닝은 들어감 (12/04 "실내부터 빼")
        assertTrue(p.sessions.any { it.activity == "RUN" }, "러닝이 빠짐")
    }
}
