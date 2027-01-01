package app.workoutplanner.planner

import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 12/15 사용자 결정: 주중 하루 2번은 최대한 피하고, 주 횟수를 못 채울 때만 */
class WeekdayDoubleTest {
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private val week = LocalDate.of(2026, 12, 21) // 월요일. 27일 = 넷째 일요일
    private val leg = Target(activity = "GYM", part = "하체")
    private val run = Target(activity = "RUN")
    private val gym = Target(activity = "GYM")
    private val rules = Rules(
        holidayAsWeekend = false, // 기준 주에 공휴일이 있어서 끔 (공휴일은 HolidaysTest)
        availability = listOf(
            DayWindows(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), listOf(TimeWindow(t(18), t(20)), TimeWindow(t(7, 30), t(8, 30)))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(10), t(20)))),
        ),
        day = DayLimits(minGapMinutes = 180),
        activities = listOf(
            ActivityDef("GYM", "헬스", parts = listOf("가슴·팔", "등", "하체")),
            ActivityDef("RUN", "러닝", outdoor = true),
            ActivityDef("FREE_SWIM", "자유수영", group = "수영"),
            ActivityDef("SWIM_LESSON", "수영 강습", group = "수영"),
        ),
        constraints = listOf(
            CountRule(Target(group = "헬스"), 5), CountRule(Target(group = "러닝"), 1), CountRule(Target(group = "수영"), 2), CountRule(leg, 1, 1),
            AlternateRule("GYM", listOf("가슴·팔", "등")), GapRule(leg, 24), ExcludeRule(leg, run, 1),
        ),
        priority = listOf(run, leg, gym),
        fill = FillRules(listOf("FREE_SWIM", "RUN", "GYM")),
        fixed = listOf(WEDNESDAY, FRIDAY).map { FixedSession("SWIM_LESSON", it, t(19), 60, "강습") },
        offDays = listOf(OffDay(gym, SUNDAY, listOf(2, 4))),
    )

    private val open = rules.copy(offDays = emptyList()) // 같은 운동은 하루 한 번이라 헬스 5회면 일요일에도 헬스장이 열어야 주중 2번이 없음

    private fun wet(vararg days: Int) = (0 until 168).map { h -> WeatherHour(week.atStartOfDay().plusHours(h.toLong()), h / 24 in days, 5.0) }
    private fun doubles(p: WeekPlan) = p.sessions.groupBy { it.date }.count { (d, l) -> RuleLogic.isWeekday(d) && l.size > 1 }
    private fun assertGood(p: WeekPlan) {
        assertTrue(p.unmet.isEmpty(), "${p.unmet}")
        assertTrue(p.checks.none { it.status == CheckStatus.VIOLATED }, "${p.checks}")
        assertEquals(2, p.sessions.count { it.activity == "SWIM_LESSON" })
    }

    @Test
    fun `러닝을 주말로 옮기면 되는 주는 주중 2번이 없음`() {
        val p = planWeek(PlanRequest(open, week, wet(5)))
        assertGood(p)
        assertEquals(0, doubles(p), "${p.sessions}")
        assertEquals(SUNDAY, p.sessions.single { it.activity == "RUN" }.date.dayOfWeek)
    }

    @Test
    fun `일요일 헬스장 휴무라 어쩔 수 없으면 횟수를 지키고 주중 2번은 하루만`() {
        val p = planWeek(PlanRequest(rules, week, wet()))
        assertGood(p)
        assertEquals(1, doubles(p), "${p.sessions}")
    }

    @Test
    fun `평일 2번을 0번으로 막아도 되는 계획을 찾음`() {
        val p = planWeek(PlanRequest(open.copy(day = rules.day.copy(weekdayDoubleMaxPerWeek = 0)), week, wet()))
        assertGood(p)
        assertEquals(0, doubles(p))
    }

    @Test
    fun `빈 시간 채우기로 주중 2번을 만들지 않음`() {
        val p = planWeek(PlanRequest(open.copy(fill = rules.fill.copy(extraUpToPerDay = 2)), week, wet()))
        assertGood(p)
        assertEquals(0, doubles(p), "${p.sessions}")
    }

    @Test
    fun `비 오는 날을 어떻게 바꿔도 횟수와 강습은 그대로, 시간도 오래 안 걸림`() {
        val cases = listOf(intArrayOf()) + (0..6).map { intArrayOf(it) } + (0..6).flatMap { a -> (a + 1..6).map { intArrayOf(a, it) } }
        val count = IntArray(3)
        var slowest = 0L
        for (off in listOf(rules, open)) for (c in cases) {
            val t0 = System.nanoTime()
            val p = planWeek(PlanRequest(off, week, wet(*c)))
            slowest = maxOf(slowest, (System.nanoTime() - t0) / 1_000_000)
            assertGood(p)
            assertEquals((if (off === rules) 1 else 0) + (if (5 in c && 6 in c) 1 else 0), doubles(p), "${c.toList()} ${p.sessions}")
            count[doubles(p)]++
        }
        println("주중 2번 0/1/2일: ${count.toList()}, 가장 오래 ${slowest}ms")
        assertTrue(slowest < 3_000, "${slowest}ms")
    }
}
