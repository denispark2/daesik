package app.workoutplanner.planner

import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 12/15 사용자 결정: 조건은 「순서」와 「쉬기」 두 가지. 쉬기에 모든 운동(격일)도 */
class OrderTest {
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private val week = LocalDate.of(2026, 12, 21) // 월요일
    private val chest = Target(activity = "GYM", part = "가슴·팔")
    private val back = Target(activity = "GYM", part = "등")
    private val leg = Target(activity = "GYM", part = "하체")
    private val gym = Target(activity = "GYM")
    private val run = Target(activity = "RUN")
    private val swim = Target(group = "수영")
    private val base = Rules(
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
        fill = FillRules(listOf("FREE_SWIM", "RUN", "GYM")),
    )
    private val mine = base.copy(
        constraints = listOf(
            CountRule(Target(group = "헬스"), 5), CountRule(Target(group = "러닝"), 1), CountRule(swim, 2), CountRule(leg, 1, 1),
            OrderRule(listOf(chest, back, leg)), ExcludeRule(leg, run, 1),
        ),
        priority = listOf(run, leg, gym),
        fixed = listOf(WEDNESDAY, FRIDAY).map { FixedSession("SWIM_LESSON", it, t(19), 60, "강습") },
        offDays = listOf(OffDay(gym, SUNDAY, listOf(2, 4))),
    )

    private fun wet(w: LocalDate, vararg days: Int) = (0 until 168).map { h -> WeatherHour(w.atStartOfDay().plusHours(h.toLong()), h / 24 in days, 5.0) }
    private fun doubles(p: WeekPlan) = p.sessions.groupBy { it.date }.count { (d, l) -> RuleLogic.isWeekday(d) && l.size > 1 }
    private fun line(p: WeekPlan) = p.sessions.sortedBy { it.start }
    private fun assertClean(p: WeekPlan) = assertTrue(p.checks.none { it.status == CheckStatus.VIOLATED }, "${p.checks}\n${line(p)}")

    @Test
    fun `내 조건 - 비 오는 날과 지난주 마지막 부위를 바꿔도 순서·횟수·강습·쉬기를 다 지킴`() {
        val parts = listOf("가슴·팔", "등", "하체")
        val cases = listOf(intArrayOf()) + (0..6).map { intArrayOf(it) } + (0..6).flatMap { a -> (a + 1..6).map { intArrayOf(a, it) } }
        val count = IntArray(3)
        var slowest = 0L
        for (w in listOf(week, week.plusWeeks(1), week.plusWeeks(2))) for (c in cases) for (last in parts) {
            val before = mine.session("GYM", w.minusDays(1).atTime(10, 0), 60, part = last, done = true)
            val t0 = System.nanoTime()
            val p = planWeek(PlanRequest(mine, w, weather = wet(w, *c), recent = listOf(before)))
            slowest = maxOf(slowest, (System.nanoTime() - t0) / 1_000_000)
            val why = "$w 비=${c.toList()} 지난주=$last\n${line(p)}"
            assertClean(p)
            assertTrue(p.unmet.isEmpty(), "${p.unmet} $why")
            assertTrue(p.checks.all { it.status == CheckStatus.OK }, "${p.checks} $why")
            assertEquals(2, p.sessions.count { it.activity == "SWIM_LESSON" }, why)
            assertTrue(p.sessions.groupBy { it.date to mine.groupOf(it.activity) }.values.all { it.size == 1 }, why)
            // 순서: 하체는 주 1회를 채우면 건너뜀
            var at = parts.indexOf(last)
            var legs = 0
            line(p).filter { it.activity == "GYM" }.forEach { s ->
                at = (at + 1) % 3
                if (at == 2 && legs == 1) at = 0
                if (at == 2) legs++
                assertEquals(parts[at], s.part, why)
            }
            // 주중 2번은 어쩔 수 없을 때만: 일요일 헬스장 휴무 하루, 토·일 모두 비라 러닝이 평일로 밀리면 하루
            val closed = RuleLogic(mine, emptyList()).offDay("GYM", w.plusDays(6)) != null
            assertEquals((if (closed) 1 else 0) + (if (5 in c && 6 in c) 1 else 0), doubles(p), why)
            count[doubles(p)]++
        }
        println("순서 261가지 주중 2번 0/1/2일: ${count.toList()}, 가장 오래 ${slowest}ms")
        assertTrue(slowest < 3_000, "${slowest}ms")
    }

    @Test
    fun `지난주 일요일 하체면 이번 주 월요일은 러닝 안 함`() {
        val legSun = mine.session("GYM", week.minusDays(1).atTime(10, 0), 60, part = "하체", done = true)
        val p = planWeek(PlanRequest(mine, week, weather = wet(week, 1, 2, 3, 4, 6), recent = listOf(legSun)))
        assertTrue(p.sessions.none { it.activity == "RUN" && it.date == week }, "${line(p)}")
        assertClean(p)
    }

    @Test
    fun `운동을 섞은 순서 - 헬스, 러닝, 자유수영`() {
        val r = base.copy(
            constraints = listOf(
                CountRule(Target(group = "헬스"), 2), CountRule(Target(group = "러닝"), 2), CountRule(swim, 2),
                OrderRule(listOf(gym, run, Target(activity = "FREE_SWIM"))),
            ),
            priority = listOf(run, gym, Target(activity = "FREE_SWIM")), fill = FillRules(),
        )
        val p = planWeek(PlanRequest(r, week, weather = wet(week)))
        assertEquals(listOf("GYM", "RUN", "FREE_SWIM", "GYM", "RUN", "FREE_SWIM"), line(p).map { it.activity })
        assertClean(p)
        assertEquals(CheckStatus.OK, p.checks.single { it.rule == "헬스 → 러닝 → 자유수영" }.status)
        // 지난주 마지막이 헬스면 러닝부터
        val last = r.session("GYM", week.minusDays(1).atTime(10, 0), 60, done = true)
        assertEquals("RUN", line(planWeek(PlanRequest(r, week, weather = wet(week), recent = listOf(last)))).first().activity)
        // 러닝 차례인 화요일에 비가 오면 건너뜀. 횟수는 그대로
        val rain = planWeek(PlanRequest(r, week, weather = wet(week, 1)))
        assertTrue(rain.unmet.isEmpty() && line(rain).none { it.activity == "RUN" && it.date == week.plusDays(1) }, "${line(rain)}")
        assertClean(rain)
    }

    @Test
    fun `부위와 러닝을 섞은 순서 - 러닝 주 1회를 채우면 헬스끼리`() {
        val r = mine.copy(constraints = mine.constraints.filterNot { it is OrderRule || it is ExcludeRule || (it is CountRule && it.target.group == "헬스") } + CountRule(Target(group = "헬스"), 4) + OrderRule(listOf(chest, back, run)), offDays = emptyList())
            .let { it.copy(constraints = it.constraints.filterNot { c -> c is CountRule && c.target == leg }, priority = listOf(run, gym), fill = FillRules()) }
        val p = planWeek(PlanRequest(r, week, weather = wet(week)))
        assertTrue(p.unmet.isEmpty(), "${p.unmet}")
        assertEquals(listOf("가슴·팔", "등", "RUN", "가슴·팔", "등"), line(p).filter { !it.fixed && it.activity != "FREE_SWIM" }.map { it.part ?: it.activity })
        assertClean(p)
    }

    @Test
    fun `격일 - 모든 운동을 하루 걸러, 지난주 일요일에 했으면 화요일부터`() {
        val r = base.copy(
            constraints = listOf(CountRule(Target(group = "헬스"), 3), ExcludeRule(ANY_WORKOUT, ANY_WORKOUT, 1)),
            priority = listOf(gym), fill = FillRules(listOf("RUN", "GYM")),
        )
        val p = planWeek(PlanRequest(r, week, weather = wet(week)))
        assertTrue(p.unmet.isEmpty(), "${p.unmet}")
        assertEquals(listOf(MONDAY, WEDNESDAY, FRIDAY, SUNDAY), line(p).map { it.date.dayOfWeek }.distinct())
        assertClean(p)
        val sunday = r.session("RUN", week.minusDays(1).atTime(10, 0), 60, done = true)
        val q = planWeek(PlanRequest(r, week, weather = wet(week), recent = listOf(sunday)))
        assertEquals(listOf(TUESDAY, THURSDAY, SATURDAY), line(q).map { it.date.dayOfWeek }.distinct())
        assertTrue(q.unmet.isEmpty() && q.checks.none { it.status == CheckStatus.VIOLATED }, "${q.checks}")
    }

    @Test
    fun `격일인데 횟수가 많아 다 못 넣으면 못 넣은 이유를 남기고 오래 안 걸림, 연속된 강습은 그대로`() {
        val r = mine.copy(constraints = mine.constraints + ExcludeRule(ANY_WORKOUT, ANY_WORKOUT, 1), fixed = listOf(WEDNESDAY, THURSDAY).map { FixedSession("SWIM_LESSON", it, t(19), 60, "강습") })
        val t0 = System.nanoTime()
        val p = planWeek(PlanRequest(r, week, weather = wet(week)))
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("격일 + 헬스 5회: ${ms}ms, ${line(p).map { "${it.date.dayOfWeek} ${it.name}" }}")
        assertEquals(2, p.sessions.count { it.fixed })
        assertTrue(p.unmet.any { it.rule.startsWith("헬스") })
        assertClean(p)
        assertTrue(ms < 3_000, "${ms}ms")
    }

    @Test
    fun `하루 한 번만 - 수영 강습 날엔 자유수영을 안 넣음`() {
        val r = mine.copy(fill = FillRules(listOf("FREE_SWIM"), extraUpToPerDay = 2))
        val p = planWeek(PlanRequest(r, week, weather = wet(week)))
        assertTrue(p.sessions.filter { r.groupOf(it.activity) == "수영" }.groupBy { it.date }.values.all { it.size == 1 }, "${line(p)}")
        assertClean(p)
    }

    @Test
    fun `같은 운동은 설정 없이도 하루 한 번만 - 다 못 넣으면 못 넣은 이유`() {
        val r = base.copy(constraints = listOf(CountRule(Target(group = "헬스"), 3)), priority = listOf(gym), fill = FillRules(listOf("GYM"), extraUpToPerDay = 2))
        val from = week.plusDays(5).atStartOfDay()
        val p = planWeek(PlanRequest(r, week, weather = wet(week), replanFrom = from))
        assertEquals(listOf(SATURDAY, SUNDAY), line(p).map { it.date.dayOfWeek }, "${line(p)}")
        assertEquals(1, p.unmet.size)
        assertClean(p)
        // 이미 두 번 한 기록은 그대로 인정
        val twice = listOf(10, 15).map { DoneRecord("GYM", week.plusDays(5).atTime(it, 0), 60) }
        val q = planWeek(PlanRequest(r, week, weather = wet(week), done = twice, replanFrom = from.plusHours(18)))
        assertEquals(3, q.sessions.size, "${line(q)}")
        assertClean(q)
    }

    @Test
    fun `새 사용자는 고른 횟수만큼만 - 빈 날을 안 채움, 예전에 저장된 규칙은 그대로 채움`() {
        fun plan(fill: FillRules, vararg n: Pair<String, Int>) = planWeek(PlanRequest(base.copy(
            constraints = n.map { (g, c) -> CountRule(Target(group = g), c) }, priority = listOf(run, gym, Target(activity = "FREE_SWIM")),
            fill = fill.copy(extraOrder = listOf("RUN", "GYM", "FREE_SWIM")), weather = WeatherRules.NONE,
        ), week))
        assertEquals(listOf("헬스", "헬스"), line(plan(FillRules.EXACT, "헬스" to 2)).map { it.name })
        val p = plan(FillRules.EXACT, "헬스" to 5, "러닝" to 2, "수영" to 2)
        assertEquals(mapOf("헬스" to 5, "러닝" to 2, "자유수영" to 2), p.sessions.groupingBy { it.name }.eachCount())
        assertTrue(doubles(p) == 0 && p.unmet.isEmpty(), "${line(p)}")
        assertEquals(7, plan(FillRules(), "헬스" to 2).sessions.size)
        // 저장했다 읽어도 그대로, 값이 없는 예전 저장본은 채움
        val r = base.copy(fill = FillRules.EXACT)
        assertEquals(r, PlanJson.json.decodeFromString(Rules.serializer(), PlanJson.json.encodeToString(Rules.serializer(), r)))
        assertTrue(PlanJson.json.decodeFromString(FillRules.serializer(), "{}").used)
    }

    @Test
    fun `새 사용자는 같은 운동을 띄워서 넣음`() {
        val bad = mutableListOf<String>()
        fun days(recent: List<PlannedSession> = emptyList(), fixed: List<FixedSession> = emptyList(), from: LocalDate? = null, rain: IntArray = intArrayOf(), vararg n: Pair<String, Int>): String {
            val r = base.copy(
                activities = base.activities.filter { a -> n.any { it.first == base.groupOf(a.id) } },
                constraints = n.map { (g, c) -> CountRule(Target(group = g), c) }, fixed = fixed,
                priority = listOf(run, gym, Target(activity = "FREE_SWIM")).filter { t -> n.any { it.first == base.groupOf(t.activity!!) } },
                fill = FillRules.EXACT.copy(extraOrder = listOf("RUN", "GYM", "FREE_SWIM")),
            )
            val p = planWeek(PlanRequest(r, week, weather = wet(week, *rain), recent = recent, replanFrom = from?.atStartOfDay()))
            if (p.unmet.isNotEmpty() || p.checks.any { it.status == CheckStatus.VIOLATED }) bad += "${n.toList()} ${p.unmet}"
            return line(p).groupBy { r.groupOf(it.activity) }.toSortedMap().map { (g, l) -> g + l.joinToString("") { "월화수목금토일"[it.date.dayOfWeek.value - 1].toString() } }.joinToString(" ").also { println("띄우기 ${n.toList()} 비${rain.toList()} $it") }
        }
        assertEquals("헬스월목", days(n = arrayOf("헬스" to 2)))
        assertEquals("헬스월수금", days(n = arrayOf("헬스" to 3)))
        assertEquals("헬스월수금일", days(n = arrayOf("헬스" to 4)))
        days(n = arrayOf("헬스" to 2, "러닝" to 1, "수영" to 2))
        days(n = arrayOf("헬스" to 3, "러닝" to 3))
        days(n = arrayOf("헬스" to 4, "러닝" to 2, "수영" to 2))
        days(n = arrayOf("헬스" to 5, "러닝" to 2, "수영" to 2))
        days(rain = intArrayOf(0, 3), n = arrayOf("헬스" to 2, "러닝" to 2))
        // 지난주 일요일에 했으면 월요일부터 바로 안 함, 강습과도 띄움, 주 중간에 시작해도 횟수는 채움
        assertEquals("헬스수토", days(recent = listOf(base.session("GYM", week.minusDays(1).atTime(10, 0), 60, done = true)), n = arrayOf("헬스" to 2)))
        assertEquals("수영수토", days(fixed = listOf(FixedSession("SWIM_LESSON", WEDNESDAY, t(19), 60, "강습")), n = arrayOf("수영" to 2)))
        assertEquals("헬스금일", days(from = week.plusDays(4), n = arrayOf("헬스" to 2)))
        assertEquals(emptyList(), bad)
    }

    @Test
    fun `예전 규칙을 순서·쉬기로 옮김`() {
        val old = mine.copy(constraints = listOf(
            CountRule(Target(group = "헬스"), 5), CountRule(leg, 1, 1), AlternateRule("GYM", listOf("가슴·팔", "등")),
            GapRule(leg, 24), ExcludeRule(leg, run, 1), GapRule(run, 48),
            GapRule(swim, 24), ExcludeRule(swim, Target(activity = "FREE_SWIM"), 0), ExcludeRule(ANY_WORKOUT, ANY_WORKOUT, 0),
        ))
        val new = old.simplified()
        assertEquals(
            setOf(CountRule(Target(group = "헬스"), 5), CountRule(leg, 1, 1), ExcludeRule(leg, run, 1), OrderRule(listOf(chest, back, leg)), ExcludeRule(run, run, 1), ExcludeRule(ANY_WORKOUT, ANY_WORKOUT, 0)),
            new.constraints.toSet(),
        )
        assertEquals(new, new.simplified())
        assertEquals(new, PlanJson.json.decodeFromString(Rules.serializer(), PlanJson.json.encodeToString(Rules.serializer(), new)))
        assertEquals(base, base.simplified())
    }

    @Test
    fun `순서·부위 횟수 바꾸기와 운동 삭제`() {
        val r = base.copy(activities = base.activities.map { it.copy(parts = emptyList()) }, priority = listOf(run, gym)).withOrder(listOf(chest, back, run))
        assertEquals(listOf("가슴·팔", "등"), r.def("GYM").parts)
        assertEquals(listOf(run, back, gym), r.withPartCount(back, 2).priority)
        assertEquals(r, r.withPartCount(back, 2).withPartCount(back, 0))
        assertEquals(OrderRule(listOf(chest, back)), r.removeActivity("RUN").order)
        assertNull(r.removeActivity("GYM").order)
        assertNull(r.withOrder(emptyList()).order)
    }

    @Test
    fun `화면 문장`() {
        fun say(x: Constraint) = mine.describe(x)
        assertEquals("헬스 가슴·팔 → 등 → 하체", say(OrderRule(listOf(chest, back, leg))))
        assertEquals("헬스 등 → 러닝", say(OrderRule(listOf(back, run))))
        assertEquals("수영 하루 한 번만", say(ExcludeRule(swim, swim, 0)))
        assertEquals("러닝 이틀 연속 안 하기", say(ExcludeRule(run, run, 1)))
        assertEquals("하루 걸러 운동하기 (운동한 다음 날은 쉬기)", say(ExcludeRule(ANY_WORKOUT, ANY_WORKOUT, 1)))
        assertEquals("헬스 하체 한 날·다음 날 러닝 안 함", say(ExcludeRule(leg, run, 1)))
    }
}
