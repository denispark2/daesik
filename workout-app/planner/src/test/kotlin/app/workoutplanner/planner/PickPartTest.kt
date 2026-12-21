package app.workoutplanner.planner

import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 12/21 사용자 결정: 계획과 다른 부위를 했으면 기록의 부위를 고치고, 못 한 부위부터 다시 짬 */
class PickPartTest {
    private fun t(h: Int) = LocalTime.of(h, 0)
    private val parts = listOf("가슴·팔", "등", "하체")
    private val leg = Target(activity = "GYM", part = "하체")
    private val gym = Target(activity = "GYM")
    private val run = Target(activity = "RUN")
    private val w = LocalDate.of(2026, 12, 21)
    private val rules = Rules(
        availability = listOf(
            DayWindows(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), listOf(TimeWindow(t(18), t(20)))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(10), t(20)))),
        ),
        day = DayLimits(minGapMinutes = 180),
        activities = listOf(ActivityDef("GYM", "헬스", parts = parts), ActivityDef("RUN", "러닝", outdoor = true)),
        constraints = listOf(
            CountRule(Target(group = "헬스"), 4), CountRule(Target(group = "러닝"), 1), CountRule(leg, 1, 1),
            OrderRule(parts.map { Target(activity = "GYM", part = it) }), ExcludeRule(leg, run, 1),
        ),
        priority = listOf(run, leg, gym),
        fill = FillRules.EXACT,
    )
    private fun g(day: Long, part: String) = rules.session("GYM", w.plusDays(day).atTime(18, 0), 60, part = part, done = true)
    private fun swapped(day: Long, slot: String, real: String): PlannedSession {
        val s = g(day, slot).copy(done = false)
        return RecordMatcher.pickPart(RecordMatcher.done(s, s.start, 50, rules, listOf("h$day")), real)
    }
    private fun next(vararg past: PlannedSession) =
        planWeek(PlanRequest(rules, w.plusWeeks(1), recent = past.toList())).sessions.filter { it.activity == "GYM" }.sortedBy { it.start }.map { it.part!! }

    @Test
    fun `가슴·팔 날에 등을 했으면 다음은 가슴·팔, 먼저 한 등은 한 번 건너뜀`() {
        assertEquals(listOf("가슴·팔", "하체"), next(g(0, "가슴·팔"), g(1, "등"), g(3, "하체"), swapped(5, "가슴·팔", "등")).take(2))
        // 앞 기록이 없어도 원래 칸을 보고 앎
        assertEquals("가슴·팔", next(swapped(5, "가슴·팔", "등")).first())
    }

    @Test
    fun `앱이 잘못 건너뛴 등을 했으면 그 다음 차례로`() {
        // 가슴·팔 다음 차례는 등인데 계획에는 가슴·팔이 또 나온 경우 → 등을 한 것이 맞으니 다음은 하체
        assertEquals("하체", next(g(0, "가슴·팔"), swapped(5, "가슴·팔", "등")).first())
    }

    @Test
    fun `삼성헬스와 다시 맞춰도 고친 부위가 남고, 기록을 지우면 원래 칸으로`() {
        val slot = g(0, "가슴·팔").copy(done = false)
        val rec = WorkoutRecord("a", "GYM", slot.start.plusMinutes(5), slot.start.plusMinutes(55))
        val now = slot.end.plusHours(1)
        var list = RecordMatcher.sync(listOf(slot), listOf(rec), w, rules, now)
        assertEquals("가슴·팔", list.single().part)
        list = listOf(RecordMatcher.pickPart(list.single(), "등"))
        repeat(3) {
            // 저장했다 읽고, 시간이 고쳐지고, 이어서 한 기록이 더 와도
            list = PlanJson.plan(PlanJson.toJson(planWeek(PlanRequest(rules, w)).copy(sessions = list))).sessions
            val more = listOf(rec.copy(end = rec.end.plusMinutes(it.toLong())), WorkoutRecord("b$it", "GYM", rec.end.plusMinutes(5), rec.end.plusMinutes(9)))
            list = RecordMatcher.sync(list, more, w, rules, now)
            assertEquals("등", list.single().part)
            assertEquals("가슴·팔", list.single().record!!.slot!!.part)
        }
        assertEquals(slot, RecordMatcher.sync(list, emptyList(), w, rules, now).single())
        // 직접 입력한 기록을 고친 뒤 삼성헬스 기록이 와도
        val manual = RecordMatcher.pickPart(RecordMatcher.done(slot, slot.start, 50, rules), "등")
        val linked = RecordMatcher.sync(RecordMatcher.sync(listOf(manual), listOf(rec), w, rules, now), listOf(rec), w, rules, now)
        assertEquals("등", linked.single().part)
        assertTrue(linked.single().fromHealth)
    }

    /** 어느 칸을 어느 부위로 바꿔도: 같은 부위가 연달아 안 나오고, 하체는 주 1회, 어긴 규칙 없음 */
    @Test
    fun `어느 날 어느 부위로 바꿔도 순서가 이상해지지 않음`() {
        val bad = mutableListOf<String>()
        var n = 0
        for (last in parts) {
            val recent = listOf(g(-1, last))
            val plan = planWeek(PlanRequest(rules, w, recent = recent)).sessions
            for (s in plan.filter { it.activity == "GYM" }) for (real in parts - s.part!!) {
                n++
                val now = s.end.plusMinutes(10)
                val done = plan.filter { it.end <= now }.map { RecordMatcher.done(it, it.start, 50, rules, listOf("${it.start}")) }
                    .map { if (it.start == s.start) RecordMatcher.pickPart(it, real) else it }
                    .map { DoneRecord(it.activity, it.start, 50, it.part, it.record, it.name) }
                val p = planWeek(PlanRequest(rules, w, done = done, replanFrom = now, recent = recent))
                val all = p.sessions.filter { it.activity == "GYM" }.sortedBy { it.start }
                val names = all.map { it.part!! }
                val from = all.indexOfFirst { it.start == s.start }
                val tag = "지난=$last ${s.date.dayOfWeek} ${s.part}→$real: $names"
                if (names[from] != real) bad += "고친 부위가 사라짐 $tag"
                if (names.drop(from).zipWithNext().any { (a, b) -> a == b }) bad += "연달아 $tag"
                if (p.checks.any { it.status == CheckStatus.VIOLATED }) {
                    // 하체를 두 번 한 것은 실제로 한 것이라 어쩔 수 없음
                    if (done.count { it.part == "하체" } < 2) bad += "어김 $tag ${p.checks.filter { it.status == CheckStatus.VIOLATED }}"
                }
            }
        }
        println("부위 바꾸기 $n 가지 중 이상 ${bad.size}")
        assertTrue(bad.isEmpty(), bad.joinToString("\n"))
    }

    @Test
    fun `부위를 안 나누면 고를 부위가 없음`() {
        assertEquals(parts, rules.plannedParts("GYM"))
        assertEquals(emptyList(), rules.plannedParts("RUN"))
        assertEquals(emptyList(), rules.copy(constraints = listOf(CountRule(Target(group = "헬스"), 2))).plannedParts("GYM"))
    }
}
