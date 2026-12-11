package app.workoutplanner.data

import app.workoutplanner.planner.ActivityDef
import app.workoutplanner.planner.CountRule
import app.workoutplanner.planner.FixedSession
import app.workoutplanner.planner.GapRule
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Target
import app.workoutplanner.planner.countRules
import app.workoutplanner.planner.isKorean
import app.workoutplanner.planner.removeActivity
import app.workoutplanner.planner.tr
import app.workoutplanner.planner.upsertActivity
import app.workoutplanner.planner.withoutParts

/**
 * 첫 실행 질문의 "운동 목록에서 고르기" 예시 운동. 고르면 규칙의 운동 목록에 복사됨 (그 뒤엔 사용자가 수정).
 * 헬스·러닝·자유수영·수영 강습 id 는 예전 저장 모양과 같게 둠 (예전 규칙을 바꿔 읽어도 같은 운동).
 * 기본 1회 시간: 등산(180분) 빼고 모두 60분 (12/03 사용자 결정)
 * 영어 화면(12/09 사용자 결정): 수영이 흔하지 않아서 삼성헬스 기본 운동(자동 감지 운동: 걷기·달리기, 자전거, 일립티컬,
 * 로잉머신, 수영) 중에서 고름. 걷기는 운동 횟수에 안 세서 뺌, 근력 운동(헬스)은 둠.
 */
object Catalog {
    val presets: List<ActivityDef> get() = if (isKorean) KO else KO.filter { it.id in EN }.sortedBy { EN.indexOf(it.id) } + EXTRA_EN

    private val EN = listOf("GYM", "RUN", "BIKE", "FREE_SWIM")
    private val EXTRA_EN = listOf(
        ActivityDef("ELLIPTICAL", "일립티컬", minutes = 60, healthTypes = listOf("ELLIPTICAL")),
        ActivityDef("ROWING", "로잉머신", minutes = 60, healthTypes = listOf("ROWING_MACHINE")),
    )

    private val KO: List<ActivityDef> = listOf(
        GYM,
        ActivityDef("RUN", "러닝", minutes = 60, outdoor = true, healthTypes = listOf("RUNNING", "RUNNING_TREADMILL")),
        ActivityDef("FREE_SWIM", "자유수영", group = "수영", minutes = 60, healthTypes = listOf("SWIMMING_POOL", "SWIMMING_OPEN_WATER")),
        ActivityDef("SWIM_LESSON", "수영 강습", group = "수영", minutes = 60),
        ActivityDef("HIKE", "등산", minutes = 180, outdoor = true, healthTypes = listOf("HIKING")),
        ActivityDef("YOGA", "요가", minutes = 60, healthTypes = listOf("YOGA")),
        ActivityDef("PILATES", "필라테스", minutes = 60, healthTypes = listOf("PILATES")),
        ActivityDef("BIKE", "자전거", minutes = 60, outdoor = true, healthTypes = listOf("BIKING")),
    )

    /** 헬스 (12/11 사용자 결정): 부위로 안 나눔. 삼성헬스 '기구 운동' 등 근력 기록은 모두 헬스 하나로 셈 */
    val GYM: ActivityDef get() = ActivityDef("GYM", "헬스", minutes = 60, healthTypes = listOf("STRENGTH_TRAINING", "WEIGHTLIFTING"))

    /** 계획에 안 넣고 기록만 세는 운동 (12/10: 등산은 따로 계획 없음, 기록 읽고 반영) */
    val recordOnly = setOf("HIKE")

    /** 언어와 상관없이 모든 예시 운동 (기본 규칙용) */
    val all: List<ActivityDef> get() = KO + EXTRA_EN

    /** 고정 일정으로만 넣는 예시 운동 (우선순위·빈 시간 채우기에 기본으로 안 넣음). */
    val fixedOnly = setOf("SWIM_LESSON")

    /** 직접 추가한 운동 id: 겹치지 않게 "custom_1", "custom_2" … */
    fun newId(taken: Collection<String>): String =
        generateSequence(1) { it + 1 }.map { "custom_$it" }.first { it !in taken }

    /** 첫 실행 기본 주 횟수 (예시 값, 질문 화면에서 바꿈) */
    private val DEFAULT_MIN = mapOf("헬스" to 5, "러닝" to 1, "수영" to 2)

    /**
     * 첫 실행 질문에서 운동을 고를 때: 운동 + 기본 규칙(묶음 주 횟수, 부위를 나눈 운동이면 부위 주 2회·사이 24시간)을 넣음.
     * resetOrders: 순서를 기본 순서로 다시 잡음 (첫 실행 질문). false 면 지금 순서 끝에 붙임 ('내 규칙')
     */
    fun add(r: Rules, a: ActivityDef, resetOrders: Boolean = true): Rules {
        var out = r.upsertActivity(a)
        val group = Target(group = a.groupName)
        if (a.id !in recordOnly && out.countRules.none { it.target == group }) out = out.copy(constraints = out.constraints + CountRule(group, DEFAULT_MIN[a.groupName] ?: 2))
        a.parts.forEach { p ->
            val t = Target(activity = a.id, part = p)
            if (out.countRules.none { it.target == t }) out = out.copy(constraints = out.constraints + CountRule(t, 2, 2) + GapRule(t, 24))
        }
        if (resetOrders) return withDefaultOrders(out)
        if (a.id in fixedOnly || a.id in recordOnly) return out
        val newSlots = listOf(Target(activity = a.id)) + a.parts.filter { p -> out.countRules.any { it.target.part == p } }.map { Target(activity = a.id, part = it) }
        return out.copy(
            priority = out.priority + newSlots.filter { it !in out.priority },
            fill = out.fill.copy(extraOrder = (out.fill.extraOrder + a.id).distinct()),
        )
    }

    /**
     * 12/10 주 운동 설정을 이미 저장된 규칙에 한 번 반영 (앱 업데이트 뒤 처음 열 때).
     * 러닝 주 1회 이상, 등산은 기록만,
     * 수영 강습 수·금 19:00 (12/15부터. 고정 일정 = 모든 규칙보다 우선).
     * 헬스 부위 나누기는 12/11에 없앰 (unifyGym).
     */
    fun upgrade1210(r0: Rules): Rules {
        var r = r0
        if (r.activities.none { it.id == "GYM" }) r = r.upsertActivity(GYM)
        if (r.countRules.none { it.target.group == "헬스" && it.target.part == null }) r = r.copy(constraints = r.constraints + CountRule(Target(group = "헬스"), 5))
        if (r.activities.none { it.id == "RUN" }) r = add(r, KO.first { it.id == "RUN" }, resetOrders = false)
        val run = Target(group = r.activities.first { it.id == "RUN" }.groupName)
        val oldRun = r.countRules.firstOrNull { it.target == run }
        r = r.copy(constraints = r.constraints.filterNot { it === oldRun } + CountRule(run, 1, oldRun?.max))
        // 등산: 기록만
        if (r.activities.none { it.id == "HIKE" }) r = r.upsertActivity(KO.first { it.id == "HIKE" })
        val hike = r.activities.first { it.id == "HIKE" }
        r = r.copy(
            constraints = r.constraints.filterNot { c -> c.targets.any { it.activity == "HIKE" || (it.group == hike.groupName && r.activities.count { a -> a.groupName == hike.groupName } == 1) } },
            priority = r.priority.filterNot { it.activity == "HIKE" || it.group == hike.groupName },
            fill = r.fill.copy(extraOrder = r.fill.extraOrder - "HIKE"),
        )
        // 수영: 강습 수·금 19:00 (12/15부터), 나머지는 자유수영
        val pool = r.activities.firstOrNull { it.group == "수영" }?.facility
        listOf("FREE_SWIM", "SWIM_LESSON").forEach { id -> if (r.activities.none { it.id == id }) r = r.upsertActivity(KO.first { it.id == id }.copy(facility = pool)) }
        val from = java.time.LocalDate.of(2026, 12, 15)
        r = r.copy(fixed = r.fixed.filterNot { it.activity == "SWIM_LESSON" } +
            listOf(java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.FRIDAY).map { FixedSession("SWIM_LESSON", it, java.time.LocalTime.of(19, 0), 60, "강습", from) })
        if (r.countRules.none { it.target.group == "수영" }) r = r.copy(constraints = r.constraints + CountRule(Target(group = "수영"), 2))
        return r
    }

    /** 12/11 헬스 통합을 이미 저장된 규칙에 한 번 반영: 부위·하체 규칙·번갈아 하기를 빼고 헬스 하나로 (주 횟수는 그대로) */
    fun unifyGym(r0: Rules): Rules {
        val r = r0.withoutParts("GYM")
        if (r.activities.none { it.id == "GYM" } || r.priority.any { it.activity == "GYM" || it.group == "헬스" }) return r
        return r.copy(priority = r.priority + Target(activity = "GYM"))
    }

    fun remove(r: Rules, id: String): Rules = withDefaultOrders(r.removeActivity(id))

    /**
     * 기본 순서 (12/03 사용자 결정): 최소 횟수·빈 시간 둘 다 야외 운동 → 실내 운동. 그 밖은 사용자가 넣은 규칙대로.
     * 부위를 나눈 운동의 부위 칸은 그 운동 바로 앞에 둠 — 운동 칸이 먼저 오면 부위 최소 횟수가 따로 더 들어감.
     * 고정 일정 전용(수영 강습)은 빼둠. 질문 마지막 '순서' 단계와 '내 규칙'에서 바꿀 수 있음.
     */
    fun withDefaultOrders(r: Rules): Rules {
        val acts = r.activities.filter { it.id !in fixedOnly && it.id !in recordOnly }
        val (outdoor, indoor) = acts.partition { it.outdoor }
        val ordered = outdoor + indoor
        // 부위 칸은 횟수 규칙이 있는 부위만
        val priority = ordered.flatMap { a -> a.parts.filter { p -> r.countRules.any { it.target.activity == a.id && it.target.part == p } }.map { Target(activity = a.id, part = it) } + Target(activity = a.id) }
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
