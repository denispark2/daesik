@file:UseSerializers(LocalDateTimeSerializer::class)

package app.workoutplanner.planner

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 워치 운동 기록 (Health Connect). activity = 운동 id (Rules.activityForHealthType), null 이면 걷기 등 목록 밖 → 무시. */
@Serializable
data class WorkoutRecord(val activity: String?, val start: LocalDateTime, val end: LocalDateTime)

enum class Verdict { DONE, SWAPPED, MISSED }

/** 계획 1칸 판정. SWAPPED 면 record 가 다른 종목. */
data class RecordVerdict(
    val session: PlannedSession,
    val verdict: Verdict,
    val record: WorkoutRecord?,
    /** 기록 운동 이름 (SWAPPED 일 때 문장용) */
    val recordName: String? = null,
) {
    /** 사용자에게 물을 문장 (DONE 이면 null). */
    val question: String?
        get() {
            val t = session.start.format(HM)
            return when (verdict) {
                Verdict.DONE -> null
                Verdict.MISSED -> "$t ${Reasons.what(session)} 기록이 없어요. 계획을 다시 짤까요?"
                Verdict.SWAPPED -> "$t ${Reasons.what(session)} 대신 $recordName 기록이 있어요. 남은 계획을 맞춰 다시 짤까요?"
            }
        }

    private companion object {
        val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}

/** 실행 자동 확인: 계획 끝 + 지연 시간이 지난 칸을 워치 기록과 맞춰 봄. */
object RecordMatcher {
    /** 이 칸을 확인할 시각. */
    fun dueAt(s: PlannedSession, rules: Rules): LocalDateTime =
        s.end.plusMinutes(rules.recordCheck.delayMinutes.toLong())

    /**
     * 같은 시간대(계획 앞뒤 tolerance 분까지)에 같은 묶음(예: 수영 강습·자유수영) 기록 → DONE,
     * 다른 종목 기록 → SWAPPED, 없으면 MISSED. 기록 하나는 한 칸에만 씀.
     */
    fun check(
        sessions: List<PlannedSession>,
        records: List<WorkoutRecord>,
        now: LocalDateTime,
        rules: Rules,
    ): List<RecordVerdict> {
        val tol = rules.recordCheck.toleranceMinutes.toLong()
        val usable = records.filter { it.activity != null }.toMutableList()
        return sessions.filter { !it.done && !dueAt(it, rules).isAfter(now) }.sortedBy { it.start }.map { s ->
            val from = s.start.minusMinutes(tol)
            val to = s.end.plusMinutes(tol)
            val near = usable.filter { it.start < to && from < it.end }
                .sortedBy { kotlin.math.abs(java.time.Duration.between(s.start, it.start).toMinutes()) }
            val same = near.firstOrNull { rules.groupOf(it.activity!!) == rules.groupOf(s.activity) }
            val pick = same ?: near.firstOrNull()
            pick?.let { usable.remove(it) }
            RecordVerdict(
                s,
                when {
                    same != null -> Verdict.DONE
                    pick != null -> Verdict.SWAPPED
                    else -> Verdict.MISSED
                },
                pick,
                pick?.activity?.let { rules.def(it).name },
            )
        }
    }
}
