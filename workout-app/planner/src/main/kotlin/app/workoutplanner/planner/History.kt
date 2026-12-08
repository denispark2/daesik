package app.workoutplanner.planner

/**
 * 한 운동 모음(지난주까지)에 이 주 계획의 '함' 칸을 넣음. 같은 주는 통째로 바꿔서 여러 번 불러도 한 번만 셈.
 * 계획은 이번 주 것만 저장되므로 '이번 달' 기록·지난주 보기는 이 모음으로 만듦 (12/08).
 */
fun mergeHistory(history: List<PlannedSession>, plan: WeekPlan?): List<PlannedSession> {
    if (plan == null) return history
    val week = DateRange(plan.weekStart, plan.weekStart.plusDays(6), "")
    return (history.filter { it.date !in week } + plan.sessions.filter { it.done && it.date in week }).sortedBy { it.start }
}
