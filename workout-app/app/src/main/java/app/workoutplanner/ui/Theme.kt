package app.workoutplanner.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.tr

/**
 * 색·모서리·글자 크기는 12/14 최종 시안(design/운동플래너_최종_시안.html) 그대로. 글꼴만 폰 기본 글꼴.
 * 웜 화이트 바탕(오른쪽 위 연두빛)에 얇은 테두리 흰 카드, 강조 카드는 연두 그러데이션. 다음 운동 카드만 진녹색 + 운동 사진 + 연두 버튼.
 */
object C {
    val bg = Color(0xFFF6F7F3)
    val card = Color.White
    val ink = Color(0xFF202E28)
    val sub = Color(0xFF56665D)
    /** 하단 바 안 고른 탭, 플랜 보조 글자 */
    val sub2 = Color(0xFF66736B)
    val line = Color(0xFFE0E6DE)
    /** 안 고른 버튼 테두리, 아직 안 한 단계 */
    val edge = Color(0xFFD9E1D6)
    val run = Color(0xFF8D5D42)
    val runSoft = Color(0xFFF4ECE5)
    val swim = Color(0xFF3D6283)
    val gym = Color(0xFF496A59)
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
    /** 연두 바탕 (칩·선택), 아주 연한 바탕 (진행 막대 바탕·피드백 카드) */
    val mint = Color(0xFFE8F1E3)
    val tint = Color(0xFFEFF3EC)
    val mid = Color(0xFF477A61)
    val bar = Color(0xFF68917A)
    /** 강조 카드 글자·테두리 */
    val onHighlight = Color(0xFF224B39)
    val highlightEdge = Color(0xFFC8DCCB)
    val forest = Color(0xFF326652)
}

/** 강조 카드 (주간 목표·기록 요약·플랜 칸): 123° 연두 그러데이션 */
val HIGHLIGHT: Brush = Brush.linearGradient(
    0.06f to Color(0xFFF2F7EF), 0.57f to Color(0xFFE7F1E7), 1f to Color(0xFFDCECDF),
    start = Offset(0f, 0f), end = Offset(1000f, 650f),
)

/** 진행 막대: 왼쪽 연하게 → 오른쪽 진하게 */
val BAR_FILL: Brush = Brush.horizontalGradient(listOf(C.bar, C.mid))

val CARD_SHAPE = RoundedCornerShape(15.dp)
val PANEL_SHAPE = RoundedCornerShape(14.dp)
val ITEM_SHAPE = RoundedCornerShape(11.dp)
val BUTTON_SHAPE = RoundedCornerShape(9.dp)

/** 운동 앞 그림 (시안: 러닝 🏃, 수영 🏊, 헬스 🏋️). 다른 운동은 없음 */
fun emojiOf(id: String, group: String? = null): String? = when {
    id == "RUN" || group == "러닝" -> "🏃"
    id == "GYM" || group == "헬스" -> "🏋️"
    id == "FREE_SWIM" || id == "SWIM_LESSON" || group == "수영" -> "🏊"
    else -> null
}

/** 연두 그러데이션 강조 카드 */
@Composable
fun HighlightCard(modifier: Modifier = Modifier, shape: RoundedCornerShape = CARD_SHAPE, padding: androidx.compose.foundation.layout.PaddingValues = PaddingValues(horizontal = 13.dp, vertical = 11.dp), content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(shape).background(HIGHLIGHT).border(1.dp, C.highlightEdge, shape).padding(padding), content = content,
)

/** 안내 글: 줄을 낱말 단위로 바꿈 (「잘했어/요」 방지, 12/22). 안드로이드의 낱말 줄바꿈은 한국어에 안 먹혀서 글자 사이에 안 보이는 '붙임표'를 넣음. 읽어 주기에는 원래 글 */
@Composable
fun Prose(text: String, fontSize: TextUnit, color: Color, modifier: Modifier = Modifier, textAlign: TextAlign? = null) =
    Text(text.replace(IN_WORD, "\u2060"), fontSize = fontSize, color = color, textAlign = textAlign, modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) })
private val IN_WORD = Regex("(?<=[가-힣0-9])(?=[가-힣])")

/** 글씨 크기만큼 넓어지는 칸 (큰 글씨에서 「09:0/0」처럼 깨지지 않게) */
@Composable
fun wide(dp: Int): Dp = dp.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)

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

/** 누르는 아이콘: 그림은 작아도 누르는 자리는 48dp. shift = 그림이 본문 끝에 맞도록 옆으로 미는 만큼, slim = 줄 높이는 26dp만 차지 */
@Composable
fun GlyphButton(@DrawableRes id: Int, label: String, tint: Color = Color.Unspecified, enabled: Boolean = true, shift: Int = 0, slim: Boolean = false, onClick: () -> Unit) =
    Box(Modifier.offset(x = shift.dp).size(48.dp, if (slim) 26.dp else 48.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.requiredSize(48.dp).clip(CircleShape).clickable(enabled, onClickLabel = label, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
            Glyph(id, tint, label = label)
        }
    }

/** 창 안 내용: 길면 스크롤하고, 아래에 더 있는 동안 알려 줌 (큰 글씨에서 마지막 칸을 못 보고 저장하지 않게, 12/22) */
@Composable
fun ColumnScope.DialogScroll(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.weight(1f, fill = false).heightIn(max = 480.dp).verticalScroll(scroll), content = content)
    if (scroll.canScrollForward) Text(tr("↓ 아래에 더 있어요", "↓ More below"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.ok, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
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

/** 화면 제목 32sp (플랜만 28sp). action = 오른쪽 위 (종 아이콘, 「조건 수정」) */
@Composable
fun Title(title: String, sub: String, size: Int = 32, action: @Composable () -> Unit = {}) {
    Column(Modifier.padding(top = 10.dp, bottom = if (size < 32) 15.dp else 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, letterSpacing = (if (size < 32) -0.035 else -0.06).em, lineHeight = 1.17.em, modifier = Modifier.weight(1f))
            action()
        }
        Prose(sub, 13.sp, C.sub, modifier = Modifier.padding(top = if (size < 32) 4.dp else 8.dp))
    }
}

/** 작은 제목 17sp + 오른쪽 누르는 글자 (「기록 보기 →」) 또는 단위 글자 */
@Composable
fun Heading(text: String, fontSize: Int = 17, action: String? = null, unit: String? = null, onClick: () -> Unit = {}) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = fontSize.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, letterSpacing = (-0.035).em, modifier = Modifier.weight(1f))
        if (action != null) LinkText(action, 12, weight = FontWeight.Bold, onClick = onClick)
        if (unit != null) Text(unit, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = C.sub)
    }

@Composable
fun LinkText(text: String, fontSize: Int = 13, color: Color = C.ok, weight: FontWeight = FontWeight.Medium, onClick: () -> Unit) = Text(
    text, fontSize = fontSize.sp, fontWeight = weight, color = color,
    modifier = Modifier.clip(ITEM_SHAPE).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
)

/** 흰 카드: 얇은 테두리, 모서리 15 */
@Composable
fun Card(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(CARD_SHAPE).background(C.card).border(1.dp, C.line, CARD_SHAPE).padding(horizontal = 16.dp, vertical = 14.dp), content = content)

/** 창 제목 (모든 창이 같은 글씨) */
@Composable
fun DialogTitle(text: String) = Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold)

@Composable
fun Section(text: String) = Text(text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, letterSpacing = (-0.035).em)

@Composable
fun Chip(text: String, fg: Color, bg: Color) =
    Text(text, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(bg).padding(horizontal = 6.dp, vertical = 2.dp))

@Composable
fun Why(text: String) =
    Prose(text, 12.sp, C.ink,
        modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(ITEM_SHAPE).background(C.soft).padding(12.dp))

@Composable
fun Pill(text: String, onClick: () -> Unit, ghost: Boolean = false, modifier: Modifier = Modifier.padding(top = 8.dp), enabled: Boolean = true) = Button(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.fillMaxWidth().heightIn(min = 42.dp),
    shape = BUTTON_SHAPE,
    border = if (ghost) BorderStroke(1.dp, C.line) else null,
    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
    colors = ButtonDefaults.buttonColors(containerColor = if (ghost) C.card else C.ok, contentColor = if (ghost) C.ok else Color.White),
) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold) }

/** 작은 버튼 (「시간 변경」「오늘은 쉬기」): 글자만큼만, 흰 바탕 + 테두리 */
@Composable
fun SmallButton(text: String, onClick: () -> Unit) = Text(
    text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.ok,
    modifier = Modifier.heightIn(min = 32.dp).clip(BUTTON_SHAPE).background(C.card).border(1.dp, C.line, BUTTON_SHAPE)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp),
)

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
