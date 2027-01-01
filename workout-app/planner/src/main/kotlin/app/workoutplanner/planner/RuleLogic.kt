package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

internal typealias Span = Pair<LocalDateTime, LocalDateTime>

/** 규칙 해석 (계획기와 확인표가 같이 씀). */
internal class RuleLogic(val rules: Rules, weatherList: List<WeatherHour>) {
    private val weather = weatherList.associateBy { it.time.truncatedTo(ChronoUnit.HOURS) }

    fun activityRule(a: String): ActivityDef = rules.def(a)

    fun facility(a: String): Facility? =
        activityRule(a).facility?.let { id -> rules.facilities.firstOrNull { it.id == id } }

    fun isOutdoor(a: String) = activityRule(a).outdoor

    private val dayCache = HashMap<LocalDate, DayOfWeek>()

    /** 이 날을 무슨 요일로 볼지 (평일 공휴일 = 일요일이나 토요일) */
    private fun dayOf(date: LocalDate): DayOfWeek = dayCache.getOrPut(date) { rules.dayOf(date) }

    /** 하루 2개를 되도록 피하는 평일인지. 주말처럼 쓰는 공휴일은 아님 */
    fun weekday(date: LocalDate) = dayOf(date).let { it != DayOfWeek.SATURDAY && it != DayOfWeek.SUNDAY }

    fun windowsFor(date: LocalDate): List<TimeWindow> =
        rules.availability.firstOrNull { dayOf(date) in it.days }?.windows.orEmpty()

    /** 이 날 먼저 쓸 시각 (실제 운동 시각에 맞춤). 없으면 null */
    fun preferredFor(date: LocalDate): java.time.LocalTime? =
        rules.preferredTimes.firstOrNull { dayOf(date) in it.days }?.time

    fun blackoutAt(start: LocalDateTime, end: LocalDateTime): Blackout? =
        rules.exceptions.firstOrNull { it.start < end && start < it.end }

    /** 그날 이 운동을 못 하면 이유 ("헬스 못 하는 날 (매월 둘째·넷째 일요일)"), 아니면 null */
    fun offDay(a: String, date: LocalDate): String? =
        rules.offDays.firstOrNull { o -> o.on(date) && (o.target == null || rules.matches(o.target, a, null)) }
            ?.let { tr("${rules.offWhat(it)} 못 하는 날 (${offWhen(it)})", "${rules.offWhat(it)} unavailable (${offWhen(it)})") }

    /** 그날 시설이 종일 닫혀 있으면 이유, 아니면 null */
    fun facilityClosure(f: Facility, date: LocalDate): String? {
        f.closures.firstOrNull { date in it }?.let { return "${shownName(f.name)} ${it.label}" }
        val nth = (date.dayOfMonth - 1) / 7 + 1
        f.closedNthWeekdays.firstOrNull { it.day == date.dayOfWeek && nth in it.nth }?.let {
            val nths = it.nth.joinToString(listSep) { n -> ordinal(n) }
            return tr("${f.name} ${nths}째 ${dayName(it.day)}요일 휴관", "${shownName(f.name)} closed ($nths ${dayName(it.day)} of the month)")
        }
        return null
    }

    fun facilityAllows(f: Facility, start: LocalDateTime, end: LocalDateTime): Boolean {
        val date = start.toLocalDate()
        if (facilityClosure(f, date) != null) return false
        if (start < date.atTime(f.open.start) || end > date.atTime(f.open.end)) return false
        if (f.closedTimes.any { date.atTime(it.start) < end && start < date.atTime(it.end) }) return false
        if (f.startOnTheHour && start.minute != 0) return false
        return true
    }

    private fun hours(start: LocalDateTime, end: LocalDateTime): List<LocalDateTime> {
        val out = mutableListOf<LocalDateTime>()
        var h = start.truncatedTo(ChronoUnit.HOURS)
        while (h < end) {
            out += h
            h = h.plusHours(1)
        }
        return out
    }

    fun hasPrecip(start: LocalDateTime, end: LocalDateTime) =
        hours(start, end).any { weather[it]?.precipitation == true }

    fun minTemp(start: LocalDateTime, end: LocalDateTime): Double? =
        hours(start, end).mapNotNull { weather[it]?.tempC }.minOrNull()

    fun maxTemp(start: LocalDateTime, end: LocalDateTime): Double? =
        hours(start, end).mapNotNull { weather[it]?.tempC }.maxOrNull()

    fun hasDust(start: LocalDateTime, end: LocalDateTime) =
        hours(start, end).any { weather[it]?.dustBad == true }

    // ---------- 실외 운동 조건: 절대 안 함 / 가능하면 피함 ----------

    /** 이 칸이 걸리는 조건. forbidden = 절대 안 함 조건 이름, avoid = 가능하면 피함 조건(이름, 나쁜 정도). */
    data class Hits(val forbidden: String?, val avoid: List<Pair<String, Double>>) {
        val avoidCount get() = avoid.size
        val badness get() = avoid.sumOf { it.second }
    }

    // 같은 칸을 탐색 중 수없이 다시 보므로 기억해 둠 (12/04: 계획 짜기 느림)
    private val hitsCache = HashMap<Triple<String, LocalDateTime, LocalDateTime>, Hits>()

    fun hits(a: String, start: LocalDateTime, end: LocalDateTime): Hits =
        hitsCache.getOrPut(Triple(a, start, end)) { computeHits(a, start, end) }

    private fun computeHits(a: String, start: LocalDateTime, end: LocalDateTime): Hits {
        val all = mutableListOf<Triple<String, Severity, Double>>()
        if (isOutdoor(a)) {
            val w = rules.weather
            if (hasPrecip(start, end)) all += Triple(tr("비·눈", "rain/snow"), w.precipitation, 1.0)
            if (hasDust(start, end)) all += Triple(tr("미세먼지 나쁨", "poor air quality"), w.dust, 1.0)
            w.temp?.let { r ->
                minTemp(start, end)?.let { if (it < r.min) all += Triple(tr("${r.min}℃ 미만", "below ${r.min}℃"), Severity.FORBID, r.min - it) }
                maxTemp(start, end)?.let { if (it > r.max) all += Triple(tr("${r.max}℃ 초과", "above ${r.max}℃"), Severity.FORBID, it - r.max) }
            }
        }
        return Hits(
            forbidden = all.firstOrNull { it.second == Severity.FORBID }?.first,
            avoid = all.filter { it.second == Severity.AVOID }.map { it.first to it.third },
        )
    }

    fun weatherMissing(start: LocalDateTime, end: LocalDateTime) =
        hours(start, end).any { weather[it] == null }

    companion object {
        /** 두 운동 사이(앞 운동의 끝 ~ 뒤 운동 시작)가 hours 시간 미만인지 */
        fun tooClose(a: PlannedSession, b: PlannedSession, hours: Long): Boolean {
            val (first, second) = if (a.start <= b.start) a to b else b to a
            return second.start.isBefore(first.end.plusHours(hours))
        }

        /** "A 한 날(+다음 days일)엔 B 안 함"을 s 가 깨는지 (s 가 A 든 B 든). */
        fun excluded(r: Rules, x: ExcludeRule, s: PlannedSession, others: List<PlannedSession>): Boolean {
            val n = x.days.toLong()
            // 격일: 같은 날 하는 다른 운동은 막지 않음
            if (x.everyOtherDay) return others.any { it !== s && it.date != s.date && !it.date.isBefore(s.date.minusDays(n)) && !it.date.isAfter(s.date.plusDays(n)) }
            if (r.matches(x.first, s) &&
                others.any { it !== s && r.matches(x.then, it) && !it.date.isBefore(s.date) && !it.date.isAfter(s.date.plusDays(n)) }
            ) return true
            return r.matches(x.then, s) &&
                others.any { it !== s && r.matches(x.first, it) && !it.date.isAfter(s.date) && !it.date.isBefore(s.date.minusDays(n)) }
        }

        fun isWeekday(d: LocalDate) = d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY

        fun subtract(segs: List<Span>, cut: Span): List<Span> = segs.flatMap { (s, e) ->
            if (cut.second <= s || cut.first >= e) listOf(s to e)
            else listOfNotNull(
                (s to cut.first).takeIf { cut.first > s },
                (cut.second to e).takeIf { cut.second < e },
            )
        }

        fun intersect(segs: List<Span>, keep: Span): List<Span> = segs.mapNotNull { (s, e) ->
            val a = maxOf(s, keep.first)
            val b = minOf(e, keep.second)
            if (a < b) a to b else null
        }
    }
}

private val DAY_NAMES = arrayOf("월", "화", "수", "목", "금", "토", "일")
private val DAY_NAMES_EN = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
/** "월" / "Mon" */
fun dayName(d: DayOfWeek): String = tr(DAY_NAMES[d.value - 1], DAY_NAMES_EN[d.value - 1])
/** 평일 공휴일에 대신 볼 요일: 운동할 시간이 있는 일요일, 없으면 토요일. 안 쓰거나 둘 다 시간이 없으면 null */
fun Rules.holidayDay(): DayOfWeek? = if (!holidayAsWeekend) null
else listOf(DayOfWeek.SUNDAY, DayOfWeek.SATURDAY).firstOrNull { d -> availability.firstOrNull { d in it.days }?.windows?.isNotEmpty() == true }

fun Rules.dayOf(date: LocalDate): DayOfWeek =
    (if (RuleLogic.isWeekday(date) && Holidays.on(date)) holidayDay() else null) ?: date.dayOfWeek

/** 못 하는 날의 운동: "헬스" / "모든 운동" */
fun Rules.offWhat(o: OffDay): String = o.target?.let { label(it) } ?: tr("모든 운동", "All workouts")

/** 못 하는 날의 날짜: "매월 둘째·넷째 일요일", "매주 화요일", "12월 20일 ~ 12월 22일", "공휴일" */
fun offWhen(o: OffDay): String {
    if (o.holiday) return tr("공휴일", "public holidays")
    val from = o.from
    if (from != null) {
        val to = o.to
        return if (to == null || to == from) monthDay(from) else "${monthDay(from)} ~ ${monthDay(to)}"
    }
    val d = o.day ?: return ""
    if (o.nth.isEmpty()) return tr("매주 ${dayName(d)}요일", "every ${dayName(d)}")
    val nths = o.nth.sorted()
    return tr("매월 ${nths.joinToString("·") { ordinal(it) + "째" }} ${dayName(d)}요일", "${nths.joinToString(", ") { ordinal(it) }} ${dayName(d)} of the month")
}

private fun ordinal(n: Int) = if (!isKorean) when (n) { 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "${n}th" } else when (n) {
    1 -> "첫"; 2 -> "둘"; 3 -> "셋"; 4 -> "넷"; 5 -> "다섯"; else -> "$n"
}
