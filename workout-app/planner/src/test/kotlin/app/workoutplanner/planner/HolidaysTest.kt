package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 공휴일 (27/01/01): 날짜는 우주항공청 2027년 월력요항, 천문연구원 2028년 자료와 맞춤 */
class HolidaysTest {
    private fun year(y: Int) = generateSequence(LocalDate.of(y, 1, 1)) { it.plusDays(1) }.takeWhile { it.year == y }
        .filter(Holidays::on).map { "${it.monthValue}/${it.dayOfMonth}" }.joinToString(" ")

    @Test
    fun `공식 발표와 같은 날짜`() {
        assertEquals("1/1 2/16 2/17 2/18 3/1 3/2 5/1 5/5 5/24 5/25 6/3 6/6 7/17 8/15 8/17 9/24 9/25 9/26 10/3 10/5 10/9 12/25", year(2026))
        assertEquals("1/1 2/6 2/7 2/8 2/9 3/1 5/1 5/3 5/5 5/13 6/6 7/17 7/19 8/15 8/16 9/14 9/15 9/16 10/3 10/4 10/9 10/11 12/25 12/27", year(2027))
        assertEquals("1/1 1/26 1/27 1/28 3/1 4/12 5/1 5/2 5/5 6/6 7/17 8/15 10/2 10/3 10/4 10/5 10/9 12/25", year(2028))
        assertEquals("추석·개천절", Holidays.name(LocalDate.of(2028, 10, 3)))
        assertEquals("대체공휴일", Holidays.name(LocalDate.of(2027, 2, 9)))
        assertNull(Holidays.name(LocalDate.of(2027, 6, 7))) // 현충일은 대체공휴일이 없음
    }

    private fun t(h: Int) = LocalTime.of(h, 0)
    private val week = LocalDate.of(2027, 2, 8) // 월·화 = 설 연휴, 대체공휴일
    private val rules = Rules(
        availability = listOf(
            DayWindows(DayOfWeek.entries.take(5), listOf(TimeWindow(t(18), t(20)))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(10), t(16)))),
        ),
        activities = listOf(ActivityDef("GYM", "헬스"), ActivityDef("RUN", "러닝"), ActivityDef("LESSON", "수영 강습", group = "수영")),
        constraints = listOf(CountRule(Target(group = "헬스"), 7), CountRule(Target(group = "러닝"), 1)),
        priority = listOf(Target(activity = "GYM"), Target(activity = "RUN")),
        fill = FillRules.EXACT,
    )
    private fun plan(r: Rules) = planWeek(PlanRequest(r, week)).also { p -> assertTrue(p.checks.none { it.status == CheckStatus.VIOLATED }, "${p.checks}") }
    private fun WeekPlan.hours(d: Int) = sessions.filter { it.date == week.plusDays(d.toLong()) }.map { it.start.hour }

    @Test
    fun `평일 공휴일은 주말 시간에`() {
        val on = plan(rules)
        for (d in 0..1) assertTrue(on.hours(d).isNotEmpty() && on.hours(d).all { it in 10..15 }, "$d ${on.hours(d)}")
        for (d in 2..4) assertTrue(on.hours(d).all { it >= 18 })
        val off = plan(rules.copy(holidayAsWeekend = false))
        for (d in 0..4) assertTrue(off.hours(d).all { it >= 18 })
    }

    @Test
    fun `주말에 시간이 없으면 평일 시간 그대로, 일요일이 없으면 토요일 시간`() {
        assertTrue(plan(rules.copy(availability = rules.availability.take(1))).hours(0).let { l -> l.isNotEmpty() && l.all { it >= 18 } })
        val sat = rules.copy(availability = rules.availability.take(1) + DayWindows(listOf(SATURDAY), listOf(TimeWindow(t(7), t(9)))))
        assertTrue(plan(sat).hours(0).let { l -> l.isNotEmpty() && l.all { it in 7..8 } })
    }

    @Test
    fun `공휴일에 못 하는 운동 - 고정 일정도 뺌`() {
        val r = rules.copy(
            offDays = listOf(OffDay(Target(group = "헬스"), holiday = true), OffDay(Target(group = "수영"), holiday = true)),
            fixed = listOf(FixedSession("LESSON", TUESDAY, t(19), 60, "수영 강습"), FixedSession("LESSON", THURSDAY, t(19), 60, "수영 강습")),
        )
        assertEquals("헬스 · 공휴일", Summaries.offDays(r).first())
        val p = planWeek(PlanRequest(r, week))
        assertTrue(p.sessions.none { Holidays.on(it.date) && it.activity != "RUN" })
        assertTrue(p.sessions.any { it.activity == "GYM" })
        assertEquals(listOf(THURSDAY), p.sessions.filter { it.activity == "LESSON" }.map { it.date.dayOfWeek })
        assertTrue(p.reasons.any { "공휴일" in it })
    }

    @Test
    fun `예전에 저장한 설정도 읽힘`() {
        val old = PlanJson.toJson(rules.copy(offDays = listOf(OffDay(day = SUNDAY)))).lines().filterNot { "holiday" in it }.joinToString("\n")
            .replace(Regex(",(\\s*[}\\]])"), "$1")
        val r = PlanJson.rules(old)
        assertTrue(r.holidayAsWeekend && !r.offDays.single().holiday)
        assertEquals(r.copy(holidayAsWeekend = false), PlanJson.rules(PlanJson.toJson(r.copy(holidayAsWeekend = false))))
    }

    /** 공휴일엔 넣을 수 있는 칸이 많아져도 조건을 다 지키고 오래 안 걸림: 하루(성탄절), 이틀(설), 사흘(추석) */
    @Test
    fun `공휴일이 여러 날이어도 조건을 지키고 빨리 끝남`() {
        val leg = Target(activity = "GYM", part = "하체")
        val run = Target(activity = "RUN")
        val gym = Target(activity = "GYM")
        val mine = Rules(
            availability = listOf(
                DayWindows(DayOfWeek.entries.take(5), listOf(TimeWindow(t(18), t(20)), TimeWindow(LocalTime.of(7, 30), LocalTime.of(8, 30)))),
                DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(10), t(20)))),
            ),
            day = DayLimits(minGapMinutes = 180),
            activities = listOf(ActivityDef("GYM", "헬스", parts = listOf("가슴·팔", "등", "하체")), ActivityDef("RUN", "러닝", outdoor = true), ActivityDef("FREE_SWIM", "자유수영", group = "수영")),
            constraints = listOf(
                CountRule(Target(group = "헬스"), 4), CountRule(Target(group = "러닝"), 2), CountRule(Target(group = "수영"), 2), CountRule(leg, 1, 1),
                OrderRule(listOf("가슴·팔", "등", "하체").map { Target(activity = "GYM", part = it) }), ExcludeRule(leg, run, 1),
            ),
            priority = listOf(run, leg, gym, Target(activity = "FREE_SWIM")),
            fill = FillRules(listOf("FREE_SWIM", "RUN", "GYM")),
        )
        var slowest = 0L
        for (w in listOf(LocalDate.of(2026, 12, 21), week, LocalDate.of(2027, 9, 13)))
            for (wet in listOf(emptyList<Int>()) + (0..6).map { listOf(it) } + listOf(listOf(0, 1), listOf(5, 6), listOf(2, 4))) {
                val rain = (0 until 168).map { h -> WeatherHour(w.atStartOfDay().plusHours(h.toLong()), h / 24 in wet, 5.0) }
                val t0 = System.nanoTime()
                val p = planWeek(PlanRequest(mine, w, rain))
                slowest = maxOf(slowest, (System.nanoTime() - t0) / 1_000_000)
                assertTrue(p.unmet.isEmpty() && p.checks.all { it.status == CheckStatus.OK }, "$w 비=$wet ${p.unmet} ${p.checks}\n${p.sessions}")
            }
        println("공휴일 주 33가지, 가장 오래 ${slowest}ms")
        assertTrue(slowest < 3_000, "${slowest}ms")
    }
}
