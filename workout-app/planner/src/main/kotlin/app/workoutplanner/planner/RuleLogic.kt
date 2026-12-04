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

    fun windowsFor(date: LocalDate): List<TimeWindow> =
        rules.availability.firstOrNull { date.dayOfWeek in it.days }?.windows.orEmpty()

    fun blackoutAt(start: LocalDateTime, end: LocalDateTime): Blackout? =
        rules.exceptions.firstOrNull { it.start < end && start < it.end }

    /** 그날 시설이 종일 닫혀 있으면 이유, 아니면 null */
    fun facilityClosure(f: Facility, date: LocalDate): String? {
        f.closures.firstOrNull { date in it }?.let { return "${f.name} ${it.label}" }
        val nth = (date.dayOfMonth - 1) / 7 + 1
        f.closedNthWeekdays.firstOrNull { it.day == date.dayOfWeek && nth in it.nth }?.let {
            return "${f.name} ${it.nth.joinToString("·") { n -> ordinal(n) }}째 ${dayName(it.day)}요일 휴관"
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

    // ---------- 장소·이동 시간 ----------

    fun place(a: String): Place? =
        activityRule(a).place?.let { id -> rules.places.firstOrNull { it.id == id } }

    /** 시간대 시작 위치(origin)에서 장소까지 이동 (분). */
    fun travelFrom(origin: Area?, p: Place?): Int {
        if (p == null || origin == null) return 0
        val commute = if (origin != p.area && origin != Area.OTHER && p.area != Area.OTHER) rules.commuteMinutes else 0
        return commute + p.travelMinutes
    }

    /** 두 운동 장소가 다르면 그 사이 이동 (분). */
    fun travelBetween(a: String, b: String): Int {
        val pa = place(a) ?: return 0
        val pb = place(b) ?: return 0
        if (pa.id == pb.id) return 0
        return travelFrom(pa.area, pb)
    }

    // ---------- 날씨·붐비는 시간: 절대 안 함 / 가능하면 피함 ----------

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
            if (hasPrecip(start, end)) all += Triple("비·눈", w.precipitation, 1.0)
            minTemp(start, end)?.let { t ->
                if (t < w.cold.thresholdC) all += Triple(coldLabel(w.cold.thresholdC), w.cold.severity, w.cold.thresholdC - t)
            }
            maxTemp(start, end)?.let { t ->
                if (t >= w.heat.thresholdC) all += Triple("폭염(${fmt(w.heat.thresholdC)}℃ 이상)", w.heat.severity, t - w.heat.thresholdC + 0.1)
            }
            if (hasDust(start, end)) all += Triple("미세먼지 나쁨", w.dust, 1.0)
        }
        place(a)?.let { p ->
            val d = start.toLocalDate()
            if (p.crowded.any { c -> d.dayOfWeek in c.days && d.atTime(c.start) < end && start < d.atTime(c.end) }) {
                all += Triple("${p.name} 붐비는 시간", Severity.AVOID, 1.0)
            }
        }
        return Hits(
            forbidden = all.firstOrNull { it.second == Severity.FORBID }?.first,
            avoid = all.filter { it.second == Severity.AVOID }.map { it.first to it.third },
        )
    }

    private fun coldLabel(t: Double) = if (t == 0.0) "영하" else "${fmt(t)}℃ 미만"
    private fun fmt(t: Double) = if (t % 1.0 == 0.0) t.toInt().toString() else t.toString()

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
internal fun dayName(d: DayOfWeek) = DAY_NAMES[d.value - 1]
private fun ordinal(n: Int) = when (n) {
    1 -> "첫"; 2 -> "둘"; 3 -> "셋"; 4 -> "넷"; 5 -> "다섯"; else -> "$n"
}
