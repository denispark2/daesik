package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.abs

/** 잠 기록 하나 (Health Connect 수면). minutes = 실제로 잔 시간 (깬 시간 뺌), end = 일어난 시각 */
data class SleepNight(val end: LocalDateTime, val minutes: Int)

/** 어젯밤 잠이 평소보다 적음 → 오늘 쉬기 권유 */
data class SleepAdvice(val lastMinutes: Int, val usualMinutes: Int, val nights: Int) {
    val shortBy: Int get() = usualMinutes - lastMinutes
}

/** 실제 운동 시각이 계획과 자주 다름 → 그 시간에 먼저 넣자고 권유 */
data class TimeAdvice(
    val days: List<DayOfWeek>,
    /** 실제로 주로 시작한 시각 (30분 단위) */
    val usual: LocalTime,
    /** 계획이 주로 잡았던 시각 */
    val planned: LocalTime,
    /** usual 앞뒤 1시간 안에 시작한 횟수 / 본 횟수 */
    val near: Int,
    val total: Int,
) {
    val key: String get() = "time:${days.joinToString(",")}@$usual"
}

/**
 * 삼성헬스(Health Connect) 기록만 보고 하는 조언 (12/14 사용자 결정: 직접 입력·설문 없이).
 * - 잠: 어젯밤이 최근 2주 평균보다 2시간 이상 적으면 오늘 쉬기 권유
 * - 운동 시각: 최근 4주 실제 시작 시각이 계획과 1시간 30분 넘게 어긋나면 그 시간에 먼저 넣자고 권유
 * 고정 일정(수영 강습 등)은 둘 다에서 뺌 (12/14 사용자 결정).
 */
object Condition {
    /** 평소보다 이만큼(분) 덜 자면 권유 (12/14 사용자 결정: 2시간) */
    const val SHORT_SLEEP_MINUTES = 120
    /** 평소 잠을 잴 기간·최소 밤 수 */
    const val SLEEP_DAYS = 14
    const val MIN_NIGHTS = 5
    /** 운동 시각을 볼 기간·최소 횟수, 계획과 이만큼(분) 어긋나야 권유 */
    const val TIME_DAYS = 28
    const val MIN_WORKOUTS = 4
    const val TIME_GAP_MINUTES = 90
    private const val NEAR_MINUTES = 60

    /** 일어난 날짜별로 잔 시간을 더함. 낮잠을 빼려고 03:00~12:59 에 끝난 잠만 셈 */
    fun nights(sleeps: List<SleepNight>): Map<LocalDate, Int> =
        sleeps.filter { it.end.hour in 3..12 && it.minutes > 0 }
            .groupBy { it.end.toLocalDate() }
            .mapValues { (_, l) -> l.sumOf { it.minutes } }

    /** 오늘 아침 일어난 잠이 평소(어제까지 2주, 5밤 이상)보다 2시간 이상 적으면 권유. 기록이 없으면 null */
    fun sleepAdvice(sleeps: List<SleepNight>, today: LocalDate): SleepAdvice? {
        val byDay = nights(sleeps)
        val last = byDay[today] ?: return null
        val before = byDay.filterKeys { it < today && it >= today.minusDays(SLEEP_DAYS.toLong()) }.values
        if (before.size < MIN_NIGHTS) return null
        val usual = before.average().toInt()
        return if (usual - last >= SHORT_SLEEP_MINUTES) SleepAdvice(last, usual, before.size) else null
    }

    /**
     * 최근 4주 실제로 한 운동(삼성헬스·직접 입력 기록이 있는 것, 고정 일정 빼고)의 시작 시각을
     * 운동 가능 시간 묶음(평일·주말 등)별로 봄. 4번 이상, 60% 이상이 한 시각 앞뒤 1시간에 몰려 있고,
     * 그 시각이 계획이 잡았던 시각과 1시간 30분 넘게 다르면 권유. 이미 그 시각을 먼저 쓰게 정했으면 안 함.
     */
    fun timeAdvice(rules: Rules, history: List<PlannedSession>, today: LocalDate, seen: Set<String> = emptySet()): TimeAdvice? {
        val fixedActs = rules.fixed.map { it.activity }.toSet()
        val recent = history.filter {
            it.done && it.record != null && !it.fixed && it.record.slot?.fixed != true && it.activity !in fixedActs &&
                it.date < today && it.date >= today.minusDays(TIME_DAYS.toLong())
        }
        for (group in rules.availability.filter { it.windows.isNotEmpty() }) {
            val mine = recent.filter { rules.dayOf(it.date) in group.days }
            if (mine.size < MIN_WORKOUTS) continue
            val starts = mine.map { it.start.toLocalTime().toSecondOfDay() / 60 }
            val usual = roundHalfHour(median(starts))
            val near = starts.count { abs(it - usual) <= NEAR_MINUTES }
            if (near * 10 < mine.size * 6) continue
            val usualTime = LocalTime.of(usual / 60, usual % 60)
            // 그 시각이 운동 가능 시간 안이어야 계획에 쓸 수 있음
            if (group.windows.none { !usualTime.isBefore(it.start) && usualTime.isBefore(it.end) }) continue
            val already = rules.preferredTimes.firstOrNull { p -> p.days.any { it in group.days } }
            if (already != null && abs(already.time.toSecondOfDay() / 60 - usual) < TIME_GAP_MINUTES) continue
            // 계획이 잡았던 시각: 기록에 남은 원래 칸. 없으면 지금 규칙의 첫 시간대 시작
            val slots = mine.mapNotNull { it.record?.slot?.start?.toLocalTime()?.toSecondOfDay()?.div(60) }
            val planned = if (slots.size * 2 >= mine.size) roundHalfHour(median(slots))
            else already?.time?.toSecondOfDay()?.div(60) ?: (group.windows.first().start.toSecondOfDay() / 60)
            if (abs(planned - usual) < TIME_GAP_MINUTES) continue
            val advice = TimeAdvice(group.days, usualTime, LocalTime.of(planned / 60, planned % 60), near, mine.size)
            if (advice.key in seen) continue
            return advice
        }
        return null
    }

    /** 권유를 받아들임: 그 요일 묶음은 이 시각에 가까운 칸부터 씀 */
    fun applyTime(rules: Rules, a: TimeAdvice): Rules =
        rules.copy(preferredTimes = rules.preferredTimes.filter { p -> p.days.none { it in a.days } } + PreferredTime(a.days, a.usual))

    private fun median(l: List<Int>): Int = l.sorted().let { s -> if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }
    private fun roundHalfHour(m: Int): Int = ((m + 15) / 30 * 30).coerceAtMost(23 * 60 + 30)

    /** "5시간 10분" */
    fun hm(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> tr("${m}분", "${m}m")
            m == 0 -> tr("${h}시간", "${h}h")
            else -> tr("${h}시간 ${m}분", "${h}h ${m}m")
        }
    }
}
