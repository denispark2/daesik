package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 12/10 주 운동 설정: 헬스 가슴·팔 → 등 번갈아, 하체 주 1회, 기록 이름으로 부위, 수영 강습 시작일 */
class SplitGymTest {
    private val week = LocalDate.of(2027, 3, 1) // 월요일
    private val chest = "가슴·팔"
    private val back = "등"
    private val leg = "하체"
    private val legT = Target(activity = "GYM", part = leg)
    private val rules = Rules(
        availability = listOf(DayWindows(DayOfWeek.entries.toList(), listOf(TimeWindow(LocalTime.of(18, 0), LocalTime.of(21, 0))))),
        activities = listOf(
            ActivityDef(
                "GYM", "헬스", healthTypes = listOf("STRENGTH_TRAINING"), parts = listOf(chest, back, leg),
                partHints = mapOf(chest to listOf("벤치프레스", "BENCH_PRESS"), back to listOf("데드리프트", "DEADLIFT"), leg to listOf("레그프레스", "LEG_PRESS")),
            ),
            ActivityDef("RUN", "러닝", outdoor = true, healthTypes = listOf("RUNNING")),
            ActivityDef("FREE_SWIM", "자유수영", group = "수영", healthTypes = listOf("SWIMMING_POOL")),
            ActivityDef("SWIM_LESSON", "수영 강습", group = "수영"),
            ActivityDef("HIKE", "등산", minutes = 180, outdoor = true, healthTypes = listOf("HIKING")),
        ),
        constraints = listOf(
            CountRule(Target(group = "헬스"), 5),
            CountRule(Target(group = "러닝"), 1),
            CountRule(legT, 1, 1),
            ExcludeRule(legT, Target(activity = "RUN"), 1),
            AlternateRule("GYM", listOf(chest, back)),
        ),
        priority = listOf(Target(activity = "RUN"), legT, Target(activity = "GYM")),
        fixed = listOf(
            FixedSession("SWIM_LESSON", DayOfWeek.WEDNESDAY, LocalTime.of(19, 0), 60, "강습", from = week.plusDays(7)),
            FixedSession("SWIM_LESSON", DayOfWeek.FRIDAY, LocalTime.of(19, 0), 60, "강습", from = week.plusDays(7)),
        ),
        weather = WeatherRules.NONE,
    )

    private fun gymParts(p: WeekPlan) = p.sessions.filter { it.activity == "GYM" }.sortedBy { it.start }.map { it.part }

    @Test
    fun `헬스는 하체 1회, 나머지는 가슴·팔과 등을 번갈아`() {
        val p = planWeek(PlanRequest(rules, week))
        val parts = gymParts(p)
        assertTrue(parts.size >= 5, "$parts")
        assertEquals(1, parts.count { it == leg }, "$parts")
        val upper = parts.filter { it != leg }
        assertEquals(chest, upper.first(), "$upper")
        upper.zipWithNext().forEach { (a, b) -> assertTrue(a != b, "번갈아야 함: $upper") }
        assertTrue(p.checks.none { it.status == CheckStatus.VIOLATED }, p.checks.toString())
    }

    @Test
    fun `지난주 마지막이 가슴·팔이면 이번 주는 등부터`() {
        val last = rules.session("GYM", week.minusDays(1).atTime(18, 0), 60, part = chest, done = true)
        val upper = gymParts(planWeek(PlanRequest(rules, week, recent = listOf(last)))).filter { it != leg }
        assertEquals(back, upper.first(), "$upper")
    }

    @Test
    fun `기록 이름으로 부위 - 벤치프레스는 가슴·팔, 데드리프트는 등, 레그프레스는 하체`() {
        assertEquals(chest, rules.partForRecord("GYM", listOf("벤치 프레스")))
        assertEquals(back, rules.partForRecord("GYM", listOf("DEADLIFT")))
        assertEquals(leg, rules.partForRecord("GYM", listOf("Leg Press")))
        assertEquals(null, rules.partForRecord("GYM", listOf("기구 운동")))
        assertEquals(null, rules.partForRecord("RUN", listOf("벤치프레스")))
    }

    @Test
    fun `계획은 가슴·팔인데 데드리프트를 했으면 등으로 기록되고 다음 헬스는 가슴·팔`() {
        val plan = listOf(
            rules.session("GYM", week.atTime(18, 0), 60, part = chest),
            rules.session("GYM", week.plusDays(1).atTime(18, 0), 60, part = back),
            rules.session("GYM", week.plusDays(2).atTime(18, 0), 60, part = chest),
        )
        val rec = WorkoutRecord("d", "GYM", week.atTime(18, 10), week.atTime(19, 0), "STRENGTH_TRAINING", part = back)
        val out = rules.alternate(RecordMatcher.sync(plan, listOf(rec), week, rules))
        assertEquals(listOf(back, chest, back), out.sortedBy { it.start }.map { it.part })
        assertTrue(out.first { it.date == week }.done)
    }

    @Test
    fun `부위를 모르는 헬스 기록은 계획 칸 부위로`() {
        val plan = listOf(rules.session("GYM", week.atTime(18, 0), 60, part = back))
        val rec = WorkoutRecord("x", "GYM", week.atTime(18, 0), week.atTime(19, 0), "STRENGTH_TRAINING")
        assertEquals(back, RecordMatcher.sync(plan, listOf(rec), week, rules).single().part)
    }

    @Test
    fun `레그프레스 기록은 같은 날 하체 칸에 먼저 맞춤`() {
        val plan = listOf(
            rules.session("GYM", week.atTime(7, 0), 60, part = chest),
            rules.session("GYM", week.atTime(19, 0), 60, part = leg),
        )
        val rec = WorkoutRecord("l", "GYM", week.atTime(7, 10), week.atTime(8, 0), "STRENGTH_TRAINING", part = leg)
        val out = RecordMatcher.sync(plan, listOf(rec), week, rules)
        assertTrue(out.single { it.done }.part == leg)
        assertTrue(out.any { !it.done && it.part == chest })
    }

    @Test
    fun `수영 강습은 시작일 전에는 안 넣고, 그 뒤엔 수·금 19시`() {
        assertTrue(planWeek(PlanRequest(rules, week)).sessions.none { it.activity == "SWIM_LESSON" })
        val next = planWeek(PlanRequest(rules, week.plusDays(7))).sessions.filter { it.activity == "SWIM_LESSON" }
        assertEquals(listOf(DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY), next.map { it.start.dayOfWeek })
        assertTrue(next.all { it.start.toLocalTime() == LocalTime.of(19, 0) && it.fixed })
    }

    @Test
    fun `같은 날 아침 풀 수영은 저녁 강습이 아니라 자유수영`() {
        val w = week.plusDays(7)
        val lesson = rules.session("SWIM_LESSON", w.plusDays(2).atTime(19, 0), 60, fixed = true)
        val rec = WorkoutRecord("s", "FREE_SWIM", w.plusDays(2).atTime(7, 0), w.plusDays(2).atTime(7, 50), "SWIMMING_POOL")
        val out = RecordMatcher.sync(listOf(lesson), listOf(rec), w, rules)
        assertTrue(out.any { it.activity == "SWIM_LESSON" && !it.done })
        assertTrue(out.any { it.activity == "FREE_SWIM" && it.done })
        val atLesson = rec.copy(id = "t", start = w.plusDays(2).atTime(19, 5), end = w.plusDays(2).atTime(19, 55))
        assertTrue(RecordMatcher.sync(listOf(lesson), listOf(atLesson), w, rules).single().let { it.activity == "SWIM_LESSON" && it.done })
    }

    @Test
    fun `등산은 계획에 안 넣고 기록만`() {
        val p = planWeek(PlanRequest(rules, week))
        assertTrue(p.sessions.none { it.activity == "HIKE" })
        val hike = WorkoutRecord("h", "HIKE", week.plusDays(5).atTime(9, 0), week.plusDays(5).atTime(12, 0), "HIKING")
        assertTrue(RecordMatcher.sync(p.sessions, listOf(hike), week, rules).any { it.activity == "HIKE" && it.done })
    }

    @Test
    fun `규칙 설명`() {
        assertEquals("헬스 가슴·팔 → 등 번갈아", rules.describe(AlternateRule("GYM", listOf(chest, back))))
    }

    private fun LocalDateTime.d() = toLocalDate()

    // ---------- 12/11: 기록은 부위 구분 안 함 ----------

    private val noHints = rules.copy(activities = rules.activities.map { it.copy(partHints = emptyMap()) })

    @Test
    fun `부위를 구분 안 하면 계획이 가슴·팔, 등, 하체 어느 것이든 헬스 기록으로 한 것이 됨`() {
        val slots = listOf(chest, back, leg).mapIndexed { i, p -> noHints.session("GYM", week.plusDays(i.toLong()).atTime(18, 0), 60, part = p) }
        val records = slots.mapIndexed { i, s ->
            val names = listOf("기구 운동", "데드리프트")
            WorkoutRecord("r$i", noHints.activityForRecord("OTHER_WORKOUT", "기구 운동"), s.start.plusHours(1), s.start.plusHours(2), part = noHints.partForRecord("GYM", names))
        }
        val out = RecordMatcher.sync(slots, records, week, noHints)
        assertEquals(listOf(chest, back, leg), out.map { it.part })
        assertTrue(out.all { it.done }, out.toString())
    }

    @Test
    fun `하체 칸을 헬스 기록으로 채우면 하체 1회를 한 것이고 번갈아 순서는 그대로`() {
        val slots = listOf(chest, leg, back).mapIndexed { i, p -> noHints.session("GYM", week.plusDays(i.toLong()).atTime(18, 0), 60, part = p) }
        val records = slots.take(2).mapIndexed { i, s -> WorkoutRecord("r$i", "GYM", s.start, s.end) }
        val out = noHints.alternate(RecordMatcher.sync(slots, records, week, noHints))
        assertEquals(listOf(chest, leg, back), out.map { it.part })
        assertEquals(listOf(true, true, false), out.map { it.done })
    }

    @Test
    fun `지금 하는 중인 칸은 남기고 횟수·간격에 셈 - 바로 뒤에 헬스를 또 넣지 않음`() {
        val sun = week.plusDays(6)
        val done = (0L..3L).map { DoneRecord("GYM", week.plusDays(it).atTime(18, 0), 60, if (it == 0L) leg else null) } +
            DoneRecord("RUN", week.plusDays(4).atTime(18, 0), 60)
        val now = sun.atTime(18, 10)
        val ongoing = rules.session("GYM", sun.atTime(18, 0), 60, part = back)
        val old = planWeek(PlanRequest(rules, week, done = done, replanFrom = now))
        assertTrue(old.sessions.any { !it.done && it.activity == "GYM" && it.date == sun && it.start > ongoing.start }, "고치기 전처럼 18:30 헬스가 들어가는지: ${old.sessions}")
        val p = planWeek(PlanRequest(rules, week, done = done, replanFrom = now, keep = listOf(ongoing)))
        val todo = p.sessions.filter { !it.done }
        assertEquals(listOf(ongoing), todo, "헬스 5회 = 기록 4 + 하는 중 1 → 더 넣을 것 없음")
        assertTrue(p.checks.none { it.status == CheckStatus.VIOLATED }, p.checks.toString())
    }
}
