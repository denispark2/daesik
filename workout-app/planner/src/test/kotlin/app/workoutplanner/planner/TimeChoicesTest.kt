package app.workoutplanner.planner

import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimeChoicesTest {
    private fun w(a: String, b: String) = TimeWindow(LocalTime.parse(a), LocalTime.parse(b))

    @Test
    fun `시간 추가는 겹치지 않는 시간부터`() {
        val ideas = TimeChoices.weekdayIdeas
        val list = mutableListOf<TimeWindow>()
        repeat(3) { list += TimeChoices.next(list, ideas)!! }
        assertEquals(listOf(w("18:00", "21:00"), w("06:00", "08:00"), w("12:00", "13:00")), list)
        assertEquals(w("08:00", "09:00"), TimeChoices.next(list, ideas))
        assertFalse(TimeChoices.overlaps(list))
        assertNull(TimeChoices.next(listOf(w("00:00", "23:30")), ideas))
    }

    @Test
    fun `시작을 끝보다 늦게 고르면 끝도 옮김`() {
        assertEquals(w("19:00", "21:00"), TimeChoices.withStart(w("18:00", "21:00"), LocalTime.of(19, 0)))
        assertEquals(w("21:00", "22:00"), TimeChoices.withStart(w("18:00", "21:00"), LocalTime.of(21, 0)))
        assertEquals(w("23:00", "23:30"), TimeChoices.withStart(w("18:00", "21:00"), LocalTime.of(23, 0)))
        assertNull(TimeChoices.startProblem(LocalTime.of(23, 0)))
        assertNotNull(TimeChoices.startProblem(LocalTime.of(23, 30)))
        assertNull(TimeChoices.endProblem(LocalTime.of(18, 0), LocalTime.of(18, 30)))
        assertNotNull(TimeChoices.endProblem(LocalTime.of(18, 0), LocalTime.of(18, 0)))
        assertTrue(TimeChoices.overlaps(listOf(w("18:00", "21:00"), w("20:30", "22:00"))))
        assertFalse(TimeChoices.overlaps(listOf(w("18:00", "20:00"), w("20:00", "22:00"))))
    }
}
