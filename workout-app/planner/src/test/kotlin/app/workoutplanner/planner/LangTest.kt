package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 영어 화면: 계획·이유 문장에 한국어가 안 섞이고, 계획 자체는 언어와 상관없이 같음. */
class LangTest {
    private val week = LocalDate.of(2027, 3, 1) // 월요일
    private lateinit var before: Locale

    @BeforeTest fun english() { before = Locale.getDefault(); Locale.setDefault(Locale.US) }
    @AfterTest fun back() = Locale.setDefault(before)

    private fun t(h: Int) = LocalTime.of(h, 0)
    private val leg = Target(activity = "GYM", part = "하체")
    private val rules = Rules(
        availability = listOf(DayWindows(DayOfWeek.entries.take(5), listOf(TimeWindow(t(18), t(21)))), DayWindows(DayOfWeek.entries.drop(5), listOf(TimeWindow(t(9), t(19))))),
        activities = listOf(
            ActivityDef("GYM", "헬스", minutes = 60, parts = listOf("하체")),
            ActivityDef("RUN", "러닝", minutes = 60, outdoor = true),
            ActivityDef("SWIM_LESSON", "수영 강습", group = "수영", minutes = 60, facility = "pool"),
        ),
        constraints = listOf(
            CountRule(Target(group = "헬스"), 3), CountRule(Target(group = "러닝"), 2), CountRule(Target(group = "수영"), 1, 3),
            CountRule(leg, 2, 2), GapRule(leg, 24), ExcludeRule(leg, Target(activity = "RUN"), 1),
        ),
        priority = listOf(Target(activity = "RUN"), leg, Target(activity = "GYM")),
        fixed = listOf(FixedSession("SWIM_LESSON", DayOfWeek.TUESDAY, t(20), 60, "강습"), FixedSession("SWIM_LESSON", DayOfWeek.SUNDAY, t(10), 60, "강습")),
        facilities = listOf(Facility(id = "pool", name = "수영장 (예시)", open = TimeWindow(t(6), t(22)), closedNthWeekdays = listOf(NthWeekday(DayOfWeek.SUNDAY, listOf(1, 3))))),
        weather = WeatherRules(Severity.FORBID, Severity.AVOID, TempRange(-5, 30)),
    )

    private fun plan(rain: (LocalDate) -> Boolean) = planWeek(
        PlanRequest(rules, week, (0L until 192L).map { week.atStartOfDay().plusHours(it) }.map { WeatherHour(it, rain(it.toLocalDate()), 10.0) }, emptyList(), null, null),
    )
    private fun texts(p: WeekPlan) = p.checks.flatMap { listOf(it.rule, it.detail) } + p.reasons + p.unmet.flatMap { listOf(it.rule, it.reason) }
    private fun onlyEnglish(list: List<String>) {
        list.forEach(::println)
        assertEquals(emptyList(), list.filter { s -> s.any { it in '가'..'힣' } })
    }

    @Test
    fun `영어 - 계획 문장에 한국어 없음`() {
        val dry = plan { false }
        val someRain = plan { it == dry.sessions.first { s -> s.activity == "RUN" }.date }
        val wet = plan { true }
        assertTrue(wet.unmet.isNotEmpty())
        onlyEnglish(texts(dry) + texts(someRain) + texts(wet))
        val w = (0L until 192L).map { week.atStartOfDay().plusHours(it) }.map { WeatherHour(it, true, 10.0) }
        onlyEnglish(sessionChanges(dry.sessions, someRain.sessions, rules, w, "forecast changed").map { it.why })
    }

    @Test
    fun `영어 - 설정 요약과 질문에 한국어 없음`() {
        val s = plan { false }.sessions
        onlyEnglish(
            Summaries.times(rules).flatMap { listOf(it.first, it.second) } + Summaries.fixed(rules) + Summaries.outdoor(rules.weather) + Summaries.rests(rules) +
                Summaries.limits(rules) + s.map(Summaries::headline) + Summaries.partOf(rules, leg) + s.map { RecordMatcher.question(it, s, rules) },
        )
        assertEquals("No running on leg days or the day after", Summaries.rests(rules).single())
        assertTrue(s.map(Summaries::headline).containsAll(listOf("Easy run\nthis evening", "Strength training · Legs\nthis evening")))
    }

    @Test
    fun `언어가 달라도 같은 계획, 저장 이름은 그대로`() {
        val en = plan { false }.sessions
        Locale.setDefault(Locale.KOREA)
        assertEquals(plan { false }.sessions, en)
        assertEquals("헬스", shownName("헬스"))
        assertEquals("Running", storedName("Running")) // 한국어 화면에서 적은 이름은 적은 그대로
        Locale.setDefault(Locale.US)
        assertEquals("Strength training", shownName("헬스"))
        assertEquals("헬스", storedName("strength training"))
        assertEquals("자유수영", storedName("Swimming", "자유수영"))
        assertEquals("수영", storedName("Swimming"))
        assertEquals("Climbing", storedName("Climbing"))
        assertEquals("클라이밍", shownName("클라이밍"))
        assertEquals("GYM", rules.activityForRecord(null, "Strength training"))
    }
}
