package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 기록 탭 주간 요약: 합계, 지난주 비교, 잘한 점·부족한 점 */
class WeekReportTest {
    private val week = LocalDate.of(2027, 3, 1) // 월요일
    private val rules = Rules(
        availability = listOf(DayWindows(DayOfWeek.entries.toList(), listOf(TimeWindow(LocalTime.of(18, 0), LocalTime.of(22, 0))))),
        activities = listOf(
            ActivityDef("GYM", "헬스", parts = listOf("하체")),
            ActivityDef("RUN", "러닝", outdoor = true),
            ActivityDef("SWIM", "수영"),
        ),
        constraints = listOf(CountRule(Target(group = "헬스"), 2), CountRule(Target(group = "러닝"), 1)),
    )
    private fun at(day: Long, h: Int = 19): LocalDateTime = week.plusDays(day).atTime(h, 0)
    // 계획 칸을 한 것 (원래 칸이 기록에 남음)
    private fun did(a: String, day: Long, min: Int) = rules.session(a, at(day), min, done = true).copy(record = SessionRecord(min, slot = rules.session(a, at(day), 60)))
    private fun plan(a: String, day: Long) = rules.session(a, at(day), 60)
    private fun Rules.extraDone(a: String, day: Long) = RecordMatcher.extra(a, at(day), 30, this)
    private fun kinds(r: WeekReport, k: Feedback.Kind) = r.feedback.filter { it.kind == k }.map { it.text }

    @Test
    fun `다 채운 지난 주는 잘했다, 합계와 요일별 시간`() {
        val s = listOf(did("GYM", 0, 50), did("GYM", 2, 60), did("RUN", 3, 30), did("SWIM", 5, 40))
        val last = listOf(did("GYM", -7, 60))
        val r = WeekReports.build(rules, week, s, last, at(9))
        assertTrue(r.finished)
        assertEquals(Tone.GREAT, r.tone)
        assertEquals(4, r.count)
        assertEquals(180, r.minutes)
        assertEquals(4, r.activeDays)
        assertEquals(listOf(50, 0, 60, 30, 0, 40, 0), r.daily)
        assertEquals(60, r.lastMinutes)
        assertTrue(kinds(r, Feedback.Kind.SHORT).isEmpty())
        assertTrue(kinds(r, Feedback.Kind.GOOD).any { "2시간 더" in it })
        assertEquals("헬스", r.byActivity.first().name)
    }

    @Test
    fun `못 채운 지난 주는 몇 회 부족했는지`() {
        val r = WeekReports.build(rules, week, listOf(did("GYM", 0, 50)), emptyList(), at(8))
        assertEquals(Tone.BEHIND, r.tone)
        assertTrue(kinds(r, Feedback.Kind.SHORT).any { "헬스 2회 중 1회" in it })
        assertTrue(kinds(r, Feedback.Kind.SHORT).any { "러닝 1회 중 0회" in it })
        assertNull(r.lastMinutes)
    }

    @Test
    fun `이번 주 중간 - 남은 계획으로 채우면 남은 것, 못 한 계획은 부족한 점`() {
        val s = listOf(did("GYM", 0, 50), plan("RUN", 1), plan("GYM", 4), plan("RUN", 5))
        val r = WeekReports.build(rules, week, s, emptyList(), at(2, 8))
        // 화요일 러닝을 못 함, 남은 계획으로 헬스·러닝 모두 채울 수 있음
        assertTrue(kinds(r, Feedback.Kind.TODO).any { "헬스 1회 남았어요" in it })
        assertTrue(kinds(r, Feedback.Kind.SHORT).any { "1번을 못 했어요" in it })
        assertEquals(Tone.BEHIND, r.tone)
        val noMiss = WeekReports.build(rules, week, s.filter { it.date != week.plusDays(1) }, emptyList(), at(2, 8))
        assertEquals(Tone.GOOD, noMiss.tone)
    }

    @Test
    fun `남은 계획으로도 모자라면 부족하다고`() {
        val r = WeekReports.build(rules, week, listOf(plan("GYM", 5)), emptyList(), at(4, 8))
        assertTrue(kinds(r, Feedback.Kind.SHORT).any { "헬스 2회 중 0회" in it && "다 해도 1회 모자라요" in it })
        assertTrue(kinds(r, Feedback.Kind.SHORT).any { "러닝 1회 중 0회 · 1회 부족해요" in it })
        assertEquals(Tone.START, r.tone)
    }

    @Test
    fun `기록 없이 계획만 지나갔으면 시작 전이 아니라 뒤처짐, 못 한 운동은 3개까지만 이름`() {
        val s = (0L..4L).map { plan("GYM", it) }
        val r = WeekReports.build(rules, week, s, emptyList(), at(6, 8))
        assertEquals(Tone.BEHIND, r.tone)
        assertTrue(kinds(r, Feedback.Kind.SHORT).any { "5번을 못 했어요" in it && "외 2개" in it })
    }

    @Test
    fun `다른 운동으로 대신한 날도 달성, 잘했다고 인정`() {
        val slot = plan("GYM", 0)
        val swim = did("SWIM", 0, 40).let { it.copy(record = SessionRecord(40, listOf("h"), slot)) }
        val s = listOf(swim, did("RUN", 1, 30), plan("GYM", 3))
        val r = WeekReports.build(rules, week, s, emptyList(), at(2, 8))
        assertEquals(listOf(true, true, null, null, null, null, null), r.dayMet)
        assertTrue(kinds(r, Feedback.Kind.GOOD).any { "헬스 대신 수영" in it && "잘했어요" in it })
        assertTrue(kinds(r, Feedback.Kind.GOOD).any { "2일을 하루도 빠짐없이" in it })
        // 계획 없이 한 운동만 있는 날은 '계획한 날'이 아님
        val extraDay = WeekReports.build(rules, week, s + rules.extraDone("RUN", 2), emptyList(), at(3, 8))
        assertEquals(null, extraDay.dayMet[2])
        // 못 한 날이 있으면 그날은 false, 빠짐없이 칭찬은 없음
        val miss = WeekReports.build(rules, week, s + plan("RUN", 2), emptyList(), at(2, 21))
        assertEquals(false, miss.dayMet[2])
        assertTrue(kinds(miss, Feedback.Kind.GOOD).none { "빠짐없이" in it })
    }

    @Test
    fun `지난주 같은 요일까지와 비교`() {
        // 이번 주 수요일까지 30분, 지난주 수요일까지 120분 (목요일 이후 기록은 비교 안 함)
        val last = listOf(did("GYM", -7, 60), did("GYM", -5, 60), did("RUN", -2, 60))
        val r = WeekReports.build(rules, week, listOf(did("RUN", 0, 30)), last, at(3, 8))
        assertEquals(120, r.lastMinutes)
        assertTrue(kinds(r, Feedback.Kind.SHORT).any { "1시간 30분 덜" in it })
    }
}
