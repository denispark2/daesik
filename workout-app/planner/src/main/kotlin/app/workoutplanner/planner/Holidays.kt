package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * 한국 공휴일 (2027-01-01 사용자 요청). 「관공서의 공휴일에 관한 규정」(2026-04-30 개정) 그대로 계산:
 * 제2조 = 공휴일, 제3조 = 대체공휴일. 음력 명절만 날짜를 적어 둠 (2026~2028년은 천문연구원 자료와 맞춤).
 * 정부가 그때그때 정하는 임시공휴일과 2030년 이후 선거일은 없음 → 정해지면 [EXTRA] 에 추가.
 */
object Holidays {
    private class Day(val date: LocalDate, val ko: String, val en: String, val moved: Moved)
    /** 대체공휴일이 생기는 때. BOTH = 토·일, SUNDAY = 일요일만. 둘 다 평일에 다른 공휴일과 겹쳐도 생김 */
    private enum class Moved { BOTH, SUNDAY, NEVER }

    /** 해마다 설날, 부처님오신날, 추석 (월 * 100 + 일) */
    private val LUNAR = mapOf(
        2026 to listOf(217, 524, 925), 2027 to listOf(207, 513, 915), 2028 to listOf(127, 502, 1003), 2029 to listOf(213, 520, 922),
        2030 to listOf(203, 509, 912), 2031 to listOf(123, 528, 1001), 2032 to listOf(211, 516, 919), 2033 to listOf(131, 506, 908),
        2034 to listOf(219, 525, 927), 2035 to listOf(208, 515, 916),
    )

    /** 선거일과 임시공휴일 (대체공휴일 없음) */
    private val EXTRA = listOf(
        Day(LocalDate.of(2026, 6, 3), "지방선거일", "Local elections", Moved.NEVER),
        Day(LocalDate.of(2028, 4, 12), "국회의원선거일", "General election", Moved.NEVER),
    )

    private val all: Map<LocalDate, Pair<String, String>> by lazy { LUNAR.keys.flatMap { year(it) }.toMap() }

    /** 그날 공휴일 이름 ("추석·개천절", "대체공휴일"), 아니면 null */
    fun name(date: LocalDate): String? = all[date]?.let { tr(it.first, it.second) }

    fun on(date: LocalDate): Boolean = date in all

    private fun year(y: Int): List<Pair<LocalDate, Pair<String, String>>> {
        fun d(md: Int) = LocalDate.of(y, md / 100, md % 100)
        val (seol, buddha, chuseok) = LUNAR.getValue(y).map(::d)
        fun feast(mid: LocalDate, ko: String, en: String) = listOf(-1L, 0L, 1L).map {
            Day(mid.plusDays(it), if (it == 0L) ko else "$ko 연휴", if (it == 0L) en else "$en holiday", Moved.SUNDAY)
        }
        val days = feast(seol, "설날", "Seollal") + feast(chuseok, "추석", "Chuseok") + listOf(
            Day(d(101), "신정", "New Year's Day", Moved.NEVER),
            Day(d(301), "삼일절", "Independence Movement Day", Moved.BOTH),
            Day(d(501), "노동절", "Labor Day", Moved.BOTH),
            Day(d(505), "어린이날", "Children's Day", Moved.BOTH),
            Day(buddha, "부처님오신날", "Buddha's Birthday", Moved.BOTH),
            Day(d(606), "현충일", "Memorial Day", Moved.NEVER),
            Day(d(717), "제헌절", "Constitution Day", Moved.BOTH),
            Day(d(815), "광복절", "Liberation Day", Moved.BOTH),
            Day(d(1003), "개천절", "National Foundation Day", Moved.BOTH),
            Day(d(1009), "한글날", "Hangeul Day", Moved.BOTH),
            Day(d(1225), "성탄절", "Christmas", Moved.BOTH),
        ) + EXTRA.filter { it.date.year == y }
        val byDate = days.groupBy { it.date }.toSortedMap()
        val out = byDate.mapValues { (_, l) -> l.joinToString("·") { it.ko } to l.joinToString(" / ") { it.en } }.toMutableMap()
        for ((date, l) in byDate) {
            val moves = when (date.dayOfWeek) {
                DayOfWeek.SATURDAY -> l.any { it.moved == Moved.BOTH }
                DayOfWeek.SUNDAY -> l.any { it.moved != Moved.NEVER }
                else -> l.size > 1 && l.any { it.moved != Moved.NEVER }
            }
            if (!moves) continue
            // 그 공휴일 다음의 첫 비공휴일. 일요일도 공휴일이고, 토요일이면 그다음으로 (제3조 3항)
            var next = date.plusDays(1)
            while (next in out || !RuleLogic.isWeekday(next)) next = next.plusDays(1)
            out[next] = "대체공휴일" to "Substitute holiday"
        }
        return out.toList()
    }
}
