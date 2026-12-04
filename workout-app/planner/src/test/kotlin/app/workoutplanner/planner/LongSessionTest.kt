package app.workoutplanner.planner

import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 12/04 시연에서 찾은 것: 등산(180분)이 예전 "1회 최대 80분"에 잘려 80분으로 들어감 */
class LongSessionTest {
    private fun t(h: Int) = LocalTime.of(h, 0)

    @Test
    fun `등산 180분은 180분 그대로 넣음`() {
        val week = LocalDate.of(2026, 12, 7) // 월요일
        val rules = Rules(
            availability = listOf(DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(19))))),
            activities = listOf(ActivityDef("HIKE", "등산", minutes = 180, outdoor = true)),
            constraints = listOf(CountRule(Target(group = "등산"), 2)),
            priority = listOf(Target(activity = "HIKE")),
            fill = FillRules(extraOrder = listOf("HIKE")),
        )
        // 예전 JSON 처럼 maxMinutes 가 있어도 읽힘 (무시)
        val json = PlanJson.toJson(rules).replace("\"minMinutes\": 30", "\"minMinutes\": 30, \"maxMinutes\": 80")
        assertTrue("maxMinutes" in json)
        val p = planWeek(PlanRequest(PlanJson.rules(json), week))
        val hikes = p.sessions.filter { it.activity == "HIKE" }
        assertEquals(2, hikes.size)
        hikes.forEach { assertEquals(180, it.minutes, "잘림: $it") }
        assertTrue(p.unmet.isEmpty(), "못 지킨 규칙: ${p.unmet}")
    }
}
