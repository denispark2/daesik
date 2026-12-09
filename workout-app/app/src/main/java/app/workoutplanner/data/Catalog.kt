package app.workoutplanner.data

import app.workoutplanner.planner.ActivityDef
import app.workoutplanner.planner.CountRule
import app.workoutplanner.planner.ExcludeRule
import app.workoutplanner.planner.GapRule
import app.workoutplanner.planner.Migration
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Target
import app.workoutplanner.planner.countRules
import app.workoutplanner.planner.excludeRules
import app.workoutplanner.planner.isKorean
import app.workoutplanner.planner.removeActivity
import app.workoutplanner.planner.tr
import app.workoutplanner.planner.upsertActivity

/**
 * 첫 실행 질문의 "운동 목록에서 고르기" 예시 운동. 고르면 규칙의 운동 목록에 복사됨 (그 뒤엔 사용자가 수정).
 * 헬스·러닝·자유수영·수영 강습 id 는 예전 저장 모양과 같게 둠 (예전 규칙을 바꿔 읽어도 같은 운동).
 * 기본 1회 시간: 등산(180분) 빼고 모두 60분 (12/03 사용자 결정)
 * 영어 화면(12/09 사용자 결정): 수영이 흔하지 않아서 삼성헬스 기본 운동(자동 감지 운동: 걷기·달리기, 자전거, 일립티컬,
 * 로잉머신, 수영) 중에서 고름. 걷기는 운동 횟수에 안 세서 뺌, 근력 운동(헬스)은 앱 기본 규칙(하체)이 걸려 있어 둠.
 */
object Catalog {
    val presets: List<ActivityDef> get() = if (isKorean) KO else KO.filter { it.id in EN }.sortedBy { EN.indexOf(it.id) } + EXTRA_EN

    private val EN = listOf("GYM", "RUN", "BIKE", "FREE_SWIM")
    private val EXTRA_EN = listOf(
        ActivityDef("ELLIPTICAL", "일립티컬", minutes = 60, healthTypes = listOf("ELLIPTICAL")),
        ActivityDef("ROWING", "로잉머신", minutes = 60, healthTypes = listOf("ROWING_MACHINE")),
    )

    private val KO: List<ActivityDef> = listOf(
        ActivityDef("GYM", "헬스", minutes = 60, healthTypes = listOf("STRENGTH_TRAINING", "WEIGHTLIFTING"), parts = listOf(Migration.LEG)),
        ActivityDef("RUN", "러닝", minutes = 60, outdoor = true, healthTypes = listOf("RUNNING", "RUNNING_TREADMILL")),
        ActivityDef("FREE_SWIM", "자유수영", group = "수영", minutes = 60, healthTypes = listOf("SWIMMING_POOL", "SWIMMING_OPEN_WATER")),
        ActivityDef("SWIM_LESSON", "수영 강습", group = "수영", minutes = 60),
        ActivityDef("YOGA", "요가", minutes = 60, healthTypes = listOf("YOGA")),
        ActivityDef("PILATES", "필라테스", minutes = 60, healthTypes = listOf("PILATES")),
        ActivityDef("BIKE", "자전거", minutes = 60, outdoor = true, healthTypes = listOf("BIKING")),
        ActivityDef("HIKE", "등산", minutes = 180, outdoor = true, healthTypes = listOf("HIKING")),
    )

    /** 언어와 상관없이 모든 예시 운동 (기본 규칙용) */
    val all: List<ActivityDef> get() = KO + EXTRA_EN

    /** 고정 일정으로만 넣는 예시 운동 (우선순위·빈 시간 채우기에 기본으로 안 넣음). */
    val fixedOnly = setOf("SWIM_LESSON")

    /** 직접 추가한 운동 id: 겹치지 않게 "custom_1", "custom_2" … */
    fun newId(taken: Collection<String>): String =
        generateSequence(1) { it + 1 }.map { "custom_$it" }.first { it !in taken }

    /** 첫 실행 기본 주 횟수 (예시 값, 질문 화면에서 바꿈) */
    private val DEFAULT_MIN = mapOf("헬스" to 4, "러닝" to 2, "수영" to 2)

    /**
     * 첫 실행 질문에서 운동을 고를 때: 운동 + 기본 규칙(묶음 주 횟수, 부위 주 2회·사이 24시간,
     * 헬스 하체와 러닝이 같이 있으면 "하체 한 날·다음 날 러닝 안 함")을 넣음.
     * resetOrders: 순서를 기본 순서로 다시 잡음 (첫 실행 질문). false 면 지금 순서 끝에 붙임 ('내 규칙')
     */
    fun add(r: Rules, a: ActivityDef, resetOrders: Boolean = true): Rules {
        var out = r.upsertActivity(a)
        val group = Target(group = a.groupName)
        if (out.countRules.none { it.target == group }) out = out.copy(constraints = out.constraints + CountRule(group, DEFAULT_MIN[a.groupName] ?: 2))
        a.parts.forEach { p ->
            val t = Target(activity = a.id, part = p)
            if (out.countRules.none { it.target == t }) out = out.copy(constraints = out.constraints + CountRule(t, 2, 2) + GapRule(t, 24))
        }
        val leg = Target(activity = "GYM", part = Migration.LEG)
        val run = Target(activity = "RUN")
        if (out.activities.any { it.id == "GYM" && Migration.LEG in it.parts } && out.activities.any { it.id == "RUN" } &&
            out.excludeRules.none { it.first == leg && it.then == run }
        ) out = out.copy(constraints = out.constraints + ExcludeRule(leg, run, 1))
        if (resetOrders) return withDefaultOrders(out)
        if (a.id in fixedOnly) return out
        val newSlots = listOf(Target(activity = a.id)) + a.parts.map { Target(activity = a.id, part = it) }
        return out.copy(
            priority = out.priority + newSlots.filter { it !in out.priority },
            fill = out.fill.copy(extraOrder = (out.fill.extraOrder + a.id).distinct()),
        )
    }

    fun remove(r: Rules, id: String): Rules = withDefaultOrders(r.removeActivity(id))

    /**
     * 기본 순서 (12/03 사용자 결정): 최소 횟수·빈 시간 둘 다 야외 운동 → 실내 운동. 그 밖은 사용자가 넣은 규칙대로.
     * 부위 칸(예: 헬스 하체)은 그 운동 바로 앞에 둠 — 운동 칸이 먼저 오면 부위 최소 횟수가 따로 더 들어감.
     * 고정 일정 전용(수영 강습)은 빼둠. 질문 마지막 '순서' 단계와 '내 규칙'에서 바꿀 수 있음.
     */
    fun withDefaultOrders(r: Rules): Rules {
        val acts = r.activities.filter { it.id !in fixedOnly }
        val (outdoor, indoor) = acts.partition { it.outdoor }
        val ordered = outdoor + indoor
        val priority = ordered.flatMap { a -> a.parts.map { Target(activity = a.id, part = it) } + Target(activity = a.id) }
        return r.copy(priority = priority, fill = r.fill.copy(extraOrder = ordered.map { it.id }))
    }
}

/**
 * Health Connect 운동 종류 이름 ↔ 화면 이름. 이름은 ExerciseSessionRecord.EXERCISE_TYPE_ 뒤 부분.
 * 숫자 ↔ 이름 변환은 health/HealthRecords.kt.
 */
object HealthTypes {
    val labels: List<Pair<String, String>> get() = listOf(
        "STRENGTH_TRAINING" to tr("근력 운동", "Strength training"),
        "WEIGHTLIFTING" to tr("웨이트", "Weightlifting"),
        "CALISTHENICS" to tr("맨몸 운동", "Calisthenics"),
        "HIGH_INTENSITY_INTERVAL_TRAINING" to tr("인터벌(HIIT)", "HIIT"),
        "RUNNING" to tr("달리기", "Running"),
        "RUNNING_TREADMILL" to tr("러닝머신", "Treadmill"),
        "SWIMMING_POOL" to tr("수영(실내)", "Swimming (pool)"),
        "SWIMMING_OPEN_WATER" to tr("수영(실외)", "Swimming (open water)"),
        "BIKING" to tr("자전거", "Cycling"),
        "BIKING_STATIONARY" to tr("실내 자전거", "Stationary bike"),
        "HIKING" to tr("등산", "Hiking"),
        "YOGA" to tr("요가", "Yoga"),
        "PILATES" to tr("필라테스", "Pilates"),
        "STRETCHING" to tr("스트레칭", "Stretching"),
        "ELLIPTICAL" to tr("일립티컬", "Elliptical"),
        "ROWING_MACHINE" to tr("로잉머신", "Rowing machine"),
        "STAIR_CLIMBING" to tr("계단 오르기", "Stair climbing"),
        "DANCING" to tr("댄스", "Dancing"),
        "BOXING" to tr("복싱", "Boxing"),
        "MARTIAL_ARTS" to tr("무술", "Martial arts"),
        "BADMINTON" to tr("배드민턴", "Badminton"),
        "TENNIS" to tr("테니스", "Tennis"),
        "TABLE_TENNIS" to tr("탁구", "Table tennis"),
        "SOCCER" to tr("축구", "Soccer"),
        "BASKETBALL" to tr("농구", "Basketball"),
        "GOLF" to tr("골프", "Golf"),
        "OTHER_WORKOUT" to tr("기타 운동", "Other workout"),
    )

    fun label(name: String) = labels.firstOrNull { it.first == name }?.second ?: name
}
