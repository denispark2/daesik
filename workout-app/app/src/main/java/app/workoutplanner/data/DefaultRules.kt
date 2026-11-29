package app.workoutplanner.data

import app.workoutplanner.planner.Activity
import app.workoutplanner.planner.ActivityRule
import app.workoutplanner.planner.Category
import app.workoutplanner.planner.DayWindows
import app.workoutplanner.planner.Facility
import app.workoutplanner.planner.FixedSession
import app.workoutplanner.planner.LegRules
import app.workoutplanner.planner.Minimum
import app.workoutplanner.planner.NthWeekday
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.TimeWindow
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.TUESDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalTime

/**
 * 처음 설치했을 때 넣는 **예시** 규칙 (개인 규칙 아님).
 * 실제 규칙은 '내 규칙' 화면에서 바꾸거나 rules.json 으로 가져옴.
 */
object DefaultRules {
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    val rules = Rules(
        availability = listOf(
            DayWindows(
                listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY),
                listOf(TimeWindow(t(19), t(21)), TimeWindow(t(6, 30), t(7, 30))),
            ),
            DayWindows(listOf(SATURDAY, SUNDAY), listOf(TimeWindow(t(9), t(19)))),
        ),
        activities = listOf(
            ActivityRule(Activity.GYM, 80),
            ActivityRule(Activity.RUN, 60, outdoor = true),
            ActivityRule(Activity.FREE_SWIM, 60, facility = "pool"),
            ActivityRule(Activity.SWIM_LESSON, 60, facility = "pool"),
        ),
        minimums = listOf(Minimum(Category.GYM, 4), Minimum(Category.RUN, 2), Minimum(Category.SWIM, 2)),
        legs = LegRules(minPerWeek = 2, maxPerWeek = 2),
        fixed = listOf(
            FixedSession(Activity.SWIM_LESSON, TUESDAY, t(20), 60, "강습"),
            FixedSession(Activity.SWIM_LESSON, THURSDAY, t(20), 60, "강습"),
        ),
        facilities = listOf(
            Facility(
                id = "pool", name = "수영장 (예시)", open = TimeWindow(t(6), t(22)),
                closedTimes = listOf(TimeWindow(t(12), t(13))),
                closedNthWeekdays = listOf(NthWeekday(SUNDAY, listOf(1, 3))),
                startOnTheHour = true,
            ),
        ),
    )
}
