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
        holidayAsWeekend = false, // 기준 주에 공휴일이 있어서 끔 (공휴일은 HolidaysTest)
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
    fun `비·눈을 가능하면 피함 - 비뿐이면 최소 횟수만 넣고 이유 표시`() {
        val p = plan(r = rules.copy(weather = WeatherRules(Severity.AVOID)), w = weather(precip = { true }))
        p.noViolations()
        assertEquals(2, p.count("러닝"))
        assertTrue(p.reasons.any { "비·눈 시간뿐이라" in it })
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
    fun `못 하는 날 - 매월 n째 요일과 날짜`() {
        val gymOff = OffDay(Target(group = "헬스"), SUNDAY, listOf(2, 4))
        assertTrue(gymOff.on(LocalDate.of(2026, 12, 13)) && gymOff.on(LocalDate.of(2026, 12, 27)))
        assertTrue(!gymOff.on(LocalDate.of(2026, 12, 20)) && !gymOff.on(LocalDate.of(2026, 12, 6)))
        assertEquals("헬스 · 매월 둘째·넷째 일요일", Summaries.offDays(rules.copy(offDays = listOf(gymOff))).single())

        // 3/7 = 첫째 일요일: 헬스만 못 함. 3/6 토요일: 모든 운동 못 함
        val r = rules.copy(offDays = listOf(
            OffDay(Target(group = "헬스"), SUNDAY, listOf(1)),
            OffDay(from = week.plusDays(5), to = week.plusDays(5)),
        ))
        val p = plan(r = r)
        assertTrue(p.sessions.none { it.date == week.plusDays(5) })
        assertTrue(p.sessions.none { it.date == week.plusDays(6) && rules.groupOf(it.activity) == "헬스" })
        assertTrue(p.checks.none { it.rule == "못 하는 날" && it.status == CheckStatus.VIOLATED })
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
        // 같은 운동은 하루 한 번 → 남은 날로는 6회가 안 되면 되는 만큼 넣고 이유를 남김
        assertEquals(5, p.count("헬스"))
        assertTrue(p.unmet.any { it.rule.startsWith("헬스") })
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

    // ---------- 고른 시간 그대로 ----------

    private val travelRules = rules.copy(
        availability = listOf(
            DayWindows(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY), listOf(TimeWindow(t(18), t(22)))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(19)))),
        ),
        activities = listOf(
            ActivityDef(GYM, "헬스", minutes = 80, parts = listOf(LEG)),
            ActivityDef(RUN, "러닝", minutes = 60, outdoor = true),
            // 예전엔 목록에 없어도 채우는 순서에 있으면 60분짜리로 넣었음 → 같은 결과가 나오게 시설 없이 둠
            ActivityDef(FREE_SWIM, "자유수영", group = "수영", minutes = 60),
        ),
        constraints = listOf(CountRule(Target(group = "헬스"), 4), CountRule(Target(group = "러닝"), 2)) + legRules,
        fixed = emptyList(),
        facilities = emptyList(),
    )

    @Test
    fun `고른 시간 그대로 시작 - 출퇴근이나 이동 시간을 더하지 않음`() {
        val p = plan(r = travelRules)
        p.noViolations()
        val weekday = p.sessions.filter { RuleLogic.isWeekday(it.date) }
        assertTrue(weekday.any { it.start.toLocalTime() == t(18) })
        assertTrue(weekday.all { it.start.minute % 30 == 0 })
    }

    @Test
    fun `예전 규칙의 출퇴근·장소·붐비는 시간은 무시하고, 알림은 30분 전으로 고정`() {
        val places = """"places": [{"id": "gym", "name": "헬스장", "travelMinutes": 10, "crowded": [{"days": ["MONDAY"], "start": "18:00", "end": "21:00"}]}],"""
        val old = PlanJson.toJson(travelRules).replaceFirst("{", "{\"commuteMinutes\": 30, $places").replace("\"facility\": null", "\"facility\": null, \"place\": \"gym\"")
            .replace("\"reminderMinutesBefore\": 30", "\"reminderMinutesBefore\": 60").replace("\"end\": \"22:00\"", "\"end\": \"22:00\", \"origin\": \"WORK\"")
        assertEquals(travelRules, PlanJson.rules(old))
        assertEquals(0, PlanJson.rules(PlanJson.toJson(travelRules.copy(reminderMinutesBefore = 0))).reminderMinutesBefore)
    }

    @Test
    fun `30분보다 짧게 정한 운동도 그 시간으로 넣음`() {
        val r = rules.copy(
            activities = rules.activities + ActivityDef("custom_1", "스쿼트", minutes = 20),
            constraints = rules.constraints + CountRule(Target(group = "스쿼트"), 1), priority = listOf(Target(activity = "custom_1")) + rules.priority,
        )
        val p = plan(r = r)
        p.noViolations()
        assertTrue(p.sessions.filter { it.activity == "custom_1" }.let { l -> l.isNotEmpty() && l.all { it.minutes == 20 } })
    }

    @Test
    fun `예전 추위·폭염 기준은 절대 안 함만 기온 범위로 바꿔 읽음`() {
        fun read(cold: String, heat: String) = PlanJson.rules(
            """{"availability": [], "activities": [], "weather": {"precipitation": "AVOID", "cold": {"thresholdC": 5.0, "severity": "$cold"}, "heat": {"thresholdC": 33.0, "severity": "$heat"}, "dust": "IGNORE"}}""",
        ).weather
        assertEquals(WeatherRules(Severity.AVOID, temp = TempRange(5, 32)), read("FORBID", "FORBID"))
        assertEquals(TempRange(5, TempChoices.MAX), read("FORBID", "AVOID").temp)
        assertEquals(null, read("AVOID", "IGNORE").temp)
        val r = rules.copy(weather = WeatherRules(Severity.IGNORE, Severity.AVOID, TempRange(-3, 28)))
        assertEquals(r, PlanJson.rules(PlanJson.toJson(r)))
    }

    // ---------- 실외 운동 조건: 절대 안 함 / 가능하면 피함 / 안 고름, 기온 범위 ----------

    @Test
    fun `기온 범위 밖뿐인 주엔 실외 운동을 모두 안 넣음`() {
        val r = custom.copy(weather = WeatherRules(temp = TempRange(0, 28)))
        val p = plan(r = r, w = weather(temp = { -3.0 }))
        p.noViolations()
        assertEquals(0, p.count("러닝"))
        assertEquals(0, p.count("자전거"))
        assertTrue(p.unmet.any { it.rule.startsWith("러닝") && "0℃ 미만" in it.reason })
        assertTrue(p.count("헬스") >= 1) // 실내는 상관없음
    }

    @Test
    fun `조건을 하나도 안 고르면 비·추위·미세먼지·예보 없음과 상관없이 같은 계획`() {
        val r = rules.copy(weather = WeatherRules.NONE)
        val fine = plan(r = r)
        val bad = plan(r = r, w = weather(precip = { true }).map { it.copy(dustBad = true, tempC = -15.0) })
        bad.noViolations()
        assertTrue(bad.count("러닝") >= 2)
        assertEquals(fine.sessions, bad.sessions)
        assertEquals(emptyList(), plan(r = r, w = emptyList()).reasons)
    }

    @Test
    fun `더우면 범위 안인 시간에만, 미세먼지 절대 안 함이면 0회`() {
        val r = rules.copy(weather = WeatherRules(temp = TempRange(5, 25)))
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
    fun `기온 최저를 최고보다 높이면 최고도 같이 올림`() {
        assertEquals(TempRange(10, 28), TempChoices.withMin(TempRange(5, 28), 10))
        assertEquals(TempRange(30, 35), TempChoices.withMin(TempRange(5, 28), 30))
        assertEquals(TempRange(39, 40), TempChoices.withMin(TempRange(5, 28), 39))
    }

    // ---------- 실행 자동 확인 (3-12 ①) ----------

    @Test
    fun `확인 시각과 묻는 문장 - 다른 운동 기록이 있으면 같이 알려줌`() {
        val run = rules.session(RUN, week.atTime(18, 0), 60)
        assertEquals(run.end.plusMinutes(60L), RecordMatcher.dueAt(run, rules))
        assertTrue("기록이 삼성헬스에 없어요" in RecordMatcher.question(run, listOf(run), rules))
        val synced = RecordMatcher.sync(listOf(run), listOf(WorkoutRecord("a", GYM, week.atTime(18, 5), week.atTime(18, 50))), week, rules)
        assertTrue("대신 헬스" in RecordMatcher.question(run, synced, rules))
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
        assertEquals(plan(r = rules.copy(holidayAsWeekend = true)).sessions, plan(r = migrated).sessions)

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
