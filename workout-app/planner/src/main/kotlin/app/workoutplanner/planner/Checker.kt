package app.workoutplanner.planner

import java.time.LocalDate

/** 완성된 계획을 규칙마다 다시 확인해 확인표를 만듦 (계획기와 별개로 검사). */
internal class Checker(
    private val req: PlanRequest,
    private val logic: RuleLogic,
    private val days: List<LocalDate>,
    /** 기록 + 계획 (주 밖 기록 포함: 하체 다음 날 확인용) */
    private val all: List<PlannedSession>,
    private val unmet: List<UnmetRule>,
    private val skippedFixed: List<Pair<PlannedSession, String>>,
    private val orderKept: Boolean = true,
) {
    private val r = req.rules
    private val week = all.filter { it.date in days }
    private val planned = week.filter { !it.done }

    fun run(): List<RuleCheck> = buildList {
        r.countRules.forEach { add(count(it)) }
        r.gapRules.forEach { add(gapRule(it)) }
        r.excludeRules.forEach { add(exclude(it)) }
        r.order?.let { add(order(it)) }
        add(weather())
        add(fixed())
        add(dayMax())
        add(oncePerDay())
        add(gap())
        add(weekdayDoubles())
        add(availability())
        add(duration())
        add(facilities())
        if (r.offDays.isNotEmpty()) add(offDays())
    }

    private fun check(rule: String, bad: List<String>, okDetail: String) =
        if (bad.isEmpty()) RuleCheck(rule, CheckStatus.OK, okDetail)
        else RuleCheck(rule, CheckStatus.VIOLATED, bad.joinToString(", "))

    private fun countText(list: List<PlannedSession>) =
        tr("${list.size}회", "${list.size}×") + if (list.isEmpty()) "" else " (${list.sortedBy { it.start }.joinToString(listSep) { Reasons.day(it.date) }})"

    /** 주 최소/최대 N회. */
    private fun count(c: CountRule): RuleCheck {
        val name = Reasons.countRule(r, c)
        val list = week.filter { r.matches(c.target, it) }
        return when {
            c.max != null && list.size > c.max -> RuleCheck(name, CheckStatus.VIOLATED, tr("최대 초과: ", "Over maximum: ") + countText(list))
            list.size >= c.min -> RuleCheck(name, CheckStatus.OK, countText(list))
            else -> unmet.firstOrNull { it.rule == name }
                ?.let { RuleCheck(name, CheckStatus.NOT_POSSIBLE, it.reason) }
                ?: RuleCheck(name, CheckStatus.VIOLATED, countText(list))
        }
    }

    /** A 사이 최소 N시간 (지난주 기록 포함). */
    private fun gapRule(g: GapRule): RuleCheck {
        val bad = all.filter { r.matches(g.target, it) }.sortedBy { it.start }.zipWithNext()
            .filter { (a, b) -> b.date in days && RuleLogic.tooClose(a, b, g.hours.toLong()) }
            .map { (a, b) -> "${Reasons.at(a)}→${Reasons.at(b)}" }
        return check(Reasons.gapRule(r, g), bad, tr("지킴", "Met"))
    }

    /** A 한 날(+다음 N일)엔 B 안 함 (지난주 기록 포함). */
    private fun exclude(x: ExcludeRule): RuleCheck {
        val n = x.days.toLong()
        val bad = week.filter { b ->
            r.matches(x.then, b) && all.any { a ->
                a !== b && r.matches(x.first, a) && !(settled(a) && settled(b)) && !(x.everyOtherDay && a.date == b.date) && !a.date.isAfter(b.date) && !a.date.isBefore(b.date.minusDays(n))
            }
        }.map { "${Reasons.at(it)} ${Reasons.what(it)}" }
        return check(Reasons.excludeRule(r, x), bad, tr("지킴", "Met"))
    }

    /** 이미 한 기록·고정 일정은 계획이 정한 게 아님 → 그것끼리 걸린 건 '못 지킴'이 아님 */
    private fun settled(s: PlannedSession) = s.done || s.fixed

    private fun order(o: OrderRule) = RuleCheck(
        Reasons.orderRule(r, o), if (orderKept) CheckStatus.OK else CheckStatus.NOT_POSSIBLE,
        if (orderKept) tr("지킴", "Met") else tr("다른 조건이 먼저라 이번 주는 되는 만큼만 순서대로", "Followed as far as your other rules allow this week"),
    )

    private fun weather(): RuleCheck {
        val bad = mutableListOf<String>()
        val hits = planned.filter { !it.fixed }.associateWith { logic.hits(it.activity, it.start, it.end) }
        hits.forEach { (s, h) -> h.forbidden?.let { bad += "${Reasons.at(s)} $it" } }
        // 피할 시간은 최소 횟수를 못 채울 때만
        for (m in r.minimumRules) {
            val avoided = hits.filter { (s, h) -> r.matches(m.target, s) && h.avoidCount > 0 }.keys
            val others = week.count { r.matches(m.target, it) } - avoided.size
            if (avoided.isNotEmpty() && others >= m.min) {
                avoided.forEach { bad += "${Reasons.at(it)} ${hits.getValue(it).avoid.joinToString(listSep) { a -> a.first }} " + tr("(최소 횟수 이미 채움)", "(weekly minimum already met)") }
            }
        }
        return check(tr("실외 운동 조건: 절대 안 함·기온 범위 지킴, 피할 시간은 최소 횟수용만", "Outdoor conditions (\"Avoid\" times used only to reach weekly minimums)"), bad, tr("지킴", "Met"))
    }

    private fun fixed(): RuleCheck {
        val name = tr("고정 일정 (강습 등)", "Fixed workouts (lessons, classes)")
        val expected = r.fixed.mapNotNull { f -> days.firstOrNull { it.dayOfWeek == f.day && (f.from == null || it >= f.from) }?.let { f to it.atTime(f.start) } }
            .filter { (_, t) -> req.replanFrom == null || t >= req.replanFrom }
        if (expected.isEmpty()) return RuleCheck(name, CheckStatus.OK, tr("없음", "None"))
        val missing = expected.filter { (f, t) -> week.none { it.activity == f.activity && it.date == t.toLocalDate() } }
        val unexplained = missing.filter { (f, t) -> skippedFixed.none { it.first.activity == f.activity && it.first.start == t } }
        return when {
            unexplained.isNotEmpty() -> RuleCheck(name, CheckStatus.VIOLATED,
                unexplained.joinToString(", ") { (f, t) -> Reasons.day(t.toLocalDate()) + tr(" ${f.label} 빠짐", " ${shownName(f.label)} missing") })
            missing.isNotEmpty() -> RuleCheck(name, CheckStatus.NOT_POSSIBLE,
                skippedFixed.joinToString(" / ") { (s, why) -> "${Reasons.day(s.date)} ${s.note?.let(::shownName) ?: Reasons.what(s)}: $why" })
            else -> RuleCheck(name, CheckStatus.OK, tr("${expected.size}회 모두 넣음", "All ${expected.size} scheduled"))
        }
    }

    private fun dayMax(): RuleCheck {
        // 실제로 한 기록만 있는 날은 몇 개든 '못 지킴'이 아님 (12/13 사용자 결정: 조건은 계획 짤 때만)
        val bad = days.filter { d -> week.count { it.date == d } > r.day.maxSessions && week.any { it.date == d && !it.done } }.map { Reasons.day(it) }
        return check(tr("하루 최대 ${r.day.maxSessions}개", "Up to ${plural(r.day.maxSessions, "workout")} per day"), bad, tr("지킴", "Met"))
    }

    /** 같은 운동은 하루 한 번만 (앱 기본). 이미 한 기록·고정 일정끼리 겹친 건 안 셈 */
    private fun oncePerDay(): RuleCheck {
        val bad = week.groupBy { it.date to r.groupOf(it.activity) }.filter { (_, l) -> l.size > 1 && l.any { !settled(it) } }
            .map { (k, l) -> "${Reasons.day(k.first)} ${Reasons.what(l.first())}" }
        return check(tr("같은 운동은 하루 한 번만", "Each workout once a day"), bad, tr("지킴", "Met"))
    }

    private fun gap(): RuleCheck {
        val bad = mutableListOf<String>()
        for (d in days) {
            val list = week.filter { it.date == d }.sortedBy { it.start }
            // 실제로 한 기록끼리는 간격이 짧아도 '못 지킴'이 아님 — 간격은 계획 짤 때만 (12/13 사용자 결정)
            list.zipWithNext().forEach { (a, b) ->
                if (!(a.done && b.done) && b.start.isBefore(a.end.plusMinutes(r.day.minGapMinutes.toLong()))) bad += "${Reasons.at(a)}→${Reasons.at(b)}"
            }
        }
        val h = r.day.minGapMinutes / 60.0
        val hours = if (h % 1.0 == 0.0) "${h.toInt()}" else "$h"
        return check(tr("운동 사이 ${hours}시간 (실제 끝 기준, 기록+${r.recordPaddingMinutes}분)", "At least $hours h between workouts (logged time + ${r.recordPaddingMinutes} min buffer)"), bad, tr("지킴", "Met"))
    }

    private fun weekdayDoubles(): RuleCheck {
        val doubles = days.filter { d -> RuleLogic.isWeekday(d) && week.count { it.date == d } >= 2 }
        val name = tr("평일 하루 2개는 되도록 피함 (많아도 주 ${r.day.weekdayDoubleMaxPerWeek}회)", "Avoid two-workout weekdays (max ${r.day.weekdayDoubleMaxPerWeek} per week)")
        // 기록만으로 넘은 건 '못 지킴'이 아님. 계획 칸이 있는 날이 끼어 넘을 때만
        return if (doubles.size > r.day.weekdayDoubleMaxPerWeek && doubles.any { d -> week.any { it.date == d && !it.done } })
            RuleCheck(name, CheckStatus.VIOLATED, doubles.joinToString(listSep) { Reasons.day(it) })
        else RuleCheck(name, CheckStatus.OK, tr("${doubles.size}회", "${doubles.size}×"))
    }

    private fun availability(): RuleCheck {
        val bad = planned.filter { s ->
            val inBlackout = logic.blackoutAt(s.start, s.end) != null
            val inWindow = s.fixed || logic.windowsFor(s.date).any {
                !s.start.isBefore(s.date.atTime(it.start)) && !s.end.isAfter(s.date.atTime(it.end))
            }
            val tooEarly = req.replanFrom != null && s.start < req.replanFrom && s !in req.keep
            inBlackout || !inWindow || tooEarly
        }.map { "${Reasons.at(it)} ${Reasons.what(it)}" }
        return check(tr("운동 가능 시간대·예외 일정", "Available and blocked times"), bad, tr("지킴", "Met"))
    }

    private fun duration(): RuleCheck {
        val bad = planned.filter { !it.fixed && it.minutes < r.shortest(it.activity) }
            .map { "${Reasons.at(it)} " + tr("${it.minutes}분", "${it.minutes} min") }
        return check(tr("1회 ${r.session.minMinutes}분 이상 (운동마다 정한 시간)", "At least ${r.session.minMinutes} min per workout (or your set duration)"), bad, tr("지킴", "Met"))
    }

    private fun facilities(): RuleCheck {
        val bad = planned.filter { s -> logic.facility(s.activity)?.let { !logic.facilityAllows(it, s.start, s.end) } ?: false }
            .map { "${Reasons.at(it)} ${Reasons.what(it)}" }
        return check(tr("시설 운영시간·휴장·휴식시간", "Facility hours, closures and breaks"), bad, tr("지킴", "Met"))
    }

    /** 못 하는 날엔 계획 안 넣음 (실제로 한 기록은 그대로 인정) */
    private fun offDays(): RuleCheck {
        val bad = planned.filter { logic.offDay(it.activity, it.date) != null }.map { "${Reasons.at(it)} ${Reasons.what(it)}" }
        return check(tr("못 하는 날", "Unavailable days"), bad, tr("지킴", "Met"))
    }
}
