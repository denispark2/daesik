package app.workoutplanner.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.R
import app.workoutplanner.planner.ActivityDef
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Rules

/**
 * 운동 사진 25장 (12/14): 갤럭시워치로 잴 수 있는 운동 종류마다 하나 (기타 운동·걷기·일립티컬 제외).
 * 원본·라이선스(CC0)는 design/exercise-images/README.md. 이름은 Health Connect 운동 종류 (EXERCISE_TYPE_ 뒤 부분).
 *
 * 고르는 순서: ① 삼성헬스 기록이면 워치가 잰 종류 (헬스 칸에 웨이트로 기록 → 웨이트 사진)
 * ② 아니면(계획·직접 입력) 그 운동에 넣어 둔 워치 종류 중 첫 번째 ③ 없으면 같은 묶음(수영 강습 → 수영) ④ 그래도 없으면 사진 없음
 */
object ExerciseImages {
    private val BY_TYPE: Map<String, Int> = mapOf(
        "STRENGTH_TRAINING" to R.drawable.ex_strength,
        "WEIGHTLIFTING" to R.drawable.ex_weight,
        "CALISTHENICS" to R.drawable.ex_body,
        "HIGH_INTENSITY_INTERVAL_TRAINING" to R.drawable.ex_hiit,
        "RUNNING" to R.drawable.ex_run,
        "RUNNING_TREADMILL" to R.drawable.ex_tread,
        "SWIMMING_POOL" to R.drawable.ex_pool,
        "SWIMMING_OPEN_WATER" to R.drawable.ex_open,
        "BIKING" to R.drawable.ex_bike,
        "BIKING_STATIONARY" to R.drawable.ex_stationary,
        "HIKING" to R.drawable.ex_hike,
        "YOGA" to R.drawable.ex_yoga,
        "PILATES" to R.drawable.ex_pilates,
        "STRETCHING" to R.drawable.ex_stretch,
        "ROWING_MACHINE" to R.drawable.ex_rowing,
        "STAIR_CLIMBING" to R.drawable.ex_steps,
        "DANCING" to R.drawable.ex_dance,
        "BOXING" to R.drawable.ex_boxing,
        "MARTIAL_ARTS" to R.drawable.ex_martial,
        "BADMINTON" to R.drawable.ex_badminton,
        "TENNIS" to R.drawable.ex_tennis,
        "TABLE_TENNIS" to R.drawable.ex_table,
        "SOCCER" to R.drawable.ex_soccer,
        "BASKETBALL" to R.drawable.ex_basketball,
        "GOLF" to R.drawable.ex_golf,
    )

    /** 사진이 있는 워치 운동 종류 (테스트·확인용) */
    val types: Set<String> get() = BY_TYPE.keys

    @DrawableRes
    fun of(type: String?): Int? = type?.let { BY_TYPE[it] }

    /** 이 운동(목록의 운동)에 맞는 사진: 넣어 둔 워치 종류 → 같은 묶음의 다른 운동 */
    @DrawableRes
    fun of(rules: Rules, a: ActivityDef?): Int? {
        if (a == null) return null
        a.healthTypes.firstNotNullOfOrNull { BY_TYPE[it] }?.let { return it }
        return rules.activities.filter { it.id != a.id && it.groupName == a.groupName }.flatMap { it.healthTypes }.firstNotNullOfOrNull { BY_TYPE[it] }
    }

    /** 운동 칸·기록 하나의 사진 */
    @DrawableRes
    fun of(rules: Rules, s: PlannedSession): Int? = of(s.record?.type) ?: of(rules, rules.activities.firstOrNull { it.id == s.activity })
}

/** 기록 줄 왼쪽 작은 사진 (시안 manual-thumb: 36dp, 모서리 8, 살짝 어둡게). 사진 없는 운동은 초록 바탕 📝 */
@Composable
fun WorkoutThumb(@DrawableRes id: Int?, size: Int = 36, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Box(modifier.size(size.dp).clip(shape).background(THUMB_BG), contentAlignment = Alignment.Center) {
        if (id == null) Text("📝", fontSize = (size * 0.45f).sp)
        else {
            Image(painterResource(id), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x3B173E32), Color(0x57173E32)))))
        }
    }
}

private val THUMB_BG = Brush.linearGradient(listOf(Color(0xFF2A5847), C.mid), start = Offset(0f, 0f), end = Offset(100f, 120f))
