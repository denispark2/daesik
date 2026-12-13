package app.workoutplanner.planner

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * 기록 탭 주간 요약 (12/13 사용자 요청: 삼성헬스처럼 한 주를 정리하고, 잘했으면 잘했다·부족하면 부족하다고 알려주기).
 * 한 운동만 셈 ('함' 칸). 목표는 규칙의 주 최소 횟수.
 */
data class WeekReport(
    val weekStart: LocalDate,
    /** 그 주가 다 지났는지 (지난주 이전) */
    val finished: Boolean,
    val count: Int,
    val minutes: Int,
    /** 운동한 날 수 */
    val activeDays: Int,
    /** 월~일 운동 시간(분) */
    val daily: List<Int>,
    /** 월~일 그날 계획을 다 했는지: true = 달성, false = 지난 날인데 못 채움, null = 계획 없음·아직 진행 중 */
    val dayMet: List<Boolean?>,
    /** 지난주 같은 기간(이번 주는 오늘 요일까지)에 한 시간. 지난주 기록이 없으면 null */
    val lastMinutes: Int?,
    val goals: List<GoalLine>,
    val byActivity: List<ActivityLine>,
    val tone: Tone,
    val headline: String,
    val feedback: List<Feedback>,
)

data class GoalLine(val label: String, val have: Int, val need: Int, val isPart: Boolean) {
    val met get() = have >= need
}

data class ActivityLine(val activity: String, val name: String, val count: Int, val minutes: Int)

data class Feedback(val kind: Kind, val text: String) {
    /** GOOD = 잘한 점, TODO = 남은 것 (계획대로 하면 채움), SHORT = 부족한 점 */
    enum class Kind { GOOD, TODO, SHORT }
}

enum class Tone { GREAT, GOOD, BEHIND, START }

object WeekReports {
    /**
     * sessions = 그 주 칸 전부 (이번 주는 계획 포함, 지난 주는 한 것만), lastWeek = 그 전 주에 한 운동.
     * hasLastWeek = 지난주 기록을 비교할 수 있는지 (앱을 쓰기 전 주면 false).
     */
    fun build(
        r: Rules, weekStart: LocalDate, sessions: List<PlannedSession>, lastWeek: List<PlannedSession>, now: LocalDateTime,
        hasLastWeek: Boolean = lastWeek.isNotEmpty(),
    ): WeekReport {
        val end = weekStart.plusDays(7)
        val inWeek = sessions.filter { it.date >= weekStart && it.date < end }
        val done = inWeek.filter { it.done }
        val finished = !now.toLocalDate().isBefore(end)
        val daily = (0..6).map { i -> done.filter { it.date == weekStart.plusDays(i.toLong()) }.sumOf { it.shownMinutes } }
        // 그날 칸을 모두 했으면 달성 (다른 운동으로 대신한 칸도 '함'). 지난 주 기록은 한 것만 남아 있어 한 날 = 달성
        val dayMet = (0..6).map { i ->
            val d = weekStart.plusDays(i.toLong())
            // 계획 칸만 (계획에 없던 운동은 빼고 봄. 대신 한 칸은 원래 계획 칸이 있음)
            val day = inWeek.filter { it.date == d && (!it.done || it.record == null || it.record.slot != null) }
            when {
                day.isEmpty() -> null
                day.all { it.done } -> true
                day.any { !it.done && it.end > now } -> null
                else -> false
            }
        }
        val minutes = done.sumOf { it.shownMinutes }

        // 지난주와 비교: 지난 주면 주 전체, 이번 주면 오늘 요일까지
        val upTo = if (finished) 7 else ChronoUnit.DAYS.between(weekStart, now.toLocalDate()).toInt() + 1
        val lastStart = weekStart.minusDays(7)
        val lastMinutes = if (!hasLastWeek) null else lastWeek.filter { it.done && it.date >= lastStart && it.date < lastStart.plusDays(upTo.toLong()) }.sumOf { it.shownMinutes }

        val ahead = inWeek.filter { !it.done && it.end > now }
        val goals = r.minimumRules.map { c ->
            val part = c.target.part != null
            GoalLine(if (part) Summaries.partOf(r, c.target) else r.label(c.target), done.count { r.matches(c.target, it) }, c.min, part) to
                ahead.count { r.matches(c.target, it) }
        }
        val missed = inWeek.filter { !it.done && it.end <= now }

        val feedback = buildList {
            goals.forEach { (g, planned) ->
                when {
                    g.met -> add(Feedback(Feedback.Kind.GOOD, tr("${g.label} 주 ${g.need}회 목표를 채웠어요", "${g.label}: weekly goal of ${g.need} reached")))
                    finished -> add(Feedback(Feedback.Kind.SHORT, tr("${g.label} ${g.need}회 중 ${g.have}회 · ${g.need - g.have}회 부족했어요", "${g.label}: ${g.have} of ${g.need}, ${g.need - g.have} short")))
                    g.have + planned >= g.need -> add(Feedback(Feedback.Kind.TODO, tr("${g.label} ${g.need - g.have}회 남았어요 · 계획대로 하면 채워요", "${g.label}: ${g.need - g.have} to go, on track with your plan")))
                    planned == 0 -> add(Feedback(Feedback.Kind.SHORT, tr("${g.label} ${g.need}회 중 ${g.have}회 · ${g.need - g.have}회 부족해요", "${g.label}: ${g.have} of ${g.need}, ${g.need - g.have} short")))
                    else -> add(Feedback(Feedback.Kind.SHORT, tr("${g.label} ${g.need}회 중 ${g.have}회 · 남은 계획을 다 해도 ${g.need - g.have - planned}회 모자라요", "${g.label}: ${g.have} of ${g.need}, still ${g.need - g.have - planned} short even with your plan")))
                }
            }
            // 계획과 다른 운동이어도 그날 횟수를 채웠으면 인정 (12/13)
            done.filter { it.insteadOf != null }.forEach { s ->
                val o = s.insteadOf!!
                add(Feedback(Feedback.Kind.GOOD, tr("${dayName(s.date.dayOfWeek)} ${Reasons.what(o)} 대신 ${shownName(s.name)}! 그래도 운동했어요, 잘했어요", "${dayName(s.date.dayOfWeek)}: ${shownName(s.name)} instead of ${Reasons.what(o)}. Still counts. Well done!")))
            }
            val metDays = dayMet.count { it == true }
            if (!finished && metDays >= 2 && dayMet.none { it == false }) add(Feedback(Feedback.Kind.GOOD, tr("계획한 날 ${metDays}일을 하루도 빠짐없이 지켰어요", "Kept every planned day so far ($metDays days)")))
            if (missed.isNotEmpty()) {
                val names = missed.take(3).joinToString(listSep) { "${dayName(it.date.dayOfWeek)} ${Reasons.what(it)}" } +
                    if (missed.size > 3) tr(" 외 ${missed.size - 3}개", " and ${missed.size - 3} more") else ""
                add(Feedback(Feedback.Kind.SHORT, tr("계획한 운동 중 ${missed.size}번을 못 했어요 ($names)", "Missed ${plural(missed.size, "planned workout")} ($names)")))
            }
            if (lastMinutes != null && (lastMinutes > 0 || minutes > 0)) {
                val diff = minutes - lastMinutes
                val than = if (finished) tr("지난주보다", "than the week before") else tr("지난주 같은 요일까지보다", "than this point last week")
                // 10분 또는 10% 넘게 차이 날 때만. 덜 한 것은 주 중반(목요일)부터 말함
                when {
                    diff >= maxOf(10, lastMinutes / 10) -> add(Feedback(Feedback.Kind.GOOD, tr("$than ${time(diff)} 더 운동했어요", "${timeEn(diff)} more $than")))
                    -diff >= maxOf(10, lastMinutes / 10) && (finished || upTo >= 4) ->
                        add(Feedback(Feedback.Kind.SHORT, tr("$than ${time(-diff)} 덜 했어요", "${timeEn(-diff)} less $than")))
                }
            }
            if (done.map { it.date }.distinct().size >= 4) add(Feedback(Feedback.Kind.GOOD, tr("${done.map { it.date }.distinct().size}일 동안 운동했어요. 꾸준해요", "Active on ${done.map { it.date }.distinct().size} days. Nice consistency")))
        }.sortedBy { it.kind.ordinal }

        // 큰 문장: 묶음 목표(부위 제외)의 합. 목표보다 더 한 것은 안 넣음 (Today 의 '이번 주의 리듬'과 같음)
        val main = goals.filter { !it.first.isPart }
        val need = main.sumOf { it.first.need }
        val have = main.sumOf { minOf(it.first.have, it.first.need) }
        val allMet = goals.isNotEmpty() && goals.all { it.first.met }
        val onTrack = goals.all { (g, planned) -> g.have + planned >= g.need }
        val tone = when {
            allMet -> Tone.GREAT
            done.isEmpty() && !finished && missed.isEmpty() -> Tone.START
            finished -> if (need > 0 && have * 10 >= need * 8) Tone.GOOD else Tone.BEHIND
            onTrack && missed.isEmpty() -> Tone.GOOD
            else -> Tone.BEHIND
        }
        val headline = when (tone) {
            Tone.GREAT -> tr("목표를 모두 채웠어요. 잘했어요!", "All goals reached. Great job!")
            Tone.START -> tr("아직 기록이 없어요. 오늘부터 시작해요", "No workouts yet. Start today")
            Tone.GOOD -> if (finished) tr("목표 ${need}회 중 ${have}회, 거의 다 했어요", "$have of $need goal workouts. Almost there")
                else tr("계획대로 잘 가고 있어요", "Right on track")
            Tone.BEHIND -> if (finished) tr("목표 ${need}회 중 ${have}회, 조금 부족했어요", "$have of $need goal workouts. A bit short")
                else tr("목표보다 조금 뒤처졌어요", "A little behind your goals")
        }

        val byActivity = done.groupBy { it.name }.map { (name, l) -> ActivityLine(l.first().activity, name, l.size, l.sumOf { it.shownMinutes }) }
            .sortedWith(compareByDescending<ActivityLine> { it.minutes }.thenByDescending { it.count })

        return WeekReport(
            weekStart, finished, done.size, minutes, done.map { it.date }.distinct().size, daily, dayMet, lastMinutes,
            goals.map { it.first }, byActivity, tone, headline, feedback,
        )
    }

    /** "1시간 20분", "45분" */
    fun time(min: Int): String = when {
        min >= 60 && min % 60 == 0 -> "${min / 60}시간"
        min >= 60 -> "${min / 60}시간 ${min % 60}분"
        else -> "${min}분"
    }

    fun timeEn(min: Int): String = when {
        min >= 60 && min % 60 == 0 -> "${min / 60} h"
        min >= 60 -> "${min / 60} h ${min % 60} min"
        else -> "$min min"
    }
}
