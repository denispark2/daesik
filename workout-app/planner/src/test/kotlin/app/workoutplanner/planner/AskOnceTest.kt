package app.workoutplanner.planner

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 12/21 사용자 결정: 운동 확인 알림은 하루 한 번, 그날 마지막 운동 뒤에 모아서. 예시 값만 씀 */
class AskOnceTest {
    private val day: LocalDate = LocalDate.of(2026, 12, 21)
    private val rules = Rules(
        activities = listOf(ActivityDef("gym", "헬스"), ActivityDef("run", "러닝")),
        availability = emptyList(),
    )
    private val morning = rules.session("run", day.atTime(8, 0), 60)
    private val evening = rules.session("gym", day.atTime(18, 0), 60)
    private val tomorrow = rules.session("gym", day.plusDays(1).atTime(18, 0), 60)
    private val plan = listOf(morning, evening, tomorrow)

    /** 확인 알람이 울릴 때마다 물은 칸 (빈 것은 안 물음) */
    private fun asked(sessions: List<PlannedSession>, skip: (PlannedSession) -> Boolean = { false }): List<List<PlannedSession>> =
        RecordMatcher.toCheck(sessions).map { RecordMatcher.dueAt(it, rules) }
            .map { at: LocalDateTime -> RecordMatcher.toAsk(sessions, at.toLocalDate(), at, rules, skip) }.filter { it.isNotEmpty() }

    @Test
    fun `하루 두 번 다 안 했으면 마지막 운동 뒤에 한 번만 모아서 물음`() {
        assertEquals(listOf(listOf(morning, evening), listOf(tomorrow)), asked(plan))
        val text = RecordMatcher.question(listOf(morning, evening), plan, rules)
        assertTrue("08:00 러닝" in text && "18:00 헬스" in text, text)
    }

    @Test
    fun `아침 것만 안 했으면 저녁 운동 뒤에 아침 것만 물음`() {
        val done = RecordMatcher.done(evening, evening.start, 60, rules)
        assertEquals(listOf(listOf(morning)), asked(listOf(morning, done)))
    }

    @Test
    fun `다 했거나 이미 답한 칸은 안 물음`() {
        assertTrue(asked(listOf(morning, evening).map { RecordMatcher.done(it, it.start, 60, rules) }).isEmpty())
        assertEquals(listOf(listOf(morning)), asked(listOf(morning, evening)) { it == evening }.distinct())
    }
}
