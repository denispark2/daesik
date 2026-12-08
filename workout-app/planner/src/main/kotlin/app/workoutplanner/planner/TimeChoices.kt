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

    val weekday = TimeWindow(at(18 * 60), at(21 * 60))
    val weekend = TimeWindow(at(9 * 60), at(19 * 60))

    /** 「시간 추가」에 먼저 넣어 볼 시간: 저녁 → 아침 → 점심 */
    val weekdayIdeas = listOf(weekday, TimeWindow(at(6 * 60), at(8 * 60)), TimeWindow(at(12 * 60), at(13 * 60)))
    val weekendIdeas = listOf(weekend, TimeWindow(at(20 * 60), at(22 * 60)), TimeWindow(at(6 * 60), at(8 * 60)))

    /** 이미 고른 시간과 안 겹치는 첫 시간대. 예시가 다 겹치면 06시부터 빈 1시간, 그것도 없으면 null */
    fun next(list: List<TimeWindow>, ideas: List<TimeWindow>): TimeWindow? =
        (ideas + (6..22).map { TimeWindow(at(it * 60), at(it * 60 + 60)) }).firstOrNull { c -> list.none { overlap(it, c) } }
}

/** 실외 운동 기온 범위: 시간처럼 [최저] – [최고]를 1℃ 단위로 고름. */
object TempChoices {
    const val MIN = -20
    const val MAX = 40
    /** 「기온 범위 추가」를 누르면 먼저 보이는 값 */
    val first = TempRange(5, 28)

    val mins: List<Int> = (MIN until MAX).toList()
    fun maxes(min: Int): List<Int> = (min + 1..MAX).toList()

    /** 최저를 바꿈. 최고가 최저보다 높지 않게 되면 최고를 5℃ 위로 */
    fun withMin(r: TempRange, min: Int) = TempRange(min, if (r.max > min) r.max else minOf(min + 5, MAX))
}
