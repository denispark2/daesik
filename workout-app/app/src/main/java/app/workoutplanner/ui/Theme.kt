package app.workoutplanner.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.planner.PlannedSession

/**
 * 웜 화이트 + 딥그린 (12/08 피그마 의견): 옅은 웜 그레이 바탕, 흰 카드에 얇은 경계선, 초록은 주요 버튼·선택에만.
 * 운동 이름은 진한 글자로 쓰고 운동 색은 작은 점에만 씀. 부위(하체)는 색 대신 배지.
 */
object C {
    val bg = Color(0xFFF6F7F3)
    val card = Color.White
    val ink = Color(0xFF202923)
    val sub = Color(0xFF5F6B64)
    val line = Color(0xFFE3E6DF)
    val run = Color(0xFFC4613C)
    val swim = Color(0xFF2E7DB8)
    val gym = Color(0xFF7558C4)
    val ok = Color(0xFF21654E)
    val okSoft = Color(0xFFE4EEE9)
    val miss = Color(0xFFB93A32)
    val warn = Color(0xFF8F6200)
    val warnSoft = Color(0xFFF8EFD9)
    val soft = Color(0xFFF0F2EC)
}

val CARD_SHAPE = RoundedCornerShape(18.dp)
val ITEM_SHAPE = RoundedCornerShape(10.dp)

/** 예시 운동은 정해진 색, 직접 추가한 운동은 이름으로 고른 색 (같은 이름이면 늘 같은 색). */
private val PALETTE = listOf(Color(0xFF5E7F2F), Color(0xFFB07A10), Color(0xFF1B8585), Color(0xFF806038), Color(0xFF4C68C0), Color(0xFFA04A93))

fun color(s: PlannedSession) = color(s.activity, s.name)
fun color(id: String, name: String = id) = when (id) {
    "RUN" -> C.run
    "GYM" -> C.gym
    "FREE_SWIM", "SWIM_LESSON" -> C.swim
    else -> PALETTE[Math.floorMod(name.hashCode(), PALETTE.size)]
}

/** 운동 색 점 */
@Composable
fun Dot(c: Color, size: Int = 9) = Box(Modifier.size(size.dp).clip(CircleShape).background(c))

/** "● 헬스 [하체]" — 이름은 진하게, 색은 점에만, 부위는 배지 */
@Composable
fun ExerciseName(name: String, part: String?, c: Color, fontSize: Int = 15) = Row(verticalAlignment = Alignment.CenterVertically) {
    Dot(c)
    Text(name, fontSize = fontSize.sp, fontWeight = FontWeight.SemiBold, color = C.ink, modifier = Modifier.padding(start = 8.dp, end = 6.dp))
    if (part != null) Chip(part, C.ink, C.soft)
}

@Composable
fun Title(title: String, sub: String) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 40.dp, bottom = 16.dp)) {
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.ink)
        Spacer(Modifier.height(6.dp))
        Text(sub, fontSize = 13.sp, color = C.sub)
    }
}

@Composable
fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(CARD_SHAPE).background(C.card).border(1.dp, C.line, CARD_SHAPE).padding(16.dp),
        content = content,
    )
}

@Composable
fun Section(text: String) =
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.sub, modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 6.dp))

@Composable
fun Chip(text: String, fg: Color, bg: Color) =
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = fg,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp))

@Composable
fun Why(text: String) =
    Text(text, fontSize = 12.5.sp, color = C.ink, lineHeight = 19.sp,
        modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(ITEM_SHAPE).background(C.soft).padding(horizontal = 12.dp, vertical = 10.dp))

@Composable
fun Pill(text: String, onClick: () -> Unit, ghost: Boolean = false) = Button(
    onClick = onClick,
    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    shape = RoundedCornerShape(12.dp),
    border = if (ghost) BorderStroke(1.dp, C.line) else null,
    colors = ButtonDefaults.buttonColors(containerColor = if (ghost) C.card else C.ok, contentColor = if (ghost) C.ink else Color.White),
) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 4.dp)) }

@Composable
fun Line(left: String, right: String, rightColor: Color = C.ok) = Row(
    Modifier.fillMaxWidth().padding(vertical = 10.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(left, fontSize = 13.5.sp, color = C.ink, modifier = Modifier.weight(1f))
    Text(right, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = rightColor)
}
