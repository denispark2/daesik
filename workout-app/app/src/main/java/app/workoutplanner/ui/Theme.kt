package app.workoutplanner.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.shownName

/**
 * 색·모서리·글자 크기는 피그마 디자인 그대로 (12/08). 글꼴만 폰 기본 글꼴.
 * 웜 화이트 바탕에 경계선 없는 흰 카드, 딥그린은 주요 버튼·선택에만. 다음 운동 카드만 진녹색 + 연두 버튼.
 */
object C {
    val bg = Color(0xFFF6F7F3)
    val card = Color.White
    val ink = Color(0xFF202E28)
    val sub = Color(0xFF66736B)
    val line = Color(0xFFE0E6DE)
    /** 안 고른 버튼 테두리, 아직 안 한 단계 */
    val edge = Color(0xFFD9E1D6)
    val run = Color(0xFFB85E3E)
    val runSoft = Color(0xFFF8EDE7)
    val swim = Color(0xFF35779D)
    val gym = Color(0xFF7558A7)
    val ok = Color(0xFF235D48)
    val okSoft = Color(0xFFE9EFE5)
    val miss = Color(0xFFB93A32)
    val warn = Color(0xFF896022)
    val warnSoft = Color(0xFFF4EDDC)
    val soft = Color(0xFFF0F2EC)
    /** 다음 운동 카드 */
    val deep = Color(0xFF173E32)
    val deepSub = Color(0xFFC4D9CB)
    val lime = Color(0xFFD8EDAA)
}

val CARD_SHAPE = RoundedCornerShape(20.dp)
val PANEL_SHAPE = RoundedCornerShape(14.dp)
val ITEM_SHAPE = RoundedCornerShape(11.dp)

/** 창·버튼까지 같은 초록으로 (안 정하면 기본 보라색). 줄 간격 1.45 */
@Composable
fun WorkoutTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = lightColorScheme(
        primary = C.ok, onPrimary = Color.White, surface = C.card, onSurface = C.ink, onSurfaceVariant = C.ink,
        surfaceContainerHigh = C.card, surfaceContainerHighest = C.card, outline = C.edge, outlineVariant = C.line, error = C.miss,
    ),
) {
    // 글자 색은 LocalContentColor 로 (TextStyle 에 넣으면 초록 버튼 안 흰 글자까지 덮음)
    CompositionLocalProvider(LocalTextStyle provides TextStyle(lineHeight = 1.45.em), LocalContentColor provides C.ink, content = content)
}

/** 예시 운동은 정해진 색, 직접 추가한 운동은 이름으로 고른 색 (같은 이름이면 늘 같은 색). */
private val PALETTE = listOf(Color(0xFF5E7F2F), Color(0xFFB07A10), Color(0xFF1B8585), Color(0xFF806038), Color(0xFF4C68C0), Color(0xFFA04A93))

fun color(s: PlannedSession) = color(s.activity, s.name)
fun color(id: String, name: String = id) = when (id) {
    "RUN" -> C.run
    "GYM" -> C.gym
    "FREE_SWIM", "SWIM_LESSON" -> C.swim
    else -> PALETTE[Math.floorMod(name.hashCode(), PALETTE.size)]
}

/** 피그마 아이콘 (res/drawable). tint 를 안 주면 원래 색 */
@Composable
fun Glyph(@DrawableRes id: Int, tint: Color = Color.Unspecified, modifier: Modifier = Modifier, label: String? = null) =
    Icon(painterResource(id), label, modifier, tint)

/** 누르는 아이콘: 그림은 작아도 누르는 자리는 44dp. shift = 그림이 본문 끝에 맞도록 옆으로 미는 만큼 */
@Composable
fun GlyphButton(@DrawableRes id: Int, label: String, tint: Color = Color.Unspecified, enabled: Boolean = true, shift: Int = 0, onClick: () -> Unit) =
    Box(Modifier.offset(x = shift.dp).size(44.dp).clip(CircleShape).clickable(enabled, onClickLabel = label, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Glyph(id, tint, label = label)
    }

/** 운동 색 점 */
@Composable
fun Dot(c: Color, size: Int = 6) = Box(Modifier.size(size.dp).clip(CircleShape).background(c))

/** "● 헬스 [하체]" — 이름은 진하게, 색은 점에만, 부위는 배지 */
@Composable
fun ExerciseName(name: String, part: String?, c: Color, fontSize: Int = 15) = Row(verticalAlignment = Alignment.CenterVertically) {
    Dot(c, 8)
    Text(shownName(name), fontSize = fontSize.sp, fontWeight = FontWeight.Medium, color = C.ink, modifier = Modifier.padding(start = 8.dp, end = 6.dp))
    if (part != null) Chip(shownName(part), C.ink, C.soft)
}

/** 화면 제목. action = 오른쪽 위 (종 아이콘, 「조건 수정」) */
@Composable
fun Title(title: String, sub: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.padding(top = 14.dp, bottom = 22.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.weight(1f))
            action()
        }
        Text(sub, fontSize = 13.sp, color = C.sub, modifier = Modifier.padding(top = 4.dp))
    }
}

/** 작은 제목 + 오른쪽 누르는 글자 */
@Composable
fun Heading(text: String, fontSize: Int = 18, action: String? = null, onClick: () -> Unit = {}) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = fontSize.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.weight(1f))
        if (action != null) LinkText(action, 12, onClick = onClick)
    }

@Composable
fun LinkText(text: String, fontSize: Int = 13, color: Color = C.ok, weight: FontWeight = FontWeight.Medium, onClick: () -> Unit) = Text(
    text, fontSize = fontSize.sp, fontWeight = weight, color = color,
    modifier = Modifier.clip(ITEM_SHAPE).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
)

@Composable
fun Card(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(CARD_SHAPE).background(C.card).padding(20.dp), content = content)

/** 창 제목 (모든 창이 같은 글씨) */
@Composable
fun DialogTitle(text: String) = Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold)

@Composable
fun Section(text: String) = Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.ink)

@Composable
fun Chip(text: String, fg: Color, bg: Color) =
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = fg,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 3.dp))

@Composable
fun Why(text: String) =
    Text(text, fontSize = 12.sp, color = C.ink,
        modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(ITEM_SHAPE).background(C.soft).padding(12.dp))

@Composable
fun Pill(text: String, onClick: () -> Unit, ghost: Boolean = false, modifier: Modifier = Modifier.padding(top = 8.dp), enabled: Boolean = true) = Button(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.fillMaxWidth(),
    shape = PANEL_SHAPE,
    border = if (ghost) BorderStroke(1.dp, C.edge) else null,
    contentPadding = PaddingValues(15.dp),
    colors = ButtonDefaults.buttonColors(containerColor = if (ghost) C.card else C.ok, contentColor = if (ghost) C.ink else Color.White),
) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold) }

@Composable
fun Line(left: String, right: String, rightColor: Color = C.ok) = Row(
    Modifier.fillMaxWidth().padding(vertical = 10.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(left, fontSize = 13.sp, color = C.ink, modifier = Modifier.weight(1f))
    Text(right, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = rightColor)
}

/** 켜고 끄기 42×24 */
@Composable
fun OnOff(on: Boolean, label: String, onChange: (Boolean) -> Unit) = Box(
    Modifier.clip(CircleShape).toggleable(on, role = Role.Switch, onValueChange = onChange).semantics { contentDescription = label }
        .padding(vertical = 10.dp).size(42.dp, 24.dp).clip(CircleShape).background(if (on) C.ok else C.edge).padding(3.dp),
    contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
) { Box(Modifier.size(18.dp).clip(CircleShape).background(Color.White)) }
