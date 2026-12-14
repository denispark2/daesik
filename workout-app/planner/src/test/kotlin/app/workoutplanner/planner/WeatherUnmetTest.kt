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
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 러닝을 못 넣은 이유: 비 예보 + 맑은 날(수영 강습 날)은 다른 조건에 걸림 (12/14). 예시 값만 씀 */
class WeatherUnmetTest {
    private val week = LocalDate.of(2027, 3, 1) // 월요일
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    private fun rules(day: DayLimits) = Rules(
        availability = listOf(
            DayWindows(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), listOf(TimeWindow(t(19), t(21)), TimeWindow(t(6, 30), t(7, 30)))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(19)))),
        ),
        day = day,
        activities = listOf(
            ActivityDef("RUN", "러닝", minutes = 60, outdoor = true),
            ActivityDef("SWIM_LESSON", "수영 강습", group = "수영", minutes = 60),
        ),
        constraints = listOf(CountRule(Target(group = "러닝"), 1)),
        priority = listOf(Target(activity = "RUN")),
        fixed = listOf(FixedSession("SWIM_LESSON", WEDNESDAY, t(19), 60, "강습"), FixedSession("SWIM_LESSON", FRIDAY, t(19), 60, "강습")),
    )

    /** 수·금(강습 날)만 맑고 나머지는 하루 종일 비 */
    private val weather = (0L..6L).flatMap { d ->
        (0..23).map { h -> week.plusDays(d).atTime(h, 0).let { WeatherHour(it, it.dayOfWeek !in setOf(WEDNESDAY, FRIDAY), 10.0) } }
    }

    private fun reason(p: WeekPlan) = assertNotNull(p.checks.firstOrNull { it.rule.startsWith("러닝") }).also { assertEquals(CheckStatus.NOT_POSSIBLE, it.status) }.detail

    @Test
    fun `강습 날만 맑으면 강습 날 아침에 러닝`() {
        val p = planWeek(PlanRequest(rules(DayLimits()), week, weather = weather))
        val run = p.sessions.single { it.activity == "RUN" }
        assertEquals(WEDNESDAY, run.start.dayOfWeek)
        assertEquals(t(6, 30), run.start.toLocalTime())
    }

    @Test
    fun `강습 날도 하루 1개 제한에 걸리면 비 예보와 그 조건을 같이 알려 줌`() {
        val p = planWeek(PlanRequest(rules(DayLimits(maxSessions = 1)), week, weather = weather))
        assertTrue(p.sessions.none { it.activity == "RUN" })
        val why = reason(p)
        assertTrue("예보를 피한 날" in why, why)
        assertTrue("하루 최대 1개" in why, why)
        assertTrue("(수)" in why && "(금)" in why, why)
    }

    @Test
    fun `평일 2개 제한에 걸려도 같이 알려 줌`() {
        val p = planWeek(PlanRequest(rules(DayLimits(weekdayDoubleMaxPerWeek = 0)), week, weather = weather))
        val why = reason(p)
        assertTrue("평일 하루 2개는 주 0번까지" in why, why)
    }

    @Test
    fun `매일 비면 예전처럼 모두 비 예보`() {
        val rain = weather.map { it.copy(precipitation = true) }
        val why = reason(planWeek(PlanRequest(rules(DayLimits()), week, weather = rain)))
        assertTrue("운동 가능한 시간이 모두" in why, why)
    }
}
