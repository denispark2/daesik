@file:UseSerializers(LocalDateTimeSerializer::class)

package app.workoutplanner.planner

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 짜여진 계획을 한 칸씩 고치기(시간 변경)와, 다시 짠 계획에서 무엇이 왜 바뀌었는지. */

/** 옮길 수 있는 시간. caution = 가능하면 피하려던 조건 (예: "비·눈"), 없으면 null */
data class MoveOption(val session: PlannedSession, val caution: String?)

private fun same(a: PlannedSession, b: PlannedSession) = a.activity == b.activity && a.part == b.part && a.start == b.start

/** 이 운동을 이번 주 안에서 옮길 수 있는 시간 (now 이후, 다른 칸은 그대로 두고 규칙을 안 깨는 것만). 고정 일정·한 운동은 못 옮김. */
fun moveOptions(r: Rules, plan: WeekPlan, s: PlannedSession, weather: List<WeatherHour>, now: LocalDateTime): List<MoveOption> {
    if (s.done || s.fixed) return emptyList()
    val planner = Planner(PlanRequest(r, plan.weekStart, weather, replanFrom = now))
    val logic = RuleLogic(r, weather)
    // 지나간 '못 함' 칸은 실제로 안 한 것이라 간격·횟수에 안 셈
    val others = plan.sessions.filter { !same(it, s) && (it.done || it.end > now) }
    return planner.candidates(s.activity, s.part).map { it.session }
        .filter { it.start != s.start && it.minutes >= s.minutes }
        .filter { planner.violation(it, others, avoidBudget = Int.MAX_VALUE) == null }
        .distinctBy { it.start }.sortedBy { it.start }
        .map { c -> MoveOption(c, logic.hits(c.activity, c.start, c.end).avoid.joinToString(listSep) { it.first }.ifEmpty { null }) }
}

/** 한 칸을 옮긴 계획. 확인표는 날짜가 적힌 횟수 줄만 새로 씀 (moveOptions 로 고른 시간은 다른 규칙을 안 깸). */
fun moveSession(r: Rules, plan: WeekPlan, s: PlannedSession, to: PlannedSession): WeekPlan {
    val sessions = plan.sessions.map { if (same(it, s)) to else it }.sortedBy { it.start }
    return withSessions(r, plan, sessions).copy(reasons = plan.reasons.filter { "${Reasons.at(s)} ${Reasons.what(s)}" !in it })
}

/** 칸만 바꾼 계획 (옮기기·기록 연동·취소). 확인표는 횟수 줄만 새로 씀 */
fun withSessions(r: Rules, plan: WeekPlan, sessions: List<PlannedSession>): WeekPlan {
    val days = (0L..6L).map { plan.weekStart.plusDays(it) }
    val counts = r.countRules.map { Reasons.countRule(r, it) }.toSet()
    val fresh = Checker(PlanRequest(r, plan.weekStart), RuleLogic(r, emptyList()), days, sessions, plan.unmet, emptyList())
        .run().associateBy { it.rule }
    return plan.copy(sessions = sessions, checks = plan.checks.map { if (it.rule in counts) fresh[it.rule] ?: it else it })
}

/** 자동으로 바뀐 칸 하나: 지금 칸(activity·part·start)과 이유. from = 옮기기 전 시작 (null = 새로 넣음) */
@Serializable
data class SessionChange(
    val activity: String, val start: LocalDateTime, val part: String? = null, val from: LocalDateTime? = null, val why: String,
) {
    fun isFor(s: PlannedSession) = activity == s.activity && part == s.part && start == s.start
}

/**
 * 다시 짜기 전·후(남은 칸만)를 비교해 바뀐 칸마다 이유 문장을 만듦.
 * 같은 운동이 빠지고 들어갔으면 '옮김'으로 봄 (부위까지 같은 것 먼저, 가까운 날짜끼리).
 * restDay = '오늘은 쉬기'를 누른 날
 */
fun sessionChanges(
    before: List<PlannedSession>, after: List<PlannedSession>, r: Rules, weather: List<WeatherHour>,
    cause: String, restDay: LocalDate? = null,
): List<SessionChange> {
    val logic = RuleLogic(r, weather)
    val removed = before.filter { b -> after.none { same(it, b) } }.sortedBy { it.start }.toMutableList()
    val added = after.filter { a -> before.none { same(it, a) } }.sortedBy { it.start }
    val pairs = HashMap<PlannedSession, PlannedSession>()
    fun pair(ok: (PlannedSession, PlannedSession) -> Boolean) = added.filter { it !in pairs }.forEach { a ->
        removed.filter { ok(it, a) }.minByOrNull { kotlin.math.abs(java.time.Duration.between(it.start, a.start).toMinutes()) }
            ?.let { pairs[a] = it; removed.remove(it) }
    }
    pair { x, a -> x.activity == a.activity && x.part == a.part }
    pair { x, a -> x.activity == a.activity }
    return added.map { a ->
        val old = pairs[a]
        val why = if (old == null) tr("새로 넣었어요 ($cause).", "Added to your plan ($cause).") else {
            val day = tr("${dayName(old.date.dayOfWeek)}요일", dayName(old.date.dayOfWeek))
            val h = logic.hits(old.activity, old.start, old.end)
            val bad = h.forbidden ?: h.avoid.firstOrNull()?.first
            when {
                old.date == restDay -> tr("${day}에 쉬어서 옮겼어요.", "Moved from your rest day ($day).")
                bad != null -> tr("$day $bad 예보를 피해 옮겼어요.", "Moved to avoid $bad on $day.")
                else -> tr("다시 짜면서 옮겼어요 ($cause).", "Moved to fit your new plan ($cause).")
            }
        }
        SessionChange(a.activity, a.start, a.part, old?.start, why)
    }
}

private val HM = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 직접 넣는 시간(직접 입력·고정 일정)이 같은 날 다른 운동과 '운동 사이' 간격을 안 지키면 그 운동 (12/13 사용자 결정: 직접 넣어도 무조건 간격).
 * 끝 시각은 실제 기록 시간(shownEnd) 기준.
 */
fun tooCloseTo(r: Rules, start: LocalDateTime, minutes: Int, others: List<PlannedSession>): PlannedSession? {
    val end = start.plusMinutes(minutes.toLong())
    val gap = r.day.minGapMinutes.toLong()
    return others.filter { it.date == start.toLocalDate() }.sortedBy { it.start }.firstOrNull { o ->
        if (o.start <= start) start.isBefore(o.shownEnd.plusMinutes(gap)) else o.start.isBefore(end.plusMinutes(gap))
    }
}

/** 고정 일정끼리: 같은 요일에 간격 안 지키는 기존 일정 */
fun fixedTooClose(r: Rules, add: FixedSession, others: List<FixedSession> = r.fixed): FixedSession? {
    val d = LocalDate.of(2000, 1, 3).with(java.time.temporal.TemporalAdjusters.nextOrSame(add.day))
    val list = others.filter { it.day == add.day }
    val hit = tooCloseTo(r, d.atTime(add.start), add.minutes, list.map { r.session(it.activity, d.atTime(it.start), it.minutes) }) ?: return null
    return list.first { d.atTime(it.start) == hit.start }
}
