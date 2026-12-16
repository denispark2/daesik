package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** 위젯을 누르면 할 일. START·CHECK 는 버튼만, 위젯의 다른 곳은 앱 열기 (REPLAN 은 어디를 눌러도 '플랜' 탭) */
enum class WidgetAction { OPEN, START, CHECK, REPLAN }

/**
 * 홈 화면 위젯에 보여줄 것 (12/16). 오늘 화면과 같은 기준으로 고름:
 * 하던 운동 → 아직 안 끝난 운동 → 시간은 지났는데 기록이 없는 운동 → 오늘은 끝·쉬는 날.
 */
data class WidgetInfo(
    val label: String,
    val title: String,
    /** 작은 위젯 / 넓은 위젯의 설명 줄 */
    val detail: String,
    val wideDetail: String,
    val button: String,
    val action: WidgetAction,
    /** START·CHECK 할 칸 */
    val session: PlannedSession? = null,
    /** 주 횟수 목표 (부위 목표 빼고, 덜 채운 것부터) */
    val goals: List<GoalLine> = emptyList(),
    /** 이번 주 한 운동 수 (목표가 없을 때 보여줌). null = 이번 주 계획이 아직 없음 */
    val done: Int? = null,
    /** 이때 다시 그림 (오늘 남은 운동이 끝날 때, 없으면 자정) */
    val nextChange: LocalDateTime,
) {
    val need: Int get() = goals.sumOf { it.need }
    /** 목표보다 더 한 것은 안 셈 (앱의 주간 목표 달성률과 같음) */
    val have: Int get() = goals.sumOf { minOf(it.have, it.need) }
    val percent: Int get() = if (need == 0) 0 else (have * 100f / need).roundToInt()

    companion object {
        private val HM = DateTimeFormatter.ofPattern("HH:mm")
        private fun nameOf(s: PlannedSession) = shownName(s.name) + (s.part?.let { " · ${shownName(it)}" } ?: "")

        /**
         * checked = '안 함'으로 정한 칸 열쇠, startedKey = 「운동 시작」을 누른 칸, pendingWeek = 고르는 중인 다시 짠 계획의 주.
         * keyOf = 칸 열쇠 만드는 법 (앱의 PlanOps.key)
         */
        fun of(
            rules: Rules?, plan: WeekPlan?, checked: Set<String>, startedKey: String?, startedAt: LocalDateTime?,
            pendingWeek: LocalDate?, now: LocalDateTime, keyOf: (PlannedSession) -> String,
        ): WidgetInfo {
            val today = now.toLocalDate()
            val midnight = today.plusDays(1).atStartOfDay()
            val week = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val open = tr("앱 열기", "Open app")
            fun simple(label: String, title: String, detail: String) = WidgetInfo(label, title, detail, detail, open, WidgetAction.OPEN, nextChange = midnight)
            if (rules == null) return simple(tr("운동 계획", "Workout Planner"), tr("계획 만들기", "Make your plan"), tr("눌러서 시작해요", "Tap to get started"))
            if (plan == null || plan.weekStart != week) return simple(tr("이번 주", "This week"), tr("새 주 시작!", "A new week begins"), tr("앱을 열면 계획을 짜요", "Open the app to plan it"))

            val goals = rules.minimumRules.filter { it.target.part == null }
                .map { c -> GoalLine(rules.label(c.target), plan.sessions.count { it.done && rules.matches(c.target, it) }, c.min, false) }
                .sortedBy { it.have >= it.need }
            val list = plan.sessions.filter { it.date == today }.sortedBy { it.start }
            val left = list.filter { !it.done && keyOf(it) !in checked }
            val change = left.map { it.end }.filter { it > now }.minOrNull()?.let { minOf(it, midnight) } ?: midnight
            fun info(label: String, title: String, detail: String, wide: String, button: String, action: WidgetAction, s: PlannedSession? = null) =
                WidgetInfo(label, title, detail, wide, button, action, s, goals, plan.sessions.count { it.done }, change)

            fun place(s: PlannedSession) = if (rules.def(s.activity).outdoor) tr("실외", "Outdoor") else tr("실내", "Indoor")
            fun span(s: PlannedSession) = "${s.start.format(HM)}–${s.end.format(HM)}"
            fun short(s: PlannedSession) = tr("오늘 ${s.start.format(HM)} · ${s.minutes}분", "Today ${s.start.format(HM)} · ${s.minutes} min")

            left.firstOrNull { keyOf(it) == startedKey }?.let { s ->
                val since = startedAt?.let { tr("${it.format(HM)}에 시작", "Since ${it.format(HM)}") }
                return info(tr("운동 중", "Working out"), nameOf(s), since ?: span(s), "${since ?: span(s)} · ${place(s)}", open, WidgetAction.OPEN)
            }
            if (pendingWeek == week) {
                val detail = tr("바꿀지 골라 주세요", "Keep or switch?")
                return info(tr("플랜", "Plan"), tr("새 계획이 있어요", "New plan ready"), detail, detail, tr("계획 보기", "See plan"), WidgetAction.REPLAN)
            }
            left.firstOrNull { it.end > now }?.let { s ->
                return info(tr("다음 운동", "Next up"), nameOf(s), short(s), "${span(s)} · ${place(s)}", tr("운동 시작", "Start"), WidgetAction.START, s)
            }
            left.lastOrNull()?.let { s ->
                return info(tr("기록이 아직 없어요", "Not logged yet"), nameOf(s), short(s), "${span(s)} · ${place(s)}", tr("기록 확인", "Check workout"), WidgetAction.CHECK, s)
            }
            val next = plan.sessions.filter { !it.done && it.start > now && keyOf(it) !in checked }.minByOrNull { it.start }
            val after = next?.let {
                val what = "${dayName(it.date.dayOfWeek)} ${it.start.format(HM)} ${nameOf(it)}"
                tr("다음 $what", "Next: $what")
            } ?: tr("이번 주 남은 운동이 없어요", "No workouts left this week")
            val title = when {
                list.isEmpty() -> tr("오늘은 쉬는 날", "Rest day")
                list.all { it.done } -> tr("오늘 운동 완료!", "All done today!")
                else -> tr("오늘은 여기까지", "That's it for today")
            }
            return info(tr("오늘", "Today"), title, after, after, open, WidgetAction.OPEN)
        }
    }
}
