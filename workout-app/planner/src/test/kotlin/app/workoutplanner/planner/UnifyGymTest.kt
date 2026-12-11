package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 12/11 헬스 통합: 부위로 안 나누고 근력 기록은 모두 헬스 하나 */
class UnifyGymTest {
    private val week = LocalDate.of(2027, 3, 1) // 월요일
    private val leg = Target(activity = "GYM", part = "하체")
    private val split = Rules(
        availability = listOf(DayWindows(DayOfWeek.entries.toList(), listOf(TimeWindow(LocalTime.of(18, 0), LocalTime.of(21, 0))))),
        activities = listOf(
            ActivityDef("GYM", "헬스", healthTypes = listOf("STRENGTH_TRAINING"), parts = listOf("가슴·팔", "등", "하체"), partHints = mapOf("등" to listOf("데드리프트"))),
            ActivityDef("RUN", "러닝", healthTypes = listOf("RUNNING")),
        ),
        constraints = listOf(
            CountRule(Target(group = "헬스"), 5), CountRule(Target(group = "러닝"), 1), CountRule(leg, 1, 1), GapRule(leg, 24),
            ExcludeRule(leg, Target(activity = "RUN"), 1), AlternateRule("GYM", listOf("가슴·팔", "등")),
        ),
        priority = listOf(Target(activity = "RUN"), leg, Target(activity = "GYM")),
        weather = WeatherRules.NONE,
    )
    private val rules = split.withoutParts("GYM")

    @Test
    fun `부위 규칙은 다 빠지고 주 횟수는 남음`() {
        assertEquals(listOf<Constraint>(CountRule(Target(group = "헬스"), 5), CountRule(Target(group = "러닝"), 1)), rules.constraints)
        assertEquals(listOf(Target(activity = "RUN"), Target(activity = "GYM")), rules.priority)
        assertTrue(rules.def("GYM").let { it.parts.isEmpty() && it.partHints.isEmpty() })
        assertEquals(rules, PlanJson.rules(PlanJson.toJson(rules)))
    }

    @Test
    fun `예전에 부위를 나눠 짠 주도 부위 없이 다시 짬`() {
        val old = split.session("GYM", week.atTime(18, 0), 60, part = "등", done = true).withoutPart("GYM")
        val p = planWeek(PlanRequest(rules, week, done = listOf(DoneRecord("GYM", old.start, 60, old.part)), recent = listOf(split.session("GYM", week.minusDays(1).atTime(18, 0), 60, part = "가슴·팔", done = true))))
        val gym = p.sessions.filter { it.activity == "GYM" }
        assertTrue(gym.size >= 5, "$gym")
        assertTrue(gym.all { it.part == null }, "$gym")
        assertTrue(p.sessions.any { it.activity == "RUN" })
        assertTrue(p.checks.none { it.status == CheckStatus.VIOLATED }, p.checks.toString())
    }

    @Test
    fun `취소하면 돌아갈 칸의 부위도 지움, 다른 운동은 그대로`() {
        val slot = split.session("GYM", week.atTime(18, 0), 60, part = "등")
        val done = RecordMatcher.done(slot, week.atTime(18, 10), 50, split).withoutPart("GYM")
        assertEquals(null, done.part)
        assertEquals(null, RecordMatcher.undone(done)!!.part)
        val run = split.session("RUN", week.atTime(18, 0), 60, part = "x")
        assertEquals(run, run.withoutPart("GYM"))
    }

    @Test
    fun `기구 운동 기록은 헬스, 부위 없음`() {
        for ((type, title) in listOf("STRENGTH_TRAINING" to null, "OTHER_WORKOUT" to "기구 운동", null to "기구운동")) {
            assertEquals("GYM", rules.activityForRecord(type, title))
        }
        assertEquals(null, rules.partForRecord("GYM", listOf("데드리프트")))
        val at: LocalDateTime = week.atTime(18, 5)
        val out = RecordMatcher.sync(listOf(rules.session("GYM", week.atTime(18, 0), 60)), listOf(WorkoutRecord("1", "GYM", at, at.plusMinutes(60))), week, rules)
        assertEquals(1, out.size)
        assertTrue(out.single().done && out.single().part == null)
    }
}
