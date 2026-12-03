package app.workoutplanner.planner

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** 정해진 문장 틀. */
object Reasons {
    private val MD = DateTimeFormatter.ofPattern("MM-dd")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun day(d: LocalDate) = "${d.format(MD)}(${dayName(d.dayOfWeek)})"
    fun at(s: PlannedSession) = "${day(s.date)} ${s.start.format(HM)}"
    fun what(s: PlannedSession) = s.name + (s.part?.let { " $it" } ?: "")

    fun fixedSkipped(s: PlannedSession, why: String) = "${at(s)} ${what(s)} 뺌 — $why."
    /** 가능하면 피함 조건뿐이라 가장 덜 나쁜 시간에 넣었을 때. */
    fun avoided(s: PlannedSession, conditions: List<String>, minTemp: Double?): String {
        val temp = if (conditions.any { "영하" in it || "℃ 미만" in it || "폭염" in it } && minTemp != null) " (${"%.1f".format(minTemp)}℃)" else ""
        return "이번 주엔 ${conditions.joinToString("·")} 시간뿐이라 가장 덜 나쁜 ${at(s)}에 ${what(s)} 넣음$temp."
    }
    fun rainDays(days: List<LocalDate>, names: List<String>) =
        "비·눈 예보: ${days.joinToString(", ") { day(it) }} → 그 시간엔 ${names.joinToString("·")} 안 넣음."
    fun weatherMissing(s: PlannedSession) = "${at(s)} ${what(s)}: 아직 날씨 예보 없음 → 전날 다시 확인."
    fun removed(s: PlannedSession) = "빠짐: ${at(s)} ${what(s)}"
    fun added(s: PlannedSession) = "추가: ${at(s)} ${what(s)}"

    /** "헬스 주 5회 이상", "헬스 하체 주 2회 (최대 2회)", "러닝 주 1~3회", "요가 주 최대 2회" */
    fun countRule(r: Rules, c: CountRule): String {
        val name = r.label(c.target)
        return when {
            c.max == null -> "$name 주 ${c.min}회 이상"
            c.min == c.max -> "$name 주 ${c.max}회 (최대 ${c.max}회)"
            c.min == 0 -> "$name 주 최대 ${c.max}회"
            else -> "$name 주 ${c.min}~${c.max}회"
        }
    }

    fun gapRule(r: Rules, g: GapRule) = "${r.label(g.target)} 사이 ${g.hours}시간 이상"

    /** "헬스 하체 한 날·다음 날 러닝 안 함" */
    fun excludeRule(r: Rules, x: ExcludeRule): String {
        val whenText = when (x.days) {
            0 -> "한 날"
            1 -> "한 날·다음 날"
            else -> "한 날부터 ${x.days}일 뒤까지"
        }
        return "${r.label(x.first)} $whenText ${r.label(x.then)} 안 함"
    }

    fun unmetCount(name: String, min: Int, count: Int, why: String) =
        "$name ${min}회 중 ${count}회만 넣음 — $why."
}
