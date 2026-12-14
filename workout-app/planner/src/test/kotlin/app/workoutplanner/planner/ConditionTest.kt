package app.workoutplanner.planner

import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 잠 부족 → 쉬기 권유, 실제 운동 시각 → 계획 시각 맞추기 (12/14). 예시 값만 씀 */
class ConditionTest {
    private val today = LocalDate.of(2027, 3, 15) // 월요일
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private fun night(daysAgo: Long, minutes: Int, endHour: Int = 7) = SleepNight(today.minusDays(daysAgo).atTime(endHour, 0), minutes)

    // ---------- 잠 ----------

    @Test
    fun `평소보다 1시간 30분 이상 덜 자면 권유`() {
        val sleeps = (1L..10L).map { night(it, 420) } + night(0, 300)
        val a = assertNotNull(Condition.sleepAdvice(sleeps, today))
        assertEquals(300, a.lastMinutes)
        assertEquals(420, a.usualMinutes)
        assertEquals(120, a.shortBy)
    }

    @Test
    fun `1시간 30분보다 덜 모자라면 권유 안 함`() {
        val sleeps = (1L..10L).map { night(it, 420) } + night(0, 340)
        assertNull(Condition.sleepAdvice(sleeps, today))
    }

    @Test
    fun `오늘 아침 기록이 없으면 (워치 안 차고 잠) 권유 안 함`() {
        val sleeps = (1L..10L).map { night(it, 420) }
        assertNull(Condition.sleepAdvice(sleeps, today))
    }

    @Test
    fun `평소를 잴 밤이 5밤보다 적으면 권유 안 함`() {
        val sleeps = (1L..4L).map { night(it, 420) } + night(0, 200)
        assertNull(Condition.sleepAdvice(sleeps, today))
    }

    @Test
    fun `낮잠은 안 세고 새벽에 깼다 다시 잔 것은 더함`() {
        val sleeps = (1L..7L).map { night(it, 420) } +
            listOf(night(0, 150, endHour = 4), night(0, 150, endHour = 8), night(0, 60, endHour = 15))
        // 150 + 150 = 300 (낮잠 60분 빼고)
        assertEquals(300, Condition.nights(sleeps)[today])
        assertEquals(120, assertNotNull(Condition.sleepAdvice(sleeps, today)).shortBy)
    }

    // ---------- 운동 시각 ----------

    private val weekdays = listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)
    private val rules = Rules(
        availability = listOf(
            DayWindows(weekdays, listOf(TimeWindow(t(6, 30), t(8, 30)), TimeWindow(t(18), t(22)))),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(19)))),
        ),
        activities = listOf(
            ActivityDef("GYM", "헬스", minutes = 60),
            ActivityDef("SWIM_LESSON", "수영 강습", group = "수영", minutes = 60),
        ),
        fixed = listOf(FixedSession("SWIM_LESSON", WEDNESDAY, t(19), 60, "강습")),
    )

    /** 계획은 아침 7시였는데 실제로는 저녁에 한 헬스 */
    private fun did(daysAgo: Long, h: Int, m: Int = 0, plannedH: Int = 7, activity: String = "GYM", fixed: Boolean = false): PlannedSession {
        val date = today.minusDays(daysAgo)
        val slot = PlannedSession(activity, date.atTime(plannedH, 0), 60, fixed = fixed)
        return PlannedSession(activity, date.atTime(h, m), 60, done = true, fixed = fixed, record = SessionRecord(45, listOf("h$daysAgo"), slot))
    }

    // 최근 평일 (today = 월요일 → 3일 전 금요일부터)
    private val weekdayAgo = (1L..20L).filter { today.minusDays(it).dayOfWeek in weekdays }

    @Test
    fun `실제로 저녁에 자주 하면 그 시각을 권유`() {
        val history = weekdayAgo.take(5).map { did(it, 19, if (it % 2 == 0L) 0 else 30) }
        val a = assertNotNull(Condition.timeAdvice(rules, history, today))
        assertEquals(weekdays, a.days)
        assertTrue(a.usual == t(19) || a.usual == t(19, 30))
        assertEquals(t(7), a.planned)
        assertEquals(5, a.total)
    }

    @Test
    fun `고정 일정(수영 강습)은 안 셈`() {
        val history = weekdayAgo.take(3).map { did(it, 19) } +
            listOf(did(5, 19, activity = "SWIM_LESSON", plannedH = 19, fixed = true), did(12, 19, activity = "SWIM_LESSON", plannedH = 19, fixed = true))
        // 강습 2번을 빼면 3번뿐 → 4번이 안 돼서 권유 안 함
        assertNull(Condition.timeAdvice(rules, history, today))
    }

    @Test
    fun `계획과 비슷한 시각에 했으면 권유 안 함`() {
        val history = weekdayAgo.take(5).map { did(it, 7, 30) }
        assertNull(Condition.timeAdvice(rules, history, today))
    }

    @Test
    fun `시각이 흩어져 있으면 권유 안 함`() {
        val hours = listOf(7, 12, 19, 21, 15)
        val history = weekdayAgo.take(5).mapIndexed { i, d -> did(d, hours[i]) }
        assertNull(Condition.timeAdvice(rules, history, today))
    }

    @Test
    fun `이미 받아들였거나 괜찮다고 한 권유는 다시 안 함`() {
        val history = weekdayAgo.take(5).map { did(it, 19) }
        val a = assertNotNull(Condition.timeAdvice(rules, history, today))
        assertNull(Condition.timeAdvice(Condition.applyTime(rules, a), history, today))
        assertNull(Condition.timeAdvice(rules, history, today, seen = setOf(a.key)))
    }

    @Test
    fun `받아들이면 계획이 그 시각에 가까운 칸부터 잡힘`() {
        val base = rules.copy(constraints = listOf(CountRule(Target(activity = "GYM"), 1)), priority = listOf(Target(activity = "GYM")))
        val week = LocalDate.of(2027, 3, 22)
        val before = planWeek(PlanRequest(base, week)).sessions.first { it.activity == "GYM" }
        assertEquals(t(6, 30), before.start.toLocalTime())
        val after = planWeek(PlanRequest(base.copy(preferredTimes = listOf(PreferredTime(weekdays, t(19)))), week)).sessions.first { it.activity == "GYM" }
        assertEquals(t(19), after.start.toLocalTime())
    }
}
