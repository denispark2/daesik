package app.workoutplanner.planner

import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 12/21 사용자 결정: 헬스를 다른 운동으로 대신해도 못 한 부위를 건너뛰지 않고 그 부위부터 순서대로 */
class SubOrderTest {
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private val parts = listOf("가슴·팔", "등", "하체")
    private val leg = Target(activity = "GYM", part = "하체")
    private val gym = Target(activity = "GYM")
    private val run = Target(activity = "RUN")
    private val rules = Rules(
        availability = listOf(
            DayWindows(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), listOf(TimeWindow(t(18), t(20)), TimeWindow(t(7, 30), t(8, 30)))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(10), t(20)))),
        ),
        day = DayLimits(minGapMinutes = 180),
        activities = listOf(
            ActivityDef("GYM", "헬스", parts = parts),
            ActivityDef("RUN", "러닝", outdoor = true),
            ActivityDef("FREE_SWIM", "자유수영", group = "수영"),
            ActivityDef("BADMINTON", "배드민턴"),
        ),
        constraints = listOf(
            CountRule(Target(group = "헬스"), 4), CountRule(Target(group = "러닝"), 2), CountRule(Target(group = "수영"), 2), CountRule(leg, 1, 1),
            OrderRule(parts.map { Target(activity = "GYM", part = it) }), ExcludeRule(leg, run, 1),
        ),
        priority = listOf(run, leg, gym),
        offDays = listOf(OffDay(gym, SUNDAY, listOf(2, 4))),
    ).withRequired(setOf("BADMINTON"))

    /** 하체를 뺀 가슴·팔 ↔ 등은 지난 기록에 이어서 하나도 안 건너뜀 (하체는 주 1회가 먼저라 앞당겨질 수 있음) */
    private fun upperKept(before: List<PlannedSession>, todo: List<String>): Boolean {
        val last = before.filter { it.done && it.activity == "GYM" && it.part != "하체" && it.part != null }.maxByOrNull { it.start }?.part ?: "등"
        val upper = todo.filter { it != "하체" }
        return (listOf(last) + upper).zipWithNext().all { (x, y) -> x != y }
    }

    @Test
    fun `헬스를 어느 날 어떤 운동으로 대신해도 못 한 부위부터 순서대로`() {
        val bad = mutableListOf<String>()
        var n = 0
        val first = LocalDate.of(2026, 12, 21)
        for (fill in listOf(FillRules(listOf("RUN", "GYM", "FREE_SWIM")), FillRules.EXACT.copy(extraOrder = listOf("RUN", "GYM", "FREE_SWIM"))))
            for (w in listOf(first, first.plusWeeks(1))) for (last in parts) for (wet in listOf(-1, 1, 3, 5)) {
                val r = rules.copy(fill = fill)
                val weather = (0 until 168).map { h -> WeatherHour(w.atStartOfDay().plusHours(h.toLong()), h / 24 == wet, 5.0) }
                val recent = listOf(r.session("GYM", w.minusDays(1).atTime(10, 0), 60, part = last, done = true))
                val plan = planWeek(PlanRequest(r, w, weather, recent = recent)).sessions
                for (sub in plan.filter { it.activity == "GYM" }) for (other in listOf("BADMINTON", "RUN", "FREE_SWIM")) {
                    if (plan.any { it.date == sub.date && it.activity == other }) continue
                    n++
                    val now = sub.end.plusMinutes(30)
                    val before = plan.filter { it.end <= now }.map { if (it == sub) it else RecordMatcher.done(it, it.start, 50, r) }
                    val synced = RecordMatcher.sync(before + plan.filter { it.end > now }, listOf(WorkoutRecord("x", other, sub.start, sub.start.plusMinutes(50))), w, r, now)
                    assertEquals(sub, synced.single { it.record?.healthIds == listOf("x") }.insteadOf)
                    val done = synced.filter { it.done }.map { DoneRecord(it.activity, it.start, 50, it.part, it.record, it.name) }
                    val p = planWeek(PlanRequest(r, w, weather, done, now, recent = recent))
                    val gyms = p.sessions.filter { it.activity == "GYM" }
                    val todo = gyms.filter { !it.done }.sortedBy { it.start }.map { it.part!! }
                    if (!upperKept(recent + gyms, todo)) bad += "$w 채움=${fill.used} 지난주=$last 비=$wet ${sub.date.dayOfWeek} ${sub.part}→$other: $todo"
                    if (p.checks.any { it.status == CheckStatus.VIOLATED }) bad += "어긴 규칙 ${p.checks.filter { it.status == CheckStatus.VIOLATED }}"
                }
            }
        println("대체 $n 가지 중 순서 어긋남 ${bad.size}")
        bad.take(25).forEach(::println)
        assertTrue(bad.isEmpty(), bad.take(10).joinToString("\n"))
    }

    /** 한 주를 앱과 같은 차례로 흘려 봄: 칸마다 함 / 다른 운동으로 대신(바로 다시 짜기) / 못 함(다시 짜기). 다시 짤 때마다 순서를 봄 */
    @Test
    fun `한 주에 여러 번 대신하거나 못 해도 순서대로`() {
        val bad = mutableListOf<String>()
        var n = 0
        var noLeg = 0
        val rnd = kotlin.random.Random(7)
        val first = LocalDate.of(2026, 12, 21)
        repeat(160) { k ->
            val w = first.plusWeeks((k % 4).toLong())
            val r = rules.copy(fill = if (k % 2 == 0) FillRules(listOf("RUN", "GYM", "FREE_SWIM")) else FillRules.EXACT.copy(extraOrder = listOf("RUN", "GYM", "FREE_SWIM")))
            val wetDay = rnd.nextInt(-3, 7)
            val weather = (0 until 168).map { h -> WeatherHour(w.atStartOfDay().plusHours(h.toLong()), h / 24 == wetDay, 5.0) }
            val last = parts[rnd.nextInt(3)]
            val recent = listOf(r.session("GYM", w.minusDays(1).atTime(10, 0), 60, part = last, done = true))
            var list = planWeek(PlanRequest(r, w, weather, recent = recent)).sessions
            val log = mutableListOf<String>()
            val records = mutableListOf<WorkoutRecord>()
            var at = w.atStartOfDay()
            while (true) {
                val s = list.filter { !it.done && it.start >= at }.minByOrNull { it.start } ?: break
                at = s.end.plusMinutes(30)
                val dice = rnd.nextInt(100)
                val gymSlot = s.activity == "GYM"
                val free = listOf("BADMINTON", "RUN", "FREE_SWIM").filter { a -> list.none { it.date == s.date && r.groupOf(it.activity) == r.groupOf(a) } }
                val act = if (dice < 55) s.activity else if (dice < 90 && gymSlot) free.random(rnd) else null
                log += "${s.date.dayOfWeek.name.take(3)} ${s.part ?: s.name}" + if (act == s.activity) "" else "→${act ?: "못 함"}"
                if (act != null) records += WorkoutRecord("r${records.size}", act, s.start, s.start.plusMinutes(50))
                list = RecordMatcher.sync(list, records, w, r, at)
                if (act == s.activity) continue
                val done = list.filter { it.done }.map { DoneRecord(it.activity, it.start, 50, it.part, it.record, it.name) }
                val p = planWeek(PlanRequest(r, w, weather, done, at, recent = recent))
                list = (list.filter { !it.done && it.start < at } + p.sessions).sortedBy { it.start }
                n++
                val gyms = p.sessions.filter { it.activity == "GYM" }
                val todo = gyms.filter { !it.done }.sortedBy { it.start }.map { it.part!! }
                if (!upperKept(recent + gyms, todo)) bad += "$w 비=$wetDay 지난주=$last $log: $todo"
                if (gyms.none { it.part == "하체" }) noLeg++
                if (p.checks.any { it.status == CheckStatus.VIOLATED }) bad += "어긴 규칙 ${p.checks.filter { it.status == CheckStatus.VIOLATED }}"
            }
            // 다음 주도 못 한 부위부터
            val past = recent + list.filter { it.done }
            val next = planWeek(PlanRequest(r, w.plusWeeks(1), recent = past)).sessions.filter { it.activity == "GYM" }.sortedBy { it.start }.map { it.part!! }
            if (!upperKept(past, next)) bad += "다음 주 $w 비=$wetDay 지난주=$last $log: $next"
            if (next.count { it == "하체" } != 1) bad += "다음 주 하체 1회 아님 $next"
        }
        println("다시 짜기 ${n}번 중 순서 어긋남 ${bad.size}, 하체 없는 주 $noLeg")
        bad.take(25).forEach(::println)
        assertTrue(bad.isEmpty(), bad.take(10).joinToString("\n"))
    }

    @Test
    fun `등을 대신하고 하체를 먼저 했어도 다음은 등`() {
        val w = LocalDate.of(2026, 12, 21)
        fun g(day: Long, part: String) = rules.session("GYM", w.plusDays(day).atTime(18, 0), 60, part = part, done = true)
        fun next(vararg past: PlannedSession) = planWeek(PlanRequest(rules, w.plusWeeks(1), recent = past.toList())).sessions.filter { it.activity == "GYM" }.sortedBy { it.start }.map { it.part }
        assertEquals("등", next(g(0, "가슴·팔"), g(5, "하체")).first())
        assertEquals("가슴·팔", next(g(0, "가슴·팔"), g(2, "등"), g(5, "하체")).first())
        assertEquals("하체", next(g(0, "가슴·팔"), g(2, "하체"), g(5, "등")).first())
    }
}
