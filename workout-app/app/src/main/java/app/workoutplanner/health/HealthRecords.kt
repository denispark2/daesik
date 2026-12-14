package app.workoutplanner.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.SleepNight
import app.workoutplanner.planner.activityForRecord
import app.workoutplanner.planner.partForRecord
import app.workoutplanner.planner.WorkoutRecord
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Health Connect 운동 기록 읽기 (갤럭시 워치 → 삼성헬스 → Health Connect). 폰 안에서만 처리.
 * 앱 기록과 맞추기(추가·수정·삭제)는 :planner 의 RecordMatcher.sync.
 */
object HealthRecords {
    private val READ = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    private const val BACKGROUND = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
    /** 잠 기록 (12/14: 잠이 평소보다 적은 날 쉬기 권유). 연결 상태(Link)에는 안 넣음 → 운동 기록만 허용해도 '연결됨' */
    val SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)

    /** 요청할 권한. 폰이 지원하면 앱을 안 열어도 읽기(운동 끝난 뒤 자동 확인)까지 */
    fun permissions(ctx: Context): Set<String> {
        val background = runCatching {
            HealthConnectClient.getOrCreate(ctx).features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)
        return if (background) setOf(READ, BACKGROUND, SLEEP) else setOf(READ, SLEEP)
    }

    /** 잠 기록을 읽을 수 있는지 */
    suspend fun sleepAllowed(ctx: Context): Boolean = available(ctx) &&
        runCatching { SLEEP in HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions() }.getOrDefault(false)

    /**
     * 기간 안의 잠 기록. 깬 시간(깸·침대 밖)은 뺌. 권한이 없거나 읽다가 실패하면 null (= 권유 안 함).
     * 삼성헬스 수면 점수는 Health Connect 로 안 넘어와서 잔 시간만 봄.
     */
    suspend fun readSleep(ctx: Context, from: LocalDateTime, to: LocalDateTime): List<SleepNight>? {
        if (!sleepAllowed(ctx)) return null
        val zone = ZoneId.systemDefault()
        return runCatching {
            val client = HealthConnectClient.getOrCreate(ctx)
            val all = mutableListOf<SleepSessionRecord>()
            var page: String? = null
            do {
                val res = client.readRecords(
                    ReadRecordsRequest(
                        SleepSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(from.atZone(zone).toInstant(), to.atZone(zone).toInstant()),
                        pageToken = page,
                    ),
                )
                all += res.records
                page = res.pageToken
            } while (!page.isNullOrEmpty())
            all.map { r ->
                val awake = r.stages.filter { it.stage in AWAKE }.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                SleepNight(LocalDateTime.ofInstant(r.endTime, zone), (Duration.between(r.startTime, r.endTime).toMinutes() - awake).toInt())
            }
        }.getOrNull()
    }

    private val AWAKE = setOf(SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED)

    fun available(ctx: Context) = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE

    /** NO_APP = Health Connect 없음, OFF = 권한 없음, PARTIAL = 앱을 열 때만 읽음, ON = 자동 확인까지 */
    enum class Link { NO_APP, OFF, PARTIAL, ON }

    suspend fun link(ctx: Context): Link {
        if (!available(ctx)) return Link.NO_APP
        val have = runCatching { HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
        return when {
            READ !in have -> Link.OFF
            have.containsAll(permissions(ctx) - SLEEP) -> Link.ON
            else -> Link.PARTIAL
        }
    }

    private suspend fun granted(ctx: Context) = link(ctx).let { it == Link.ON || it == Link.PARTIAL }

    /**
     * 기간 안의 운동 기록 전부. 권한·앱이 없거나 읽다가 실패하면 null 또는 예외 (= 확인 못 함. 빈 목록 = 기록이 정말 없음).
     * 일부만 읽으면 나머지를 '지운 기록'으로 잘못 보므로 끝 쪽까지 다 읽음.
     */
    suspend fun read(ctx: Context, from: LocalDateTime, to: LocalDateTime, rules: Rules): List<WorkoutRecord>? {
        if (!granted(ctx)) return null
        val zone = ZoneId.systemDefault()
        val client = HealthConnectClient.getOrCreate(ctx)
        val all = mutableListOf<ExerciseSessionRecord>()
        var page: String? = null
        do {
            val res = client.readRecords(
                ReadRecordsRequest(
                    ExerciseSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(from.atZone(zone).toInstant(), to.atZone(zone).toInstant()),
                    pageToken = page,
                ),
            )
            all += res.records
            page = res.pageToken
        } while (!page.isNullOrEmpty())
        // 걷기·일립티컬은 아예 안 읽음 (전에 연동한 기록도 이번 맞추기에서 빠져 취소됨)
        return all.filter { nameOf(it.exerciseType) !in IGNORED }.map {
            val activity = rules.activityForRecord(nameOf(it.exerciseType), it.title)
            // 부위: 기록 제목(벤치프레스 등)·세부 종목(BENCH_PRESS 등)으로
            val names = listOfNotNull(it.title, it.notes) + it.segments.mapNotNull { g -> SEGMENTS[g.segmentType] }
            WorkoutRecord(
                id = it.metadata.id,
                activity = activity,
                part = rules.partForRecord(activity, names),
                start = LocalDateTime.ofInstant(it.startTime, zone),
                end = LocalDateTime.ofInstant(it.endTime, zone),
                type = nameOf(it.exerciseType) ?: "TYPE_${it.exerciseType}",
            )
        }
    }

    /**
     * Health Connect 운동 종류 숫자 → 이름 (운동 목록의 healthTypes 와 같은 이름). 표에 없는 종류(걷기 등)는 null → 계획과 비교 안 함.
     * 삼성헬스 '헬스(15002)'가 Health Connect 에서 어떤 종류로 오는지는 3단계 실기기에서 확인 필요.
     */
    fun nameOf(type: Int): String? = TYPES[type]

    /** 부위를 알아볼 세부 종목 (Health Connect 세그먼트) */
    private val SEGMENTS: Map<Int, String> = mapOf(
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_PRESS to "BENCH_PRESS",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_DEADLIFT to "DEADLIFT",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LEG_PRESS to "LEG_PRESS",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_BARBELL_SHOULDER_PRESS to "SHOULDER_PRESS",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LAT_PULL_DOWN to "LAT_PULL_DOWN",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_SQUAT to "SQUAT",
        ExerciseSegment.EXERCISE_SEGMENT_TYPE_LUNGE to "LUNGE",
    )

    /**
     * 운동으로 안 세는 종류: 읽을 때 무조건 뺌.
     * 일립티컬 = 걷기가 일립티컬로 잘못 기록된 것 (12/13 사용자 확인). 운동 목록에 일립티컬을 넣어도 안 셈
     */
    val IGNORED = setOf("WALKING", "WHEELCHAIR", "ELLIPTICAL")

    private val TYPES: Map<Int, String> = mapOf(
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING to "STRENGTH_TRAINING",
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING to "WEIGHTLIFTING",
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS to "CALISTHENICS",
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING to "HIGH_INTENSITY_INTERVAL_TRAINING",
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING to "RUNNING",
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL to "RUNNING_TREADMILL",
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL to "SWIMMING_POOL",
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER to "SWIMMING_OPEN_WATER",
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING to "BIKING",
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY to "BIKING_STATIONARY",
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING to "HIKING",
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA to "YOGA",
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES to "PILATES",
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING to "STRETCHING",
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL to "ELLIPTICAL",
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE to "ROWING_MACHINE",
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING to "STAIR_CLIMBING",
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING to "DANCING",
        ExerciseSessionRecord.EXERCISE_TYPE_BOXING to "BOXING",
        ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS to "MARTIAL_ARTS",
        ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON to "BADMINTON",
        ExerciseSessionRecord.EXERCISE_TYPE_TENNIS to "TENNIS",
        ExerciseSessionRecord.EXERCISE_TYPE_TABLE_TENNIS to "TABLE_TENNIS",
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER to "SOCCER",
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL to "BASKETBALL",
        ExerciseSessionRecord.EXERCISE_TYPE_GOLF to "GOLF",
        ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT to "OTHER_WORKOUT",
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING to "WALKING",
        ExerciseSessionRecord.EXERCISE_TYPE_WHEELCHAIR to "WHEELCHAIR",
    )
}
