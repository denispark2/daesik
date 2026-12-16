package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** 주 횟수를 정한 운동은 우선순위에 없어도 그 횟수부터 채움 (12/16: 헬스 4·러닝 2·수영 2인데 수영이 1회만 들어감) */
class RequiredTest {
    private val week = LocalDate.of(2026, 12, 14)
    private val run = Target(activity = "RUN")
    private val gym = Target(activity = "GYM")
    private val swim = Target(activity = "FREE_SWIM")
    private val leg = Target(activity = "GYM", part = "하체")
    private val skip = setOf("SWIM_LESSON", "HIKE")
    private fun t(h: Int) = LocalTime.of(h, 0)

    private val rules = Rules(
        availability = listOf(
            DayWindows(DayOfWeek.entries.take(5), listOf(TimeWindow(t(19), t(21)))),
            DayWindows(DayOfWeek.entries.drop(5), listOf(TimeWindow(t(9), t(19)))),
        ),
        activities = listOf(
            ActivityDef("SWIM_LESSON", "수영 강습", group = "수영", minutes = 60),
            ActivityDef("GYM", "헬스", minutes = 60, parts = listOf("하체")),
            ActivityDef("RUN", "러닝", minutes = 60, outdoor = true),
            ActivityDef("FREE_SWIM", "자유수영", group = "수영", minutes = 60),
            ActivityDef("HIKE", "등산", minutes = 180, outdoor = true),
        ),
        constraints = listOf(
            CountRule(Target(group = "헬스"), 4), CountRule(Target(group = "러닝"), 2), CountRule(Target(group = "수영"), 2),
            CountRule(leg, 1, 1), ExcludeRule(leg, run, 1),
        ),
        priority = listOf(run, leg, gym),
        fill = FillRules(listOf("RUN", "GYM", "FREE_SWIM")),
    )
    private val dry = (0L until 9 * 24L).map { WeatherHour(week.atStartOfDay().plusHours(it), false, 10.0) }
    private fun counts(p: WeekPlan) = p.sessions.groupingBy { it.activity }.eachCount()

    @Test
    fun `헬스 4 러닝 2 수영 2를 모두 채움`() {
        assertTrue((counts(planWeek(PlanRequest(rules, week, dry)))["FREE_SWIM"] ?: 0) < 2) // 고치기 전 모습
        for (fill in listOf(rules.fill, FillRules.EXACT)) {
            val p = planWeek(PlanRequest(rules.copy(fill = fill).withRequired(skip), week, dry))
            assertEquals(mapOf("GYM" to 4, "RUN" to 2, "FREE_SWIM" to 2), counts(p), p.toMarkdown(rules))
        }
    }

    @Test
    fun `주 중간에 다시 짜도 이미 한 것까지 합쳐 채움`() {
        val done = listOf(DoneRecord("GYM", week.atTime(19, 0), 45), DoneRecord("RUN", week.plusDays(1).atTime(19, 0), 45))
        val p = planWeek(PlanRequest(rules.withRequired(skip), week, dry, done, week.plusDays(2).atTime(17, 0)))
        assertEquals(mapOf("GYM" to 4, "RUN" to 2, "FREE_SWIM" to 2), counts(p), p.toMarkdown(rules))
    }

    @Test
    fun `강습이 있으면 강습까지 합쳐 정한 횟수만`() {
        val lessons = listOf(DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY).map { FixedSession("SWIM_LESSON", it, t(19), 60, "강습") }
        val p = planWeek(PlanRequest(rules.copy(fixed = lessons, fill = FillRules.EXACT).withRequired(skip), week, dry))
        assertEquals(2, counts(p)["SWIM_LESSON"])
        assertEquals(null, counts(p)["FREE_SWIM"])
    }

    @Test
    fun `빠진 운동만 맨 뒤에 넣고 강습 등산은 안 넣음`() {
        val r = rules.copy(constraints = rules.constraints + CountRule(Target(group = "등산"), 1), fill = FillRules(listOf("RUN", "GYM")))
        assertEquals(listOf(run, leg, gym, swim), r.withRequired(skip).priority)
        val fixed = r.withRequired(skip)
        assertSame(fixed, fixed.withRequired(skip)) // 이미 다 있으면 그대로
        // 횟수를 0으로 돌리면 안 넣음
        assertEquals(listOf(run, leg, gym), rules.withMinimum(Target(group = "수영"), 0).withRequired(skip).priority)
    }
}
