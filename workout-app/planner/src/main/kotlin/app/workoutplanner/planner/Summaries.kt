package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalTime

/** 설정·오늘 화면에 보여줄 한 줄 문장 (규칙 데이터 → 읽기 쉬운 말). */
object Summaries {
    /** "헬스 주 4회 · 러닝 주 2회" */
    fun goals(r: Rules): String = r.minimumRules.filter { it.target.part == null }
        .joinToString(" · ") { "${r.label(it.target)} 주 ${it.min}회" }
        .ifEmpty { if (r.activities.isEmpty()) "운동 없음" else "${r.activities.joinToString(" · ") { it.name }} (횟수 안 정함)" }

    /** "평일", "주말", "매일", "월·수" */
    fun days(d: List<DayOfWeek>): String {
        val s = d.toSet()
        val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        return when (s) {
            DayOfWeek.entries.toSet() -> "매일"
            DayOfWeek.entries.toSet() - weekend -> "평일"
            weekend -> "주말"
            else -> s.sorted().joinToString("·") { dayName(it) }
        }
    }

    /** "평일 18:00~21:00 · 주말 09:00~19:00" */
    fun times(r: Rules): String = r.availability.filter { it.windows.isNotEmpty() }
        .joinToString(" · ") { a -> "${days(a.days)} ${a.windows.sortedBy { it.start }.joinToString(", ") { "${it.start}~${it.end}" }}" }
        .ifEmpty { "정한 시간 없음" }

    /** "화·목 20:00 강습" */
    fun fixed(r: Rules): String = r.fixed.groupBy { Triple(it.activity, it.label, it.start) }
        .map { (k, list) -> "${days(list.map { it.day })} ${k.third} ${k.second}" }
        .joinToString(" · ").ifEmpty { "없음" }

    /** 운동 목표 칸에서 고치는 규칙(묶음 주 최소 횟수만 있는 것)인지. 나머지는 회복·배치 조건 */
    fun isGoal(c: Constraint) = c is CountRule && c.max == null && c.target.group != null && c.target.activity == null && c.target.part == null

    /** "헬스 하체 한 날·다음 날 러닝 안 함 외 2개 · 하루 최대 2개" */
    fun conditions(r: Rules): String {
        val list = r.constraints.filter { !isGoal(it) }
        val first = list.firstOrNull { it is ExcludeRule } ?: list.firstOrNull()
        return listOfNotNull(
            first?.let { r.describe(it) + if (list.size > 1) " 외 ${list.size - 1}개" else "" },
            "하루 최대 ${r.day.maxSessions}개",
        ).joinToString(" · ")
    }

    /** 오늘 화면 큰 제목에 쓰는 때: "저녁" */
    fun partOfDay(t: LocalTime): String = when {
        t.hour < 9 -> "아침"
        t.hour < 12 -> "오전"
        t.hour < 14 -> "점심"
        t.hour < 17 -> "오후"
        else -> "저녁"
    }
}
