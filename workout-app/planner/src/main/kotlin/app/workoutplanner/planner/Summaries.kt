package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalTime

/** 설정·오늘 화면에 보여줄 짧은 문장 (규칙 데이터 → 읽기 쉬운 말). */
object Summaries {
    /** "평일", "주말", "매일", "월·수" */
    fun days(d: List<DayOfWeek>): String {
        val s = d.toSet()
        val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        return when (s) {
            DayOfWeek.entries.toSet() -> tr("매일", "Every day")
            DayOfWeek.entries.toSet() - weekend -> tr("평일", "Weekdays")
            weekend -> tr("주말", "Weekends")
            else -> s.sorted().joinToString(listSep) { dayName(it) }
        }
    }

    /** [("평일", "18:00 – 21:00"), ("주말·공휴일", "09:00 – 19:00")] */
    fun times(r: Rules): List<Pair<String, String>> = r.availability.filter { it.windows.isNotEmpty() }
        .map { a ->
            val usual = r.preferredTimes.firstOrNull { p -> p.days.any { it in a.days } }?.let { tr(" · 주로 ${it.time}", " · usually ${it.time}") }.orEmpty()
            val name = days(a.days).let { if (a.days.size < 7 && r.holidayDay() in a.days) tr("$it·공휴일", "$it & holidays") else it }
            name to a.windows.sortedBy { it.start }.joinToString(", ") { "${it.start} – ${it.end}" } + usual
        }

    /** "화·목 20:00 수영 강습" */
    fun fixed(r: Rules): String = r.fixed.groupBy { Triple(it.activity, it.label, it.start) }
        .map { (k, list) -> "${days(list.map { it.day })} ${k.third} ${shownName(k.second)}" }
        .joinToString(" · ").ifEmpty { tr("등록된 일정이 없어요", "Nothing added yet") }

    /** "헬스 · 매월 둘째·넷째 일요일" 한 줄씩 */
    fun offDays(r: Rules): List<String> = r.offDays.map { "${r.offWhat(it)} · ${offWhen(it)}" }

    /** 실외 운동 조건, 고른 것만: "비·눈 절대 안 함 · 기온 5 – 28℃" */
    fun outdoor(w: WeatherRules): String = listOfNotNull(
        tr("비·눈 ${w.precipitation.label}", "Rain/snow: ${w.precipitation.label}").takeIf { w.precipitation != Severity.IGNORE },
        tr("미세먼지 ${w.dust.label}", "Poor air quality: ${w.dust.label}").takeIf { w.dust != Severity.IGNORE },
        w.temp?.let { tr("기온 ${it.min} – ${it.max}℃", "${it.min} – ${it.max}℃") },
    ).joinToString(" · ").ifEmpty { tr("정한 조건이 없어요", "No limits set") }

    /** 운동 목표 칸에서 고치는 규칙(묶음 주 최소 횟수만 있는 것)인지. 나머지는 회복·배치 조건 */
    fun isGoal(c: Constraint) = c is CountRule && c.max == null && c.target.group != null && c.target.activity == null && c.target.part == null

    /** 부위 이름이 있으면 부위만: "하체" */
    private fun Rules.short(t: Target) = t.part?.let(::shownName) ?: label(t)

    /** 부위 목표: "헬스 중 하체" */
    fun partOf(r: Rules, t: Target): String = r.label(t.copy(part = null)).let { tr("$it 중 ${t.part}", "$it · ${shownName(t.part.orEmpty())}") }

    /** "하체 운동 당일과 다음 날은 러닝 쉬기" */
    fun rests(r: Rules): List<String> = r.excludeRules.map { x ->
        Reasons.sameRest(r, x, r.short(x.first))?.let { return@map it }
        val until = when (x.days) {
            0 -> "당일은"
            1 -> "당일과 다음 날은"
            else -> "당일부터 ${x.days}일 뒤까지는"
        }
        tr("${r.short(x.first)} 운동 $until ${r.short(x.then)} 쉬기", Reasons.restEn(r, x))
    }

    /** 나머지 조건, 한 줄에 두 개씩: "하루 최대 2개 · 운동 사이 3시간". 부위 주 횟수는 운동 목표에 보여서 뺌 */
    fun limits(r: Rules): List<String> = buildList {
        r.gapRules.forEach { add(tr("${r.short(it.target)} 간격 ${it.hours}시간 이상", "${r.short(it.target)}: ${it.hours}+ h apart")) }
        r.countRules.filter { !isGoal(it) && (it.target.part == null || it.min == 0) }.forEach { add(Reasons.countRule(r, it)) }
        add(tr("하루 최대 ${r.day.maxSessions}개", "Up to ${plural(r.day.maxSessions, "workout")} per day"))
        add(tr("운동 사이 ${hoursText(r.day.minGapMinutes)}", "${hoursText(r.day.minGapMinutes)}+ apart"))
        add(tr("평일은 되도록 하루 1개", "One workout on weekdays when possible"))
    }.chunked(2).map { it.joinToString(" · ") }

    private fun hoursText(min: Int): String = listOfNotNull(
        (min / 60).takeIf { it > 0 }?.let { tr("${it}시간", "$it h") }, (min % 60).takeIf { it > 0 || min == 0 }?.let { tr("${it}분", "$it min") },
    ).joinToString(" ")

    /** 순서·쉬기·목표가 아니라 화면에서 고칠 곳이 없는 예전 규칙 (예: 주 최대 몇 회). 지우기만 함 */
    fun isOld(c: Constraint) = !isGoal(c) && c !is OrderRule && c !is ExcludeRule && !(c is CountRule && c.target.part != null && c.min > 0)

    /** 오늘 화면 큰 제목: "저녁엔 가볍게 / 러닝". 1시간이 넘거나 부위를 정한 운동(하체)에는 '가볍게'를 안 붙임 */
    fun headline(s: PlannedSession): String {
        val light = s.minutes <= 60 && s.part == null
        val time = partOfDay(s.start.toLocalTime())
        if (!isKorean) {
            val name = EASY[s.name]?.takeIf { light } ?: (shownName(s.name) + s.part?.let { " · ${shownName(it)}" }.orEmpty())
            return "$name\n" + if (time == "lunchtime") "at lunchtime" else "this $time"
        }
        val first = if (light) "${time}엔 가볍게" else "${time}엔"
        return "$first\n${shownName(s.name)}${s.part?.let { " · ${shownName(it)}" }.orEmpty()}"
    }

    /** 영어 큰 제목: "Easy run / this evening". 여기 없는 운동은 이름만 ("Climbing / this evening") */
    private val EASY = mapOf(
        "헬스" to "Easy strength session", "러닝" to "Easy run", "수영" to "Easy swim", "자유수영" to "Easy swim", "요가" to "Easy yoga session",
        "필라테스" to "Easy Pilates session", "자전거" to "Easy bike ride", "등산" to "Easy hike",
        "일립티컬" to "Easy elliptical session", "로잉머신" to "Easy row",
    )

    private fun partOfDay(t: LocalTime): String = when {
        t.hour < 9 -> tr("아침", "morning")
        t.hour < 12 -> tr("오전", "morning")
        t.hour < 14 -> tr("점심", "lunchtime")
        t.hour < 17 -> tr("오후", "afternoon")
        else -> tr("저녁", "evening")
    }
}
