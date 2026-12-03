package app.workoutplanner.planner

import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.assertNotNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 저장소 테스트는 예시 값만 씀 (개인 규칙은 PersonalRulesTest, data/ 폴더). */
class PlannerTest {
    private val week = LocalDate.of(2027, 3, 1) // 월요일

    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    // 예전 고정 종목을 새 운동 목록으로 (id 는 예전 이름 그대로)
    private val GYM = "GYM"
    private val RUN = "RUN"
    private val FREE_SWIM = "FREE_SWIM"
    private val SWIM_LESSON = "SWIM_LESSON"
    private val LEG = "하체"
    private val leg = Target(activity = GYM, part = LEG)
    private val legRules = listOf(CountRule(leg, 2, 2), GapRule(leg, 24), ExcludeRule(leg, Target(activity = RUN), 1))

    private val rules = Rules(
        availability = listOf(
            DayWindows(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), listOf(TimeWindow(t(19), t(21)), TimeWindow(t(6, 30), t(7, 30)))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(19)))),
        ),
        activities = listOf(
            ActivityDef(GYM, "헬스", minutes = 80, parts = listOf(LEG)),
            ActivityDef(RUN, "러닝", minutes = 60, outdoor = true),
            ActivityDef(FREE_SWIM, "자유수영", group = "수영", minutes = 60, facility = "pool"),
            ActivityDef(SWIM_LESSON, "수영 강습", group = "수영", minutes = 60, facility = "pool"),
        ),
        constraints = listOf(CountRule(Target(group = "헬스"), 4), CountRule(Target(group = "러닝"), 2), CountRule(Target(group = "수영"), 2)) + legRules,
        priority = listOf(Target(activity = RUN), leg, Target(activity = GYM)),
        fill = FillRules(extraOrder = listOf(FREE_SWIM, GYM, RUN)),
        fixed = listOf(
            FixedSession(SWIM_LESSON, TUESDAY, t(20), 60, "강습"),
            FixedSession(SWIM_LESSON, THURSDAY, t(20), 60, "강습"),
        ),
        facilities = listOf(
            Facility(
                id = "pool", name = "수영장", open = TimeWindow(t(6), t(22)),
                closedTimes = listOf(TimeWindow(t(12), t(13))),
                closedNthWeekdays = listOf(NthWeekday(SUNDAY, listOf(1, 3))),
                startOnTheHour = true,
            ),
        ),
    )

    private fun weather(
        precip: (LocalDateTime) -> Boolean = { false },
        temp: (LocalDateTime) -> Double = { 10.0 },
        start: LocalDate = week.minusDays(1),
    ) = (0L until 9 * 24L).map { start.atStartOfDay().plusHours(it) }.map { WeatherHour(it, precip(it), temp(it)) }

    private fun plan(
        r: Rules = rules,
        w: List<WeatherHour> = weather(),
        done: List<DoneRecord> = emptyList(),
        from: LocalDateTime? = null,
        previous: List<PlannedSession>? = null,
    ) = planWeek(PlanRequest(r, week, w, done, from, previous))

    private fun WeekPlan.noViolations() {
        val bad = checks.filter { it.status == CheckStatus.VIOLATED }
        assertTrue(bad.isEmpty(), "규칙 위반: $bad\n${toMarkdown(rules)}")
    }

    private fun WeekPlan.count(group: String) = sessions.count { rules.groupOf(it.activity) == group }
    private fun Rules.withMin(group: String, n: Int) =
        copy(constraints = constraints.map { if (it is CountRule && it.target == Target(group = group)) it.copy(min = n) else it })
    private fun WeekPlan.status(prefix: String) = checks.first { it.rule.startsWith(prefix) }.status

    @Test
    fun `기본 주 - 모든 규칙 통과, 최소 횟수 채움`() {
        val p = plan()
        println(p.toMarkdown(rules))
        p.noViolations()
        assertTrue(p.checks.all { it.status == CheckStatus.OK })
        assertTrue(p.count("헬스") >= 4)
        assertTrue(p.count("러닝") >= 2)
        assertEquals(2, p.sessions.count { (it.part == LEG) })
        assertEquals(2, p.sessions.count { it.activity == SWIM_LESSON })
        // 자유수영은 정각 시작, 12~13시 안 걸침
        p.sessions.filter { it.activity == FREE_SWIM }.forEach {
            assertEquals(0, it.start.minute)
            assertTrue(it.end.toLocalTime() <= t(12) || it.start.toLocalTime() >= t(13))
        }
        // 첫째 일요일 휴관
        assertTrue(p.sessions.none { it.activity == FREE_SWIM && it.date == week.plusDays(6) })
    }

    @Test
    fun `비·눈은 절대 금지 - 일주일 내내 비면 러닝 0회, 이유 표시`() {
        val p = plan(w = weather(precip = { true }))
        p.noViolations()
        assertEquals(0, p.count("러닝"))
        assertEquals(CheckStatus.NOT_POSSIBLE, p.status("러닝 주"))
        assertTrue(p.unmet.any { it.rule.startsWith("러닝") && "비·눈" in it.reason })
        assertTrue(p.count("헬스") >= 4)
    }

    @Test
    fun `비 오는 시간은 피해서 러닝`() {
        val rainy = setOf(week, week.plusDays(1), week.plusDays(2))
        val p = plan(w = weather(precip = { it.toLocalDate() in rainy }))
        p.noViolations()
        assertTrue(p.count("러닝") >= 2)
        assertTrue(p.sessions.none { it.activity == RUN && it.date in rainy })
        assertTrue(p.reasons.any { it.startsWith("비·눈 예보") })
    }

    @Test
    fun `영하뿐이면 최소 횟수만, 가장 덜 추운 때`() {
        val warmest = setOf(week.plusDays(2).atTime(19, 0), week.plusDays(5).atTime(14, 0))
        val p = plan(w = weather(temp = { if (it in warmest) -1.0 else -6.0 }))
        p.noViolations()
        val runs = p.sessions.filter { it.activity == RUN }
        assertEquals(2, runs.size)
        assertEquals(warmest, runs.map { it.start }.toSet())
        assertTrue(p.reasons.any { "영하" in it })
    }

    @Test
    fun `하체 날과 다음 날 러닝 금지 - 지난주 기록 포함`() {
        val done = listOf(DoneRecord(GYM, week.minusDays(1).atTime(10, 0), 50, part = LEG))
        val p = plan(done = done)
        p.noViolations()
        assertTrue(p.sessions.none { it.activity == RUN && it.date == week })
        val legDays = p.sessions.filter { (it.part == LEG) }.map { it.date }
        p.sessions.filter { it.activity == RUN }.forEach { run ->
            assertTrue(run.date !in legDays && run.date.minusDays(1) !in legDays)
        }
    }

    @Test
    fun `휴장 기간엔 수영 빼고 이유 남김`() {
        val closed = rules.copy(facilities = rules.facilities.map {
            it.copy(closures = listOf(DateRange(week.plusDays(2), week.plusDays(4), "휴장")))
        })
        val p = plan(r = closed)
        p.noViolations()
        val closedDays = (2L..4L).map { week.plusDays(it) }
        assertTrue(p.sessions.none { rules.groupOf(it.activity) == "수영" && it.date in closedDays })
        assertEquals(CheckStatus.NOT_POSSIBLE, p.status("고정 일정"))
        assertTrue(p.reasons.any { "강습" in it && "휴장" in it })
    }

    @Test
    fun `예외 일정엔 운동 안 넣음`() {
        val r = rules.copy(exceptions = listOf(Blackout(week.plusDays(5).atTime(0, 0), week.plusDays(6).atTime(23, 59), "출장")))
        val p = plan(r = r)
        p.noViolations()
        assertTrue(p.sessions.none { it.date == week.plusDays(5) || it.date == week.plusDays(6) })
    }

    @Test
    fun `기록 보정 - 실제 끝(기록+15분) 기준 2시간 간격`() {
        val done = listOf(DoneRecord(GYM, week.atTime(17, 0), 60)) // 실제 끝 18:15 → 20:15 이후만
        val p = plan(done = done)
        p.noViolations()
        assertTrue(p.sessions.none { !it.done && it.date == week && it.start < week.atTime(20, 15) && it.start > week.atTime(17, 0) })
    }

    @Test
    fun `규칙 바꾸면 남은 날만 다시 짬 - 기록 반영, 바뀐 점 문장`() {
        val first = plan()
        val from = week.plusDays(2).atStartOfDay() // 수요일부터 다시
        val done = first.sessions.filter { it.start < from }.map {
            DoneRecord(it.activity, it.start, it.minutes - rules.recordPaddingMinutes, it.part)
        }
        val changed = rules.withMin("헬스", 6)
        val p = planWeek(PlanRequest(changed, week, weather(), done, from, first.sessions))
        println(p.toMarkdown(changed))
        assertTrue(p.checks.none { it.status == CheckStatus.VIOLATED }, p.toMarkdown(changed))
        assertTrue(p.sessions.filter { !it.done }.all { it.start >= from })
        assertTrue(p.count("헬스") >= 6)
        assertTrue(p.reasons.any { it.startsWith("추가:") })
    }

    @Test
    fun `하체 사이 최소 24시간 - 지난주 기록 포함`() {
        val done = listOf(DoneRecord(GYM, week.minusDays(1).atTime(17, 0), 65, part = LEG)) // 실제 끝 일 18:20
        val p = plan(done = done)
        p.noViolations()
        val legs = (done.map { it.start.plusMinutes(80) to it.start } +
            p.sessions.filter { (it.part == LEG) && !it.done }.map { it.end to it.start }).sortedBy { it.second }
        legs.zipWithNext().forEach { (a, b) -> assertTrue(!b.second.isBefore(a.first.plusHours(24)), "$a → $b") }
    }

    @Test
    fun `빈 시간 하루 2개까지 - 자유수영 먼저, 평일 2개는 주 2회까지`() {
        val r = rules.copy(
            fill = rules.fill.copy(extraUpToPerDay = 2),
            facilities = rules.facilities.map { it.copy(closedNthWeekdays = emptyList()) }, // 일요일도 수영장 엶
        )
        val p = plan(r = r)
        println(p.toMarkdown(r))
        p.noViolations()
        val weekdayDoubles = (0L..4L).map { week.plusDays(it) }.count { d -> p.sessions.count { it.date == d } >= 2 }
        assertTrue(weekdayDoubles <= 2)
        assertEquals(2, p.sessions.count { it.date == week.plusDays(5) }) // 토 2개
        assertTrue(p.sessions.any { it.activity == FREE_SWIM }) // 수영장 여는 날 빈 시간은 자유수영
    }

    @Test
    fun `강습 빠진 주 - 최소 횟수 단계에선 자유수영으로 안 메움`() {
        val closed = rules.copy(facilities = rules.facilities.map {
            it.copy(closures = listOf(DateRange(week, week.plusDays(4), "휴장")))
        })
        val p = plan(r = closed) // extraUpToPerDay=1, 주말은 최소 횟수 운동으로 차 있음
        p.noViolations()
        assertTrue(p.count("헬스") >= 4 && p.count("러닝") >= 2)
        assertEquals(CheckStatus.NOT_POSSIBLE, p.status("수영 주"))
    }

    // ---------- 이동 시간 (3-12 ③) ----------

    private val travelRules = rules.copy(
        availability = listOf(
            DayWindows(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), listOf(TimeWindow(t(18), t(22), origin = Area.WORK))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(19), origin = Area.HOME))),
        ),
        activities = listOf(
            ActivityDef(GYM, "헬스", minutes = 80, place = "gym", parts = listOf(LEG)),
            ActivityDef(RUN, "러닝", minutes = 60, outdoor = true, place = "park"),
            // 예전엔 목록에 없어도 채우는 순서에 있으면 60분짜리로 넣었음 → 같은 결과가 나오게 시설·장소 없이 둠
            ActivityDef(FREE_SWIM, "자유수영", group = "수영", minutes = 60),
        ),
        constraints = listOf(CountRule(Target(group = "헬스"), 4), CountRule(Target(group = "러닝"), 2)) + legRules,
        fixed = emptyList(),
        facilities = emptyList(),
        places = listOf(
            Place("gym", "회사 앞 헬스장", Area.WORK, travelMinutes = 10),
            Place("park", "집 앞 공원", Area.HOME, travelMinutes = 10),
        ),
        commuteMinutes = 50,
    )

    @Test
    fun `이동 시간 - 퇴근 18시 + 회사 근처 10분 = 18시10분, 집 근처는 퇴근길 50분 더해 19시`() {
        val p = plan(r = travelRules)
        println(p.toMarkdown(travelRules))
        p.noViolations()
        val weekdayGyms = p.sessions.filter { it.activity == GYM && RuleLogic.isWeekday(it.date) }
        assertTrue(weekdayGyms.isNotEmpty())
        assertTrue(weekdayGyms.all { it.start.toLocalTime() >= t(18, 10) })
        assertTrue(weekdayGyms.any { it.start.toLocalTime() == t(18, 10) })
        p.sessions.filter { it.activity == RUN && RuleLogic.isWeekday(it.date) }.forEach {
            assertTrue(it.start.toLocalTime() >= t(19), "$it")
        }
    }

    @Test
    fun `장소가 다른 두 운동 사이엔 이동 시간만큼 간격 더함`() {
        val r = travelRules.copy(fill = rules.fill.copy(extraUpToPerDay = 2))
        val p = plan(r = r)
        p.noViolations()
        for (d in (0L..6L).map { week.plusDays(it) }) {
            p.sessions.filter { it.date == d }.sortedBy { it.start }.zipWithNext().forEach { (a, b) ->
                val travel = if (a.activity != b.activity) 10 else 0
                assertTrue(!b.start.isBefore(a.end.plusMinutes(120L + travel)), "$a → $b")
            }
        }
    }

    // ---------- 날씨·붐비는 시간: 절대 안 함 / 가능하면 피함 / 상관없음 (3-12 ④⑦) ----------

    @Test
    fun `영하를 절대 안 함으로 바꾸면 영하뿐인 주엔 러닝 0회`() {
        val r = rules.copy(weather = WeatherRules(cold = TempRule(0.0, Severity.FORBID)))
        val p = plan(r = r, w = weather(temp = { -3.0 }))
        p.noViolations()
        assertEquals(0, p.count("러닝"))
        assertTrue(p.unmet.any { it.rule.startsWith("러닝") && "영하" in it.reason })
    }

    @Test
    fun `영하를 상관없음으로 하면 이유 없이 그냥 넣음`() {
        val r = rules.copy(weather = WeatherRules(cold = TempRule(0.0, Severity.IGNORE)))
        val p = plan(r = r, w = weather(temp = { -3.0 }))
        p.noViolations()
        assertTrue(p.count("러닝") >= 2)
        assertTrue(p.reasons.none { "영하" in it })
    }

    @Test
    fun `폭염 피함 - 덜 더운 시간이 있으면 거기, 미세먼지 절대 안 함이면 0회`() {
        val r = rules.copy(weather = WeatherRules(heat = TempRule(33.0, Severity.AVOID)))
        val cool = setOf(week.plusDays(1), week.plusDays(3)) // 화·목 아침(06~08시)만 덜 더움
        val p = plan(r = r, w = weather(temp = { if (it.toLocalDate() in cool && it.hour in 6..7) 25.0 else 35.0 }))
        p.noViolations()
        val runs = p.sessions.filter { it.activity == RUN }
        assertEquals(2, runs.size)
        assertTrue(runs.all { it.date == week.plusDays(1) || it.date == week.plusDays(3) }, "$runs")

        val dusty = rules.copy(weather = WeatherRules(dust = Severity.FORBID))
        val p2 = plan(r = dusty, w = weather().map { it.copy(dustBad = true) })
        assertEquals(0, p2.count("러닝"))
        assertTrue(p2.unmet.any { "미세먼지" in it.reason })
    }

    @Test
    fun `붐비는 시간은 피하고, 그 시간뿐이면 넣고 이유 표시`() {
        val busy = CrowdWindow(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), t(18), t(22))
        val r = travelRules.copy(places = travelRules.places.map { if (it.id == "gym") it.copy(crowded = listOf(busy)) else it })
        val p = plan(r = r)
        p.noViolations()
        // 주말에 헬스를 먼저 넣고, 모자란 만큼만 평일 붐비는 시간에
        val weekdayGyms = p.sessions.filter { it.activity == GYM && RuleLogic.isWeekday(it.date) }
        val weekendGyms = p.sessions.filter { it.activity == GYM && !RuleLogic.isWeekday(it.date) }
        assertTrue(weekendGyms.size >= 2)
        assertEquals(4 - weekendGyms.size, weekdayGyms.size)
        if (weekdayGyms.isNotEmpty()) assertTrue(p.reasons.any { "붐비는" in it })
    }

    // ---------- 실행 자동 확인 (3-12 ①) ----------

    @Test
    fun `워치 기록 판정 - 15분 늦어도 함, 다른 종목은 바꿔서 함, 없으면 안 함, 걷기는 무시`() {
        val gym = rules.session(GYM, week.atTime(18, 0), 80)
        val run = rules.session(RUN, week.plusDays(1).atTime(18, 0), 60)
        val swim = rules.session(FREE_SWIM, week.plusDays(2).atTime(18, 0), 60)
        val later = rules.session(GYM, week.plusDays(3).atTime(18, 0), 80)
        val records = listOf(
            WorkoutRecord(GYM, week.atTime(18, 12), week.atTime(19, 0)),
            WorkoutRecord(GYM, week.plusDays(1).atTime(18, 5), week.plusDays(1).atTime(18, 50)),
            WorkoutRecord(null, week.plusDays(2).atTime(18, 0), week.plusDays(2).atTime(18, 40)), // 걷기
        )
        val now = week.plusDays(3).atTime(12, 0)
        val v = RecordMatcher.check(listOf(gym, run, swim, later), records, now, rules)
        assertEquals(3, v.size) // 목요일 칸은 아직 확인 시각 전
        assertEquals(Verdict.DONE, v[0].verdict)
        assertEquals(Verdict.SWAPPED, v[1].verdict)
        assertEquals(Verdict.MISSED, v[2].verdict)
        assertEquals("18:00 자유수영 기록이 없어요. 계획을 다시 짤까요?", v[2].question)
        assertTrue("대신 헬스" in v[1].question!!)
        assertEquals(gym.end.plusMinutes(60L), RecordMatcher.dueAt(gym, rules))
    }

    @Test
    fun `규칙은 JSON으로 저장하고 다시 읽을 수 있음`() {
        val text = PlanJson.toJson(rules)
        assertTrue("\"MONDAY\"" in text && "\"19:00\"" in text)
        assertEquals(rules, PlanJson.rules(text))
    }

    // ---------- 사용자 정의 운동·규칙 ----------

    @Test
    fun `예전 모양 규칙·계획 JSON은 새 모양으로 바꿔 읽고 계획 결과가 같음`() {
        // 예전 저장 모양: 종목 고정, 종목별 최소 횟수, 하체 규칙 없음(= 기본 2회), 채우는 순서 없음(= 자유수영·헬스·러닝)
        val old = """
            {
             "availability": [
              {"days": ["MONDAY","TUESDAY","WEDNESDAY","THURSDAY","FRIDAY"], "windows": [{"start": "19:00", "end": "21:00"}, {"start": "06:30", "end": "07:30"}]},
              {"days": ["SATURDAY","SUNDAY"], "windows": [{"start": "09:00", "end": "19:00"}]}
             ],
             "activities": [
              {"activity": "GYM", "preferredMinutes": 80},
              {"activity": "RUN", "preferredMinutes": 60, "outdoor": true},
              {"activity": "FREE_SWIM", "preferredMinutes": 60, "facility": "pool"},
              {"activity": "SWIM_LESSON", "preferredMinutes": 60, "facility": "pool"}
             ],
             "minimums": [{"category": "GYM", "perWeek": 4}, {"category": "RUN", "perWeek": 2}, {"category": "SWIM", "perWeek": 2}],
             "fixed": [
              {"activity": "SWIM_LESSON", "day": "TUESDAY", "start": "20:00", "minutes": 60, "label": "강습"},
              {"activity": "SWIM_LESSON", "day": "THURSDAY", "start": "20:00", "minutes": 60, "label": "강습"}
             ],
             "facilities": [{"id": "pool", "name": "수영장", "open": {"start": "06:00", "end": "22:00"},
              "closedTimes": [{"start": "12:00", "end": "13:00"}], "closedNthWeekdays": [{"day": "SUNDAY", "nth": [1, 3]}], "startOnTheHour": true}]
            }
        """.trimIndent()
        val migrated = PlanJson.rules(old)
        assertEquals(listOf("헬스", "러닝", "자유수영", "수영 강습"), migrated.activities.map { it.name })
        assertEquals(rules.constraints, migrated.constraints)
        assertEquals(rules.priority, migrated.priority)
        assertEquals(rules.fill, migrated.fill)
        assertEquals(GYM, migrated.activityForHealthType("STRENGTH_TRAINING"))
        assertEquals(plan().sessions, plan(r = migrated).sessions)

        // 예전 계획 칸: leg → part 하체, 이름 채움
        val oldPlan = """{"weekStart": "2027-03-01", "sessions": [{"activity": "GYM", "start": "2027-03-01T19:00", "minutes": 80, "leg": true}],
            "checks": [], "reasons": [], "unmet": []}"""
        val s = PlanJson.plan(oldPlan).sessions.single()
        assertEquals(LEG, s.part)
        assertEquals("헬스 하체", Reasons.what(s))
    }

    /** 요가(실내, 주 2회, 사이 48시간)·자전거(야외, 주 1회, 자전거 한 날·다음 날 러닝 안 함) 추가. */
    private val custom = rules.copy(
        activities = rules.activities + listOf(
            ActivityDef("yoga", "요가", minutes = 50, healthTypes = listOf("YOGA")),
            ActivityDef("bike", "자전거", minutes = 60, outdoor = true, healthTypes = listOf("BIKING")),
        ),
        constraints = rules.constraints + listOf(
            CountRule(Target(group = "요가"), 2),
            GapRule(Target(activity = "yoga"), 48),
            CountRule(Target(group = "자전거"), 1, 1),
            ExcludeRule(Target(activity = "bike"), Target(activity = RUN), 1),
        ),
        priority = listOf(Target(activity = "bike"), Target(activity = RUN), leg, Target(activity = "yoga"), Target(activity = GYM)),
        day = rules.day.copy(weekdayDoubleMaxPerWeek = 3),
    )

    @Test
    fun `새 운동 추가 - 요가·자전거도 최소 횟수·간격·같이 못 하는 운동 규칙대로 짬`() {
        val p = plan(r = custom)
        println(p.toMarkdown(custom))
        assertTrue(p.checks.none { it.status == CheckStatus.VIOLATED }, p.toMarkdown(custom))
        val yoga = p.sessions.filter { it.activity == "yoga" }.sortedBy { it.start }
        assertEquals(2, yoga.size)
        assertTrue(yoga.all { it.minutes == 50 && it.name == "요가" })
        assertTrue(!yoga[1].start.isBefore(yoga[0].end.plusHours(48)), "$yoga")
        val bike = p.sessions.single { it.activity == "bike" }
        p.sessions.filter { it.activity == RUN }.forEach {
            assertTrue(it.date != bike.date && it.date != bike.date.plusDays(1), "자전거 ${bike.start} 러닝 ${it.start}")
        }
        // 기존 운동 최소 횟수도 그대로
        assertTrue(p.count("헬스") >= 4 && p.count("러닝") >= 2)
        assertTrue(p.checks.any { it.rule == "자전거 한 날·다음 날 러닝 안 함" && it.status == CheckStatus.OK })
        assertTrue(p.checks.any { it.rule == "요가 사이 48시간 이상" && it.status == CheckStatus.OK })
        assertEquals("yoga", custom.activityForHealthType("YOGA"))
    }

    @Test
    fun `운동을 지우면 그 운동 규칙·순서·고정 일정도 같이 지우고, 묶음에 남은 운동이 있으면 묶음 규칙은 둠`() {
        val noRun = custom.removeActivity(RUN)
        assertTrue(noRun.activities.none { it.id == RUN })
        assertTrue(noRun.constraints.none { c -> c.targets.any { it.activity == RUN || it.group == "러닝" } })
        assertTrue(noRun.priority.none { it.activity == RUN } && RUN !in noRun.fill.extraOrder)
        val p = plan(r = noRun)
        p.noViolations()
        assertEquals(0, p.count("러닝"))

        val noLesson = rules.removeActivity(SWIM_LESSON)
        assertTrue(noLesson.fixed.isEmpty())
        assertTrue(noLesson.countRules.any { it.target == Target(group = "수영") }) // 자유수영이 남아 있음
        assertEquals(rules.minimumRules.size, rules.withMinimum(Target(group = "헬스"), 5).minimumRules.size)
        assertTrue(rules.withMinimum(Target(group = "러닝"), 0).countRules.none { it.target == Target(group = "러닝") })
    }

    @Test
    fun `새 야외 운동도 비·눈엔 안 넣고, 다 막히면 이유를 남김`() {
        val rainy = setOf(week, week.plusDays(1), week.plusDays(2), week.plusDays(3))
        val p = plan(r = custom, w = weather(precip = { it.toLocalDate() in rainy }))
        p.noViolations()
        val bike = p.sessions.filter { it.activity == "bike" }
        assertEquals(1, bike.size)
        assertTrue(bike.none { it.date in rainy })
        assertTrue(p.reasons.any { it.startsWith("비·눈 예보") && "자전거" in it })

        val allRain = plan(r = custom, w = weather(precip = { true }))
        assertEquals(0, allRain.sessions.count { it.activity == "bike" })
        val unmet = allRain.unmet.firstOrNull { it.rule.startsWith("자전거") }
        assertNotNull(unmet)
        assertTrue("비·눈" in unmet.reason)
        // 요가는 실내라 비와 상관없이 2회
        assertEquals(2, allRain.sessions.count { it.activity == "yoga" })
    }
}
