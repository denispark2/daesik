@file:UseSerializers(
    LocalDateSerializer::class,
    LocalTimeSerializer::class,
    LocalDateTimeSerializer::class,
    DayOfWeekSerializer::class,
)

package app.workoutplanner.planner

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

// ---------- 운동 (사용자가 추가·수정하는 목록) ----------

/**
 * 운동 하나. 어떤 운동이든 이 데이터만 있으면 계획에 넣을 수 있음.
 * - group: 묶음 이름 (예: 수영 강습·자유수영 → "수영"). 없으면 운동 이름이 곧 묶음. 주 횟수 규칙·워치 기록 판정은 묶음 기준
 * - outdoor: 실외면 실외 운동 조건(비·눈·미세먼지·기온) 적용
 * - facility: Facility.id (운영 시간·휴관)
 * - minutes: 1회 계획 칸 길이 (준비 포함)
 * - healthTypes: 이 운동으로 볼 워치 기록 종류 (Health Connect 운동 종류 이름, 예: "RUNNING", "STRENGTH_TRAINING")
 * - parts: 나눠서 셀 부위 (예: 헬스 → "하체"). 규칙에서 Target.part 로 씀
 * - partHints: 삼성헬스 기록의 운동 이름(제목·세부 종목)으로 부위 알아보기. 부위 → 이름들 (예: "하체" → ["레그프레스", "LEG_PRESS"])
 */
@Serializable
data class ActivityDef(
    val id: String,
    val name: String,
    val group: String? = null,
    val outdoor: Boolean = false,
    val facility: String? = null,
    val minutes: Int = 60,
    val healthTypes: List<String> = emptyList(),
    val parts: List<String> = emptyList(),
    val partHints: Map<String, List<String>> = emptyMap(),
) {
    val groupName: String get() = group ?: name
}

/**
 * 규칙이 가리키는 운동. 비어 있는 칸은 "아무거나".
 * 예: Target(group = "수영") = 수영 묶음 전부, Target(activity = "gym", part = "하체") = 헬스 하체.
 * part 가 없으면 부위 상관없이 그 운동 전부 (하체 포함).
 */
@Serializable
data class Target(val group: String? = null, val activity: String? = null, val part: String? = null)

/** 운동 규칙 틀. 어떤 운동이든 이 세 가지로 조건을 적음. */
@Serializable
sealed class Constraint {
    abstract val targets: List<Target>
}

/** A 주 최소/최대 N회 (max = null 이면 상한 없음). */
@Serializable
@SerialName("count")
data class CountRule(val target: Target, val min: Int = 0, val max: Int? = null) : Constraint() {
    override val targets get() = listOf(target)
}

/** A 사이 최소 N시간 (앞 A의 실제 끝 ~ 다음 A 시작). */
@Serializable
@SerialName("gap")
data class GapRule(val target: Target, val hours: Int) : Constraint() {
    override val targets get() = listOf(target)
}

/**
 * 쉬기: A 한 날(+다음 days일)엔 B 안 함. 예: 하체 한 날·다음 날 러닝 안 함 = ExcludeRule(하체, 러닝, 1).
 * A = B 면 같은 운동 쉬기 (days 0 = 하루 한 번만, 1 = 이틀 연속 안 함). 모든 운동끼리 1 = 격일 (같은 날 2개는 「하루 최대」로 정함).
 */
@Serializable
@SerialName("exclude")
data class ExcludeRule(val first: Target, val then: Target, val days: Int = 0) : Constraint() {
    override val targets get() = listOf(first, then)
}

/**
 * 부위 번갈아 하기: 그 운동에서 parts 순서대로 돌아가며 (예: 가슴·팔 → 등 → 가슴·팔). 사이에 다른 운동·다른 부위(하체)가 껴도,
 * 주가 바뀌어도 마지막으로 한 부위 다음부터 이어감 (12/10 사용자 결정).
 */
@Serializable
@SerialName("alternate")
data class AlternateRule(val activity: String, val parts: List<String>) : Constraint() {
    override val targets get() = parts.map { Target(activity = activity, part = it) }
}

/**
 * 운동 순서: 운동·부위를 섞어 steps 순서대로 돌아가며 (예: 가슴·팔 → 등 → 하체). 규칙에 하나만 둠 (12/15 사용자 결정).
 * 끝까지 가면 처음으로, 주가 바뀌어도 이어감. 그때 못 하는 것(날씨·쉬기·주 횟수 다 채움)은 건너뜀. 고정 일정은 시각이 정해져 있어 순서에서 빠짐.
 * steps 는 Target(activity) 또는 Target(activity, part).
 */
@Serializable
@SerialName("order")
data class OrderRule(val steps: List<Target>) : Constraint() {
    override val targets get() = steps
}

// ---------- 규칙 (사용자가 바꾸는 설정 데이터) ----------

/** 운동 시작 몇 분 전에 알릴지 (고정) */
const val REMINDER_MINUTES = 30

/** 운동할 수 있는 시간대. 고른 시각 그대로 씀 (12/08 사용자 결정: 출퇴근은 묻지도 계산하지도 않음) */
@Serializable
data class TimeWindow(val start: LocalTime, val end: LocalTime)

/** 조건마다: 절대 안 함 / 가능하면 피함 / 상관없음. */
enum class Severity(private val ko: String, private val en: String) {
    FORBID("절대 안 함", "Never"), AVOID("가능하면 피함", "Avoid if possible"), IGNORE("상관없음", "Doesn't matter");

    val label: String get() = tr(ko, en)
}

/** 실외 운동을 할 기온 (양 끝 포함). 가능한 시간처럼 이 밖이면 안 넣음 */
@Serializable
data class TempRange(val min: Int, val max: Int)

/** 요일별 운동 가능 시간대. windows 는 먼저 쓰고 싶은 순서대로. */
@Serializable
data class DayWindows(val days: List<DayOfWeek>, val windows: List<TimeWindow>)

/**
 * 이 요일들은 이 시각에 가까운 칸부터 씀 (12/14: 실제로 운동한 시각에 맞추기, Condition.timeAdvice).
 * 없으면 시간대 순서 → 이른 칸부터.
 */
@Serializable
data class PreferredTime(val days: List<DayOfWeek>, val time: LocalTime)

/** 예외 일정 (이 사이엔 운동 불가). */
@Serializable
data class Blackout(val start: LocalDateTime, val end: LocalDateTime, val label: String)

/**
 * 1회 최소 시간. 최대는 없음: 운동마다 정한 시간(ActivityDef.minutes)을 그대로 씀
 * (12/04: 예전 "1회 30~80분"이 남아 등산 180분이 80분으로 잘림 → 최대 뺌. 예전 JSON 의 maxMinutes 는 읽을 때 무시)
 */
@Serializable
data class SessionLimits(val minMinutes: Int = 30)

@Serializable
data class DayLimits(
    val maxSessions: Int = 2,
    /** 앞 운동의 실제 끝 시각 ~ 다음 운동 시작 */
    val minGapMinutes: Int = 120,
    val weekdayDoubleMaxPerWeek: Int = 2,
)

/**
 * 실외 운동 조건 (모든 실외 운동에 똑같이). 절대 안 함 = 그 시간엔 안 넣음(최소 횟수보다 우선),
 * 가능하면 피함 = 다른 시간이 없을 때만 가장 덜 나쁜 시간에 넣고 이유 표시. 안 고른 조건 = 상관없음.
 */
@Serializable
data class WeatherRules(
    val precipitation: Severity = Severity.FORBID,
    /** 미세먼지 나쁨 이상 */
    val dust: Severity = Severity.IGNORE,
    /** null = 기온은 안 봄 */
    val temp: TempRange? = null,
) {
    /** 하나라도 골랐는지 */
    val used: Boolean get() = this != NONE

    companion object {
        val NONE = WeatherRules(Severity.IGNORE, Severity.IGNORE, null)
    }
}

/** 워치 기록으로 실행 확인. */
@Serializable
data class RecordCheckRules(
    /** 계획 끝 + 이 시간 뒤 확인 (삼성헬스 → Health Connect 동기화 지연) */
    val delayMinutes: Int = 60,
    /** 계획 시간 앞뒤로 이만큼 어긋나도 같은 운동으로 봄 */
    val toleranceMinutes: Int = 15,
)

/** 고정 일정 (예: 수영 강습). 운동 가능 시간대 밖이어도 넣음. activity = ActivityDef.id */
@Serializable
data class FixedSession(
    val activity: String,
    val day: DayOfWeek,
    val start: LocalTime,
    val minutes: Int,
    val label: String,
    /** 이 날부터 (예: 수영장 휴장 끝난 뒤). null = 늘 */
    val from: LocalDate? = null,
)

/** 매월 n번째 요일 휴관 (예: 둘째·넷째 월요일). */
@Serializable
data class NthWeekday(val day: DayOfWeek, val nth: List<Int>)

/** 날짜 범위 (양 끝 포함). */
@Serializable
data class DateRange(val from: LocalDate, val to: LocalDate, val label: String) {
    operator fun contains(date: LocalDate) = !date.isBefore(from) && !date.isAfter(to)
}

/**
 * 운동 못 하는 날 (12/13: 헬스장 둘째·넷째 일요일 휴무, 일정이 생긴 날).
 * target = null 이면 모든 운동. holiday = 공휴일마다. from 이 있으면 그 날짜(~to), 없으면 매주 day (nth 를 고르면 매월 n째 주만).
 */
@Serializable
data class OffDay(
    val target: Target? = null,
    val day: DayOfWeek? = null,
    /** 몇째 주 (1~5). 비우면 매주 */
    val nth: List<Int> = emptyList(),
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    /** 공휴일마다 (대체공휴일 포함). 이러면 요일·날짜는 안 봄 */
    val holiday: Boolean = false,
) {
    fun on(date: LocalDate): Boolean =
        if (holiday) Holidays.on(date)
        else if (from != null) !date.isBefore(from) && !date.isAfter(to ?: from)
        else day == date.dayOfWeek && (nth.isEmpty() || (date.dayOfMonth - 1) / 7 + 1 in nth)
}

@Serializable
data class Facility(
    val id: String,
    val name: String,
    val open: TimeWindow,
    /** 휴식·휴장 시간 (예: 12:00~13:00) */
    val closedTimes: List<TimeWindow> = emptyList(),
    val closedNthWeekdays: List<NthWeekday> = emptyList(),
    /** 휴장 기간 */
    val closures: List<DateRange> = emptyList(),
    /** 정각에 시작 (매시 50분~정각 휴식 → 50분 운동 + 10분 휴식) */
    val startOnTheHour: Boolean = false,
)

@Serializable
data class FillRules(
    /** 최소 횟수를 채운 뒤 빈 시간을 채우는 순서 (ActivityDef.id). 비우면 빈 시간 안 채움 */
    val extraOrder: List<String> = emptyList(),
    /** 빈 시간 채우기는 하루 운동이 이 개수가 될 때까지만 (1 = 운동 없는 날만 채움) */
    val extraUpToPerDay: Int = 1,
) {
    /** 빈 날을 채우는지. 안 채우면 정한 주 횟수만큼만 넣음 */
    val used get() = extraUpToPerDay > 0

    companion object {
        /** 새 사용자 (12/15 사용자 결정): 고른 횟수만큼만. 예전에 저장된 규칙은 값이 없어 1 그대로 */
        val EXACT = FillRules(extraUpToPerDay = 0)
    }
}

@Serializable
data class Rules(
    val availability: List<DayWindows>,
    /** 평일 공휴일은 주말 시간으로 (27/01/01). 주말에 운동할 시간이 없으면 평일 그대로 */
    val holidayAsWeekend: Boolean = true,
    /** 실제 운동 시각에 맞춘 먼저 쓸 시각 (고정 일정은 상관없음) */
    val preferredTimes: List<PreferredTime> = emptyList(),
    val exceptions: List<Blackout> = emptyList(),
    val session: SessionLimits = SessionLimits(),
    val day: DayLimits = DayLimits(),
    /** 운동 목록 (사용자가 추가·수정·삭제) */
    val activities: List<ActivityDef>,
    /** 운동 규칙: 주 최소/최대, 사이 간격, 같이 못 하는 운동 */
    val constraints: List<Constraint> = emptyList(),
    /**
     * 최소 횟수를 채울 때 먼저 넣는 순서 (제약이 센 것부터). 다 못 넣으면 앞에서부터 하나씩 뺌.
     * 각 칸은 넣을 운동 하나(+부위): Target(activity = id, part = 부위). 목록에 없는 운동은 빈 시간 채우기로만 들어감
     */
    val priority: List<Target> = emptyList(),
    val weather: WeatherRules = WeatherRules(),
    val fixed: List<FixedSession> = emptyList(),
    val facilities: List<Facility> = emptyList(),
    /** 운동 못 하는 날 */
    val offDays: List<OffDay> = emptyList(),
    /** 기록 보정: 실제 운동 시간 = 기록 + N분 (스트레칭·준비) */
    val recordPaddingMinutes: Int = 15,
    val fill: FillRules = FillRules(),
    /** 시작 시각 후보 간격 (분) */
    val slotStepMinutes: Int = 30,
    /** 운동 전 알림: 30분 전 고정 (12/08 사용자 결정). 0 = 끔 */
    val reminderMinutesBefore: Int = REMINDER_MINUTES,
    val recordCheck: RecordCheckRules = RecordCheckRules(),
)

// ---------- 입력 ----------

/** 시간별 날씨. time 은 그 시간의 시작 (예: 07:00 → 07:00~08:00). */
@Serializable
data class WeatherHour(
    val time: LocalDateTime,
    val precipitation: Boolean,
    val tempC: Double,
    /** 미세먼지 나쁨 이상 */
    val dustBad: Boolean = false,
)

/** 이미 한 운동 (워치 기록). 실제 끝 = 시작 + 기록 + 보정. activity = ActivityDef.id, part = 부위 */
@Serializable
data class DoneRecord(
    val activity: String,
    val start: LocalDateTime,
    val recordedMinutes: Int,
    val part: String? = null,
    /** 다시 짜도 어떤 기록인지 잃지 않게 그대로 들고 감. name 은 운동 목록에서 뺀 운동의 이름용 */
    val record: SessionRecord? = null,
    val name: String? = null,
)

@Serializable
data class PlanRequest(
    val rules: Rules,
    /** 주 시작일 (월요일) */
    val weekStart: LocalDate,
    val weather: List<WeatherHour> = emptyList(),
    val done: List<DoneRecord> = emptyList(),
    /** 다시 짤 때: 이 시각 이후만 새로 배치 (이전은 기록만 반영) */
    val replanFrom: LocalDateTime? = null,
    /** 다시 짤 때 바뀐 점 문장을 만들기 위한 이전 계획 */
    val previous: List<PlannedSession>? = null,
    /** 이번 주 전에 한 운동 (부위 번갈아 하기를 이어가려고) */
    val recent: List<PlannedSession> = emptyList(),
    /** 다시 짤 때: replanFrom 전에 시작했지만 아직 안 끝난 칸 (지금 하는 중일 수 있음). 그대로 두고 횟수·간격에 셈 (12/13) */
    val keep: List<PlannedSession> = emptyList(),
)

// ---------- 출력 ----------

/** activity = ActivityDef.id, name = 보여줄 운동 이름 (짤 때 목록에서 복사), part = 부위 (예: 하체) */
@Serializable
data class PlannedSession(
    val activity: String,
    val start: LocalDateTime,
    /** 실제 운동 시간 (준비·스트레칭 포함) */
    val minutes: Int,
    val part: String? = null,
    val fixed: Boolean = false,
    val done: Boolean = false,
    val note: String? = null,
    val name: String = activity,
    /** 실제로 한 기록 (done 일 때). 없으면 예전에 저장한 '함' */
    val record: SessionRecord? = null,
) {
    val end: LocalDateTime get() = start.plusMinutes(minutes.toLong())
    /** 화면에 보여줄 시간: 했으면 실제 기록, 아니면 계획 */
    val shownMinutes: Int get() = record?.minutes ?: minutes
    val shownEnd: LocalDateTime get() = start.plusMinutes(shownMinutes.toLong())
    val fromHealth: Boolean get() = !record?.healthIds.isNullOrEmpty()
    /** 계획과 다른 운동으로 대신 한 칸이면 원래 계획 칸 (12/13) */
    val insteadOf: PlannedSession? get() = record?.slot?.takeIf { done && it.activity != activity }
    val date: LocalDate get() = start.toLocalDate()
}

/**
 * 한 운동의 실제 기록. 그 칸의 start 도 실제 시작 시각.
 * - minutes: 기록된 운동 시간 (보정 안 더한 값)
 * - healthIds: 삼성헬스(Health Connect) 기록 번호. 비어 있으면 직접 입력. 이 번호가 사라지면 = 삼성헬스에서 지움
 * - slot: 원래 계획 칸 (취소하면 이걸로 되돌림). null = 계획에 없던 운동 (취소하면 없어짐)
 * - type: 워치가 기록한 운동 종류 (Health Connect 이름, 예: "BADMINTON"). 운동 사진을 고를 때 씀 (12/14). 직접 입력·예전 기록은 null
 * - picked: 사용자가 「부위 바꾸기」로 고른 실제 부위 (12/21). null = 안 고름 → 계획 칸 부위
 */
@Serializable
data class SessionRecord(val minutes: Int, val healthIds: List<String> = emptyList(), val slot: PlannedSession? = null, val type: String? = null, val picked: String? = null)

enum class CheckStatus(val mark: String) { OK("✅"), NOT_POSSIBLE("⚠️"), VIOLATED("❌") }

@Serializable
data class RuleCheck(val rule: String, val status: CheckStatus, val detail: String)

@Serializable
data class UnmetRule(val rule: String, val reason: String)

@Serializable
data class WeekPlan(
    val weekStart: LocalDate,
    /** 기록(done)과 계획, 시간순 */
    val sessions: List<PlannedSession>,
    val checks: List<RuleCheck>,
    val reasons: List<String>,
    val unmet: List<UnmetRule>,
)
