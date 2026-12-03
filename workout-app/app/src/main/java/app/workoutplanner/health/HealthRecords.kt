package app.workoutplanner.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.activityForHealthType
import app.workoutplanner.planner.WorkoutRecord
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Health Connect 운동 기록 읽기 (갤럭시 워치 → 삼성헬스 → Health Connect). 폰 안에서만 처리.
 * 판정(함·바꿔서 함·안 함)은 :planner 의 RecordMatcher.
 */
object HealthRecords {
    val PERMISSIONS = setOf(HealthPermission.getReadPermission(ExerciseSessionRecord::class))

    fun available(ctx: Context) = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(ctx: Context): Boolean {
        if (!available(ctx)) return false
        return HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions().containsAll(PERMISSIONS)
    }

    /** 기간 안의 운동 기록. 권한·앱이 없으면 null (= 확인 못 함). 운동 종류는 규칙의 운동 목록(healthTypes)으로 맞춤. */
    suspend fun read(ctx: Context, from: LocalDateTime, to: LocalDateTime, rules: Rules): List<WorkoutRecord>? {
        if (!granted(ctx)) return null
        val zone = ZoneId.systemDefault()
        val res = HealthConnectClient.getOrCreate(ctx).readRecords(
            ReadRecordsRequest(
                ExerciseSessionRecord::class,
                timeRangeFilter = TimeRangeFilter.between(from.atZone(zone).toInstant(), to.atZone(zone).toInstant()),
            ),
        )
        return res.records.map {
            WorkoutRecord(
                activity = nameOf(it.exerciseType)?.let { n -> rules.activityForHealthType(n) },
                start = LocalDateTime.ofInstant(it.startTime, zone),
                end = LocalDateTime.ofInstant(it.endTime, zone),
            )
        }
    }

    /**
     * Health Connect 운동 종류 숫자 → 이름 (운동 목록의 healthTypes 와 같은 이름). 표에 없는 종류(걷기 등)는 null → 계획과 비교 안 함.
     * 삼성헬스 '헬스(15002)'가 Health Connect 에서 어떤 종류로 오는지는 3단계 실기기에서 확인 필요.
     */
    fun nameOf(type: Int): String? = TYPES[type]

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
    )
}
