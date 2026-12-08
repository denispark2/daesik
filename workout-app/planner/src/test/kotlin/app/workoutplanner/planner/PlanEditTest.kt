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
        assertEquals("월요일 18:00 비·눈 예보라 옮겼어요", c.why)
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
        assertEquals(listOf("월요일에 쉬어서 옮겼어요 (원래 월요일 18:00)", "새로 넣었어요 (오늘 운동 못 함)"), ch.map { it.why })
    }

    @Test
    fun `설정 요약 문장`() {
        assertEquals("헬스 주 4회 · 러닝 주 2회 · 수영 주 2회", Summaries.goals(rules))
        assertEquals("평일 18:00~21:00 · 주말 09:00~19:00", Summaries.times(rules))
        assertEquals("없음", Summaries.fixed(rules))
        val lessons = listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY).map { FixedSession("FREE_SWIM", it, t(20), 60, "수영 강습") }
        assertEquals("화·목 20:00 수영 강습", Summaries.fixed(rules.copy(fixed = lessons)))
        assertEquals("헬스 하체 한 날·다음 날 러닝 안 함 외 2개 · 하루 최대 2개", Summaries.conditions(rules))
    }
}
