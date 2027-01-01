package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 12/08 화면 개편: 시간 변경, 바뀐 이유, 설정 요약 문장 */
class PlanEditTest {
    private val week = LocalDate.of(2026, 12, 7) // 월요일
    private val start = week.atStartOfDay()
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private val leg = Target(activity = "GYM", part = "하체")
    private val weekdays = DayOfWeek.entries - setOf(SATURDAY, SUNDAY)
    private val rules = Rules(
        availability = listOf(
            DayWindows(weekdays, listOf(TimeWindow(t(18), t(21)))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(19)))),
        ),
        activities = listOf(
            ActivityDef("GYM", "헬스", minutes = 60, parts = listOf("하체")),
            ActivityDef("RUN", "러닝", minutes = 60, outdoor = true),
            ActivityDef("FREE_SWIM", "자유수영", group = "수영", minutes = 60),
        ),
        constraints = listOf(
            CountRule(Target(group = "헬스"), 4), CountRule(Target(group = "러닝"), 2), CountRule(Target(group = "수영"), 2),
            CountRule(leg, 2, 2), GapRule(leg, 24), ExcludeRule(leg, Target(activity = "RUN"), 1),
        ),
        priority = listOf(Target(activity = "RUN"), leg, Target(activity = "GYM"), Target(activity = "FREE_SWIM")),
        fill = FillRules(extraOrder = listOf("RUN", "GYM", "FREE_SWIM")),
    )

    private fun weather(rain: LocalDate?) = (0L until 8 * 24L).map { start.plusHours(it) }
        .map { WeatherHour(it, it.toLocalDate() == rain, 10.0) }

    @Test
    fun `옮길 수 있는 시간은 모두 규칙을 지키고 옮긴 계획도 확인표를 통과`() {
        val w = weather(week.plusDays(2))
        val plan = planWeek(PlanRequest(rules, week, w))
        var moved = 0
        plan.sessions.forEach { s ->
            moveOptions(rules, plan, s, w, start).forEach { o ->
                moved++
                val p = moveSession(rules, plan, s, o.session)
                assertEquals(plan.sessions.size, p.sessions.size)
                val full = Checker(PlanRequest(rules, week, w), RuleLogic(rules, w), (0L..6L).map { week.plusDays(it) }, p.sessions, p.unmet, emptyList()).run()
                assertTrue(full.none { it.status == CheckStatus.VIOLATED }, "${Reasons.at(s)} → ${Reasons.at(o.session)}: ${full.filter { it.status == CheckStatus.VIOLATED }}")
                assertEquals(full.filter { "회" in it.rule && "주" in it.rule }.map { it.detail }.first(), p.checks.first().detail)
                if (s.activity == "RUN") assertTrue(o.session.date != week.plusDays(2), "비 오는 날로 옮김")
            }
        }
        assertTrue(moved > 0)
    }

    @Test
    fun `지난 시간·고정 일정·끝난 운동은 못 옮김`() {
        val plan = planWeek(PlanRequest(rules, week, weather(null)))
        val s = plan.sessions.last()
        val now = week.plusDays(3).atTime(19, 10)
        assertTrue(moveOptions(rules, plan, s, weather(null), now).all { it.session.start >= now })
        assertTrue(moveOptions(rules, plan, s.copy(done = true), weather(null), start).isEmpty())
        assertTrue(moveOptions(rules, plan, s.copy(fixed = true), weather(null), start).isEmpty())
    }

    @Test
    fun `비 예보로 옮긴 러닝은 이유가 그 칸에 붙음`() {
        val before = planWeek(PlanRequest(rules, week, weather(null)))
        val run = before.sessions.first { it.activity == "RUN" }
        val w = weather(run.date)
        val after = planWeek(PlanRequest(rules, week, w, previous = before.sessions))
        val ch = sessionChanges(before.sessions, after.sessions, rules, w, "날씨 예보 바뀜")
        val c = ch.first { it.from == run.start }
        assertEquals("월요일 비·눈 예보를 피해 옮겼어요.", c.why)
        assertEquals(1, after.sessions.count { c.isFor(it) })
        // 안 바뀐 칸에는 표시 없음
        val kept = after.sessions.filter { a -> before.sessions.any { it.activity == a.activity && it.part == a.part && it.start == a.start } }
        assertTrue(kept.none { s -> ch.any { it.isFor(s) } })
    }

    @Test
    fun `쉬어서 옮긴 것과 새로 넣은 것`() {
        val run = rules.session("RUN", week.atTime(18, 0), 60)
        val gym = rules.session("GYM", week.plusDays(3).atTime(18, 0), 60)
        val ch = sessionChanges(listOf(run), listOf(run.copy(start = run.start.plusDays(1)), gym), rules, emptyList(), "오늘 운동 못 함", week)
        assertEquals(listOf("월요일에 쉬어서 옮겼어요.", "새로 넣었어요 (오늘 운동 못 함)."), ch.map { it.why })
    }

    @Test
    fun `설정 요약 문장`() {
        assertEquals(listOf("평일" to "18:00 – 21:00", "주말·공휴일" to "09:00 – 19:00"), Summaries.times(rules))
        assertEquals("등록된 일정이 없어요", Summaries.fixed(rules))
        val lessons = listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY).map { FixedSession("FREE_SWIM", it, t(20), 60, "수영 강습") }
        assertEquals("화·목 20:00 수영 강습", Summaries.fixed(rules.copy(fixed = lessons)))
        assertEquals("헬스 중 하체", Summaries.partOf(rules, leg))
        assertEquals(listOf("하체 운동 당일과 다음 날은 러닝 쉬기"), Summaries.rests(rules))
        assertEquals(listOf("하체 간격 24시간 이상 · 하루 최대 2개", "운동 사이 2시간 · 평일은 되도록 하루 1개"), Summaries.limits(rules))
    }

    @Test
    fun `오늘 화면 큰 제목`() {
        val run = rules.session("RUN", week.atTime(18, 40), 60)
        assertEquals("저녁엔 가볍게\n러닝", Summaries.headline(run))
        assertEquals("오전엔\n러닝", Summaries.headline(run.copy(start = week.atTime(9, 0), minutes = 90)))
        assertEquals("저녁엔\n헬스 · 하체", Summaries.headline(rules.session("GYM", week.atTime(18, 10), 60, part = "하체")))
    }

    @Test
    fun `한 운동 모음은 같은 주를 다시 넣어도 한 번만 셈`() {
        val run = rules.session("RUN", week.atTime(18, 0), 60, done = true)
        val gym = rules.session("GYM", week.plusDays(1).atTime(18, 0), 60)
        val last = run.copy(start = run.start.minusDays(7))
        val plan = WeekPlan(week, listOf(run, gym), emptyList(), emptyList(), emptyList())
        val once = mergeHistory(listOf(last), plan)
        assertEquals(listOf(last, run), once)
        assertEquals(once, mergeHistory(once, plan))
        // 다음 주 계획을 넣어도 지난주 기록은 남음
        assertEquals(once, mergeHistory(once, plan.copy(weekStart = week.plusDays(7), sessions = listOf(gym.copy(start = gym.start.plusDays(7))))))
    }

    @Test
    fun `직접 넣는 시간도 운동 사이 간격 확인 - 앞 운동 끝나고 2시간`() {
        val r = Rules(availability = emptyList(), activities = listOf(ActivityDef("GYM", "헬스")))
        val d = java.time.LocalDate.of(2027, 3, 7)
        val gym = r.session("GYM", d.atTime(17, 0), 60, done = true)
        kotlin.test.assertEquals(gym, tooCloseTo(r, d.atTime(17, 30), 60, listOf(gym)))
        kotlin.test.assertEquals(gym, tooCloseTo(r, d.atTime(19, 59), 60, listOf(gym)))
        kotlin.test.assertEquals(null, tooCloseTo(r, d.atTime(20, 0), 60, listOf(gym)))
        kotlin.test.assertEquals(null, tooCloseTo(r, d.atTime(14, 0), 60, listOf(gym)))
        kotlin.test.assertEquals(gym, tooCloseTo(r, d.atTime(14, 1), 60, listOf(gym)))
        kotlin.test.assertEquals(null, tooCloseTo(r, d.plusDays(1).atTime(17, 30), 60, listOf(gym)))
        val wed = FixedSession("GYM", java.time.DayOfWeek.WEDNESDAY, java.time.LocalTime.of(19, 0), 60, "강습")
        val rr = r.copy(fixed = listOf(wed))
        kotlin.test.assertEquals(wed, fixedTooClose(rr, wed.copy(start = java.time.LocalTime.of(20, 30))))
        kotlin.test.assertEquals(null, fixedTooClose(rr, wed.copy(start = java.time.LocalTime.of(22, 0))))
        kotlin.test.assertEquals(null, fixedTooClose(rr, wed.copy(day = java.time.DayOfWeek.THURSDAY)))
    }
}
