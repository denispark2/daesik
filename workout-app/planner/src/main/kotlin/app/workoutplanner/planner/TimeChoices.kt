package app.workoutplanner.planner

import java.time.LocalTime

/** 첫 질문 "언제 운동할 수 있나요?": 시작·끝 시각을 30분 단위로 직접 고르고, 시간대를 더하거나 뺌. */
object TimeChoices {
    private const val STEP = 30
    private fun at(minutes: Int): LocalTime = LocalTime.of(minutes / 60, minutes % 60)
    private val LocalTime.minutes get() = hour * 60 + minute

    val starts: List<LocalTime> = (0..23 * 60 step STEP).map(::at)
    fun ends(start: LocalTime): List<LocalTime> = (start.minutes + STEP..23 * 60 + STEP step STEP).map(::at)

    /** 시작을 바꿈. 끝이 시작보다 늦지 않게 되면 끝을 1시간 뒤로 */
    fun withStart(w: TimeWindow, start: LocalTime) =
        w.copy(start = start, end = if (w.end > start) w.end else at(minOf(start.minutes + 60, 23 * 60 + STEP)))

    private fun overlap(a: TimeWindow, b: TimeWindow) = a.start < b.end && b.start < a.end
    fun overlaps(list: List<TimeWindow>) = list.withIndex().any { (i, a) -> list.drop(i + 1).any { overlap(a, it) } }

    /** 퇴근 시각부터 21시까지 (퇴근이 늦으면 1시간) */
    fun evening(workEnd: Int) = TimeWindow(at(workEnd * 60), at(maxOf(21, workEnd + 1) * 60))
    val weekend = TimeWindow(at(9 * 60), at(19 * 60))

    /** 평일 「시간 추가」에 먼저 넣어 볼 시간: 퇴근 후 → 출근 전 → 점심 */
    fun weekdayIdeas(workStart: Int, workEnd: Int, commute: Int): List<TimeWindow> {
        val leave = (workStart * 60 - commute) / STEP * STEP
        return listOfNotNull(
            evening(workEnd),
            TimeWindow(at(6 * 60), at(leave)).takeIf { leave > 6 * 60 },
            TimeWindow(at(12 * 60), at(13 * 60)),
        )
    }
    val weekendIdeas = listOf(weekend, TimeWindow(at(20 * 60), at(22 * 60)), TimeWindow(at(6 * 60), at(8 * 60)))

    /** 이미 고른 시간과 안 겹치는 첫 시간대. 예시가 다 겹치면 06시부터 빈 1시간, 그것도 없으면 null */
    fun next(list: List<TimeWindow>, ideas: List<TimeWindow>): TimeWindow? =
        (ideas + (6..22).map { TimeWindow(at(it * 60), at(it * 60 + 60)) }).firstOrNull { c -> list.none { overlap(it, c) } }

    /**
     * 평일 시간대가 시작될 때 있는 곳: 출근 전 = 집, 근무 중·퇴근 직후 = 회사.
     * 퇴근하고 집에 갈 시간이 지난 뒤면 어디 있는지 몰라서 고른 시각 그대로 (이동 시간 안 더함).
     */
    fun weekdayOrigin(w: TimeWindow, workStart: Int, workEnd: Int, commute: Int): Area? = when {
        w.start.minutes < workStart * 60 -> Area.HOME
        w.start.minutes < maxOf(workEnd * 60 + commute, workEnd * 60 + 1) -> Area.WORK
        else -> null
    }
}
