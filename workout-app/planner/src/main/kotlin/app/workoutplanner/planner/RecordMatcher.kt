package app.workoutplanner.planner

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** 삼성헬스 운동 기록 (Health Connect). activity = 운동 id, null 이면 걷기 등 목록 밖 → 무시. */
data class WorkoutRecord(
    val id: String, val activity: String?, val start: LocalDateTime, val end: LocalDateTime, val type: String? = null,
    /** 기록 이름(벤치프레스 등)으로 알아본 부위. null = 모름 → 계획 칸 부위 */
    val part: String? = null,
)

/**
 * 삼성헬스 기록과 앱 기록 맞추기 (12/08 사용자 결정: 삼성헬스 연동이 이 앱의 중심).
 * 맞출 때마다 삼성헬스에서 온 '함'을 모두 계획 칸으로 되돌린 뒤 지금 있는 기록으로 처음부터 다시 맞춤
 * → 기록이 새로 생기거나, 시간이 바뀌거나, 지워진 것이 모두 같은 길로 반영됨.
 */
object RecordMatcher {
    /** 같은 운동을 나눠 기록한 것(헬스 종목별 기록 등)으로 볼 사이 시간 */
    private const val MERGE_GAP = 30L
    /** 직접 입력한 기록과 삼성헬스 기록을 같은 운동으로 볼 오차 */
    private const val MANUAL_GAP = 60L
    /** 자정을 넘긴 운동: 날짜가 달라도 이 안이면 그 칸으로 봄 */
    private const val NEAR = 180L
    /** 고정 일정(강습)은 그 시각 앞뒤 이 안의 기록만 (같은 날 아침 자유수영이 저녁 강습으로 잡히지 않게) */
    private const val FIXED_GAP = 120L

    /** 이 칸을 확인할 시각. */
    fun dueAt(s: PlannedSession, rules: Rules): LocalDateTime = s.end.plusMinutes(rules.recordCheck.delayMinutes.toLong())

    /** 이 칸을 실제 기록으로 '함'. 이미 한 칸이면 기록만 바꿈. */
    fun done(s: PlannedSession, start: LocalDateTime, minutes: Int, rules: Rules, healthIds: List<String> = emptyList(), part: String? = null, type: String? = null) = s.copy(
        start = start, minutes = minutes + rules.recordPaddingMinutes, done = true, part = s.record?.picked ?: part ?: s.part,
        record = SessionRecord(minutes, healthIds, if (s.done) undone(s) else s, type, s.record?.picked),
    )

    /** 「부위 바꾸기」 (12/21 사용자 결정): 한 운동의 실제 부위를 고침. 원래 계획 칸은 그대로 들고 있음 */
    fun pickPart(s: PlannedSession, part: String) =
        s.copy(part = part, record = (s.record ?: SessionRecord(s.shownMinutes, slot = undone(s))).copy(picked = part))

    /** '함' 취소 → 원래 계획 칸. null = 계획에 없던 운동이라 없앰 */
    fun undone(s: PlannedSession): PlannedSession? = if (s.record == null) s.copy(done = false) else s.record.slot

    /** 계획에 없던 운동 */
    fun extra(activity: String, start: LocalDateTime, minutes: Int, rules: Rules, part: String? = null, healthIds: List<String> = emptyList(), type: String? = null) =
        rules.session(activity, start, minutes + rules.recordPaddingMinutes, part = part, done = true).copy(record = SessionRecord(minutes, healthIds, type = type))

    /** type = 묶음에서 가장 오래 한 기록의 운동 종류 (근력 40분 + 맨몸 10분 → 근력) */
    private class Block(val activity: String, val ids: List<String>, val start: LocalDateTime, val end: LocalDateTime, val minutes: Int, val part: String? = null, val types: Map<String, Int> = emptyMap()) {
        val type: String? get() = types.maxByOrNull { it.value }?.key
    }

    /** 같은 묶음 기록이 겹치거나 30분 안에 이어지면 운동 한 번. 시간은 실제 운동한 만큼만 더함 */
    private fun blocks(records: List<WorkoutRecord>, rules: Rules): List<Block> =
        records.filter { it.activity != null && it.end > it.start }.groupBy { rules.groupOf(it.activity!!) }.values.flatMap { list ->
            val out = mutableListOf<Block>()
            for (r in list.sortedBy { it.start }) {
                val b = out.lastOrNull()
                if (b == null || r.start > b.end.plusMinutes(MERGE_GAP)) {
                    val m = minutes(r.start, r.end).coerceAtLeast(1)
                    out += Block(r.activity!!, listOf(r.id), r.start, r.end, m, r.part, r.type?.let { mapOf(it to m) }.orEmpty())
                } else {
                    val more = if (r.end > b.end) minutes(maxOf(b.end, r.start), r.end) else 0
                    val types = if (r.type == null) b.types else b.types + (r.type to (b.types[r.type] ?: 0) + minutes(r.start, r.end).coerceAtLeast(1))
                    out[out.lastIndex] = Block(b.activity, b.ids + r.id, b.start, maxOf(b.end, r.end), b.minutes + more, b.part ?: r.part, types)
                }
            }
            out
        }.sortedBy { it.start }

    private fun minutes(a: LocalDateTime, b: LocalDateTime) = Duration.between(a, b).toMinutes().toInt()

    /**
     * from 날짜부터의 칸을 삼성헬스 기록(from 이후 전부)과 맞춤.
     * 기록마다 ① 같은 시간대에 직접 입력한 것 ② 같은 날 같은 묶음의 계획 칸(가까운 시각 먼저) ③ 없으면 계획에 없던 운동으로 추가.
     */
    fun sync(sessions: List<PlannedSession>, records: List<WorkoutRecord>, from: LocalDate, rules: Rules, now: LocalDateTime? = null): List<PlannedSession> {
        val (range, older) = sessions.partition { it.date >= from }
        // 운동 목록에서 뺀 운동이라도 이미 연동한 기록은 그대로 둠 (기록 번호로 알아봄)
        val known = range.filter { it.fromHealth }.flatMap { s -> s.record!!.healthIds.map { it to s } }.toMap()
        val open = range.mapNotNull { if (it.fromHealth) undone(it) else it }
            .sortedByDescending { it.done }.distinctBy { it.start to it.activity }.toMutableList()
        val usable = records.filter { it.start.toLocalDate() >= from }.map { it.copy(activity = it.activity ?: known[it.id]?.activity) }
        fun name(b: Block) = if (rules.activities.any { it.id == b.activity }) rules.def(b.activity).name else known[b.ids.first()]?.name ?: b.activity
        val bs = blocks(usable, rules)
        val linked = arrayOfNulls<PlannedSession>(bs.size)
        // ① 같은 묶음 칸
        bs.forEachIndexed { i, b ->
            val same = open.filter { rules.groupOf(it.activity) == rules.groupOf(b.activity) }
            // 부위가 같은 칸 먼저, 그다음 가까운 시각
            fun List<PlannedSession>.nearest() = minWithOrNull(compareBy({ if (b.part != null && it.part != b.part) 1 else 0 }, { abs(minutes(it.start, b.start)) }))
            val pick = same.filter { it.done && it.start < b.end.plusMinutes(MANUAL_GAP) && b.start.minusMinutes(MANUAL_GAP) < it.shownEnd }.nearest()
                ?: same.filter { !it.done && (if (it.fixed) abs(minutes(it.start, b.start)) <= FIXED_GAP else it.date == b.start.toLocalDate() || abs(minutes(it.start, b.start)) <= NEAR) }.nearest()
            if (pick != null) { open.remove(pick); linked[i] = done(pick, b.start, b.minutes, rules, b.ids, b.part, b.type) }
        }
        // ② 계획과 다른 운동 (12/13 사용자 결정): 그날 시간이 지나도록 안 한 다른 운동 칸이 있으면 이 운동으로 '대신 함'
        //    → 그날 계획한 횟수를 채운 것으로 인정. 남은 계획은 PlanOps.sync 가 바로 다시 짬
        bs.forEachIndexed { i, b ->
            if (linked[i] != null) return@forEachIndexed
            val pick = if (now == null) null else open.filter { !it.done && it.date == b.start.toLocalDate() && it.end <= now }.minByOrNull { abs(minutes(it.start, b.start)) }
            linked[i] = if (pick != null) {
                open.remove(pick)
                done(pick, b.start, b.minutes, rules, b.ids, type = b.type).copy(activity = b.activity, name = name(b), part = b.part, fixed = false, note = null)
            } else extra(b.activity, b.start, b.minutes, rules, part = b.part, healthIds = b.ids, type = b.type).copy(name = name(b))
        }
        // 직접 고친 부위는 다시 맞춰도 그대로 (같은 삼성헬스 기록이고 운동 종류가 안 바뀌었을 때)
        val result = linked.filterNotNull().map { s ->
            s.record!!.healthIds.firstNotNullOfOrNull { id -> known[id]?.takeIf { it.activity == s.activity }?.record?.picked }?.let { pickPart(s, it) } ?: s
        }
        return (older + open + result).sortedBy { it.start }
    }

    /**
     * 운동 확인 알림에서 물을 칸 (12/21 사용자 결정: 알림이 많음 → 하루 한 번만, 그날 마지막 운동 뒤에 모아서).
     * 그날 아직 확인할 때가 안 된 칸이 남아 있으면 빈 목록 (그 칸의 확인 때 같이 물음). skip = 이미 답한 칸
     */
    fun toAsk(sessions: List<PlannedSession>, day: LocalDate, now: LocalDateTime, rules: Rules, skip: (PlannedSession) -> Boolean = { false }): List<PlannedSession> {
        val left = sessions.filter { it.date == day && !skip(it) }
        if (left.any { dueAt(it, rules) > now }) return emptyList()
        return left.filter { !it.done }.sortedBy { it.start }
    }

    /** 확인 알람을 걸 칸: 안 한 칸 + 그날 안 한 칸이 있으면 한 칸도 (마지막 운동을 한 날에도 앞의 못 한 칸을 물어보게) */
    fun toCheck(sessions: List<PlannedSession>): List<PlannedSession> {
        val days = sessions.filter { !it.done }.map { it.date }.toSet()
        return sessions.filter { it.date in days }
    }

    /** 여러 칸을 한 번에 물을 문장 */
    fun question(missing: List<PlannedSession>, sessions: List<PlannedSession>, rules: Rules): String {
        missing.singleOrNull()?.let { return question(it, sessions, rules) }
        return tr(
            missing.joinToString(listSep) { "${it.start.format(HM)} ${Reasons.what(it)}" } + " 기록이 삼성헬스에 없어요. 했으면 직접 입력하고, 안 했으면 다시 짜요.",
            missing.joinToString(listSep) { "${Reasons.what(it)} (${it.start.format(HM)})" } + " aren't in Samsung Health. Log them manually if you did them, or replan if you didn't.",
        )
    }

    /** 맞춰 본 뒤에도 안 한 칸에 대해 물을 문장. 그 시간에 다른 운동 기록이 있으면 같이 알려줌 */
    fun question(s: PlannedSession, sessions: List<PlannedSession>, rules: Rules): String {
        val tol = rules.recordCheck.toleranceMinutes.toLong()
        val other = sessions.firstOrNull { it.fromHealth && it.start < s.end.plusMinutes(tol) && s.start.minusMinutes(tol) < it.shownEnd }
        val what = "${s.start.format(HM)} ${Reasons.what(s)}"
        return if (other != null) tr("$what 대신 ${other.name} 기록이 있어요. 남은 계획을 맞춰 다시 짤까요?", "${shownName(other.name)} was logged instead of ${Reasons.what(s)} (${s.start.format(HM)}). Replan the rest of your week?")
        else tr("$what 기록이 삼성헬스에 없어요. 했으면 직접 입력하고, 안 했으면 다시 짜요.", "${Reasons.what(s)} (${s.start.format(HM)}) isn't in Samsung Health. Log it manually if you did it, or replan if you didn't.")
    }

    private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
}
