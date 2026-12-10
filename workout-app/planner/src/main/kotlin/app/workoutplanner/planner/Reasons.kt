package app.workoutplanner.planner

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** 정해진 문장 틀. */
object Reasons {
    private val MD = DateTimeFormatter.ofPattern("MM-dd")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun day(d: LocalDate) = tr("${d.format(MD)}(${dayName(d.dayOfWeek)})", "${dayName(d.dayOfWeek)} ${monthDay(d)}")
    fun at(s: PlannedSession) = "${day(s.date)} ${s.start.format(HM)}"
    fun what(s: PlannedSession) = shownName(s.name) + (s.part?.let { tr(" ", " · ") + shownName(it) } ?: "")

    fun fixedSkipped(s: PlannedSession, why: String) = tr("${at(s)} ${what(s)} 뺌 — $why.", "${at(s)} ${what(s)} skipped: $why.")
    /** 가능하면 피함 조건뿐이라 가장 덜 나쁜 시간에 넣었을 때. */
    fun avoided(s: PlannedSession, conditions: List<String>) =
        conditions.joinToString(listSep).let {
            tr("이번 주엔 $it 시간뿐이라 가장 덜 나쁜 ${at(s)}에 ${what(s)} 넣음.", "${at(s)} ${what(s)}: best option this week, but still on your avoid list ($it).")
        }
    fun rainDays(days: List<LocalDate>, names: List<String>) =
        tr("비·눈 예보: ", "Rain/snow forecast: ") + days.joinToString(", ") { day(it) } +
            names.joinToString(listSep).let { tr(" → 그 시간엔 $it 안 넣음.", ". Not scheduled at those times: $it.") }
    fun weatherMissing(s: PlannedSession) = tr("${at(s)} ${what(s)}: 아직 날씨 예보 없음 → 전날 다시 확인.", "${at(s)} ${what(s)}: no forecast yet. Check again the day before.")
    fun removed(s: PlannedSession) = tr("빠짐: ${at(s)} ${what(s)}", "Removed: ${at(s)} ${what(s)}")
    /** 바뀐 칸 목록 문장인지 (언어를 바꾸기 전에 저장한 문장도) */
    fun isDiff(reason: String) = listOf("추가:", "빠짐:", "Added:", "Removed:").any { reason.startsWith(it) }
    fun added(s: PlannedSession) = tr("추가: ${at(s)} ${what(s)}", "Added: ${at(s)} ${what(s)}")

    /** "헬스 가슴·팔 → 등 번갈아" */
    fun alternateRule(r: Rules, c: AlternateRule): String {
        val name = shownName(r.activities.firstOrNull { it.id == c.activity }?.name ?: c.activity)
        return tr("$name ${c.parts.joinToString(" → ")} 번갈아", "$name: alternate ${c.parts.joinToString(" → ") { shownName(it) }}")
    }

    /** "헬스 주 5회 이상", "헬스 하체 주 2회 (최대 2회)", "러닝 주 1~3회", "요가 주 최대 2회" */
    fun countRule(r: Rules, c: CountRule): String {
        val name = r.label(c.target)
        return when {
            c.max == null -> tr("$name 주 ${c.min}회 이상", "$name: at least ${c.min}× per week")
            c.min == c.max -> tr("$name 주 ${c.max}회 (최대 ${c.max}회)", "$name: ${c.max}× per week")
            c.min == 0 -> tr("$name 주 최대 ${c.max}회", "$name: up to ${c.max}× per week")
            else -> tr("$name 주 ${c.min}~${c.max}회", "$name: ${c.min}–${c.max}× per week")
        }
    }

    fun gapRule(r: Rules, g: GapRule) = tr("${r.label(g.target)} 사이 ${g.hours}시간 이상", "${r.label(g.target)}: at least ${g.hours} h apart")

    /** "헬스 하체 한 날·다음 날 러닝 안 함" */
    fun excludeRule(r: Rules, x: ExcludeRule): String {
        val whenText = when (x.days) {
            0 -> "한 날"
            1 -> "한 날·다음 날"
            else -> "한 날부터 ${x.days}일 뒤까지"
        }
        return tr("${r.label(x.first)} $whenText ${r.label(x.then)} 안 함", restEn(r, x))
    }

    /** "No running on leg days or the day after" */
    internal fun restEn(r: Rules, x: ExcludeRule) = "No ${word(r, x.then)} on ${word(r, x.first).let { if (it == "legs") "leg" else it }} days" + when (x.days) {
        0 -> ""
        1 -> " or the day after"
        else -> " or the next ${x.days} days"
    }
    private fun word(r: Rules, t: Target) = (t.part ?: t.activity?.let { r.def(it).name } ?: t.group)?.let(::midName) ?: "workouts"

    fun unmetCount(name: String, min: Int, count: Int, why: String) =
        tr("$name ${min}회 중 ${count}회만 넣음 — $why.", "$name: only $count of $min scheduled ($why).")
}
