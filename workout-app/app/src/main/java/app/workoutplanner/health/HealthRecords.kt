package app.workoutplanner.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.workoutplanner.planner.Activity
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

    /** 기간 안의 운동 기록. 권한·앱이 없으면 null (= 확인 못 함). */
    suspend fun read(ctx: Context, from: LocalDateTime, to: LocalDateTime): List<WorkoutRecord>? {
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
                activity = activityOf(it.exerciseType),
                start = LocalDateTime.ofInstant(it.startTime, zone),
                end = LocalDateTime.ofInstant(it.endTime, zone),
            )
        }
    }

    /**
     * Health Connect 운동 종류 → 헬스·러닝·수영. 걷기 등은 null (계획과 비교 안 함).
     * 삼성헬스 '헬스(15002)'가 Health Connect 에서 어떤 종류로 오는지는 3단계 실기기에서 확인 필요.
     */
    fun activityOf(type: Int): Activity? = when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> Activity.RUN
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> Activity.FREE_SWIM
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> Activity.GYM
        else -> null
    }
}
