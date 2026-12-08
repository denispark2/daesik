package app.workoutplanner.planner

import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimeChoicesTest {
    private fun w(a: String, b: String) = TimeWindow(LocalTime.parse(a), LocalTime.parse(b))

    @Test
    fun `시간 추가는 겹치지 않는 시간부터`() {
        val ideas = TimeChoices.weekdayIdeas(9, 18, 45)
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
        TimeChoices.starts.forEach { assertTrue(TimeChoices.ends(it).isNotEmpty()) }
        assertTrue(TimeChoices.overlaps(listOf(w("18:00", "21:00"), w("20:30", "22:00"))))
        assertFalse(TimeChoices.overlaps(listOf(w("18:00", "20:00"), w("20:00", "22:00"))))
    }

    @Test
    fun `시작 시각으로 어디서 출발하는지 정함`() {
        fun at(s: String) = TimeChoices.weekdayOrigin(w(s, "23:30"), 9, 18, 30)
        assertEquals(Area.HOME, at("06:00"))
        assertEquals(Area.WORK, at("12:00"))
        assertEquals(Area.WORK, at("18:00"))
        assertNull(at("19:00"))
    }
}
