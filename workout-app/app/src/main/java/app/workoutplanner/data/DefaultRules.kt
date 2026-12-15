package app.workoutplanner.data

import app.workoutplanner.planner.AlternateRule
import app.workoutplanner.planner.CountRule
import app.workoutplanner.planner.DayWindows
import app.workoutplanner.planner.ExcludeRule
import app.workoutplanner.planner.Facility
import app.workoutplanner.planner.FillRules
import app.workoutplanner.planner.FixedSession
import app.workoutplanner.planner.GapRule
import app.workoutplanner.planner.Migration
import app.workoutplanner.planner.NthWeekday
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Target
import app.workoutplanner.planner.TimeWindow
import app.workoutplanner.planner.simplified
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalTime

/**
 * 처음 설치했을 때 넣는 **예시** 규칙 (개인 규칙 아님). 규칙이 없을 때 대신 쓰는 값.
 * 실제 규칙은 첫 실행 질문·'내 규칙' 화면에서 만들거나 rules.json 으로 가져옴.
 */
object DefaultRules {
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private val leg = Target(activity = "GYM", part = Migration.LEG)

    val rules = Rules(
        availability = listOf(
            DayWindows(
                listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY),
                listOf(TimeWindow(t(19), t(21)), TimeWindow(t(6, 30), t(7, 30))),
            ),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(19)))),
        ),
        activities = Catalog.presets.plus(Catalog.all).distinctBy { it.id }.filter { it.id in setOf("GYM", "RUN", "FREE_SWIM", "SWIM_LESSON", "HIKE") }
            .map { if (it.group == "수영") it.copy(facility = "pool") else it },
        constraints = listOf(
            CountRule(Target(group = "헬스"), 5),
            CountRule(Target(group = "러닝"), 1),
            CountRule(Target(group = "수영"), 2),
            CountRule(leg, 1, 1),
            AlternateRule("GYM", Catalog.UPPER),
            GapRule(leg, 24),
            ExcludeRule(leg, Target(activity = "RUN"), 1),
        ),
        priority = listOf(Target(activity = "RUN"), leg, Target(activity = "GYM")),
        fill = FillRules(extraOrder = listOf("RUN", "GYM", "FREE_SWIM")), // 야외 → 실내 (12/03)
        fixed = listOf(
            FixedSession("SWIM_LESSON", WEDNESDAY, t(19), 60, "강습"),
            FixedSession("SWIM_LESSON", FRIDAY, t(19), 60, "강습"),
        ),
        facilities = listOf(
            Facility(
                id = "pool", name = "수영장 (예시)", open = TimeWindow(t(6), t(22)),
                closedTimes = listOf(TimeWindow(t(12), t(13))),
                closedNthWeekdays = listOf(NthWeekday(SUNDAY, listOf(1, 3))),
                startOnTheHour = true,
            ),
        ),
    ).simplified()
}
