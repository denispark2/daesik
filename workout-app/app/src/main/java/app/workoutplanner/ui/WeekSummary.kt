package app.workoutplanner.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.em
import app.workoutplanner.planner.GoalLine
import app.workoutplanner.planner.Rules
import kotlin.math.roundToInt
import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.R
import app.workoutplanner.planner.Feedback
import app.workoutplanner.planner.Tone
import app.workoutplanner.planner.WeekReport
import app.workoutplanner.planner.WeekReports
import app.workoutplanner.planner.dayName
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.tr
import java.time.LocalDate

/** 기록 탭 '이번 주': 삼성헬스 주간 요약처럼 한눈에 + 잘한 점·부족한 점 (12/13). 모양은 12/14 최종 시안 */

internal fun spent(min: Int) = tr(WeekReports.time(min), WeekReports.timeEn(min))

/** "이번 주 · 12/7 – 12/13" + ‹ › */
@Composable
internal fun WeekNav(week: LocalDate, back: Int, older: Boolean, onBack: () -> Unit, onForward: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(
            when (back) { 0 -> tr("이번 주", "This week"); 1 -> tr("지난주", "Last week"); else -> tr("${back}주 전", "$back weeks ago") },
            fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = C.ink,
        )
        val end = week.plusDays(6)
        Text("${week.monthValue}/${week.dayOfMonth} – ${end.monthValue}/${end.dayOfMonth}", fontSize = 12.sp, color = C.sub)
    }
    GlyphButton(R.drawable.ic_prev_18, tr("지난주 보기", "Previous week"), if (older) C.sub else C.edge, older, shift = 15, onClick = onBack)
    GlyphButton(R.drawable.ic_chevron_18, tr("다음 주 보기", "Next week"), if (back > 0) C.sub else C.edge, back > 0, shift = 15, onClick = onForward)
}

/** 연두 요약 카드: 한 줄 평가, 횟수·시간·운동한 날 (가운데 정렬 3칸), 지난주와 비교 */
@Composable
internal fun ReportCard(r: WeekReport, onCelebrate: () -> Unit) = HighlightCard(padding = PaddingValues(start = 13.dp, end = 13.dp, top = 14.dp, bottom = 13.dp)) {
    // 목표를 다 채운 주: 통통 튀는 트로피 + 라임색 배지. 트로피를 누르면 축하 화면 다시 보기
    if (r.tone == Tone.GREAT) Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Bouncing("🏆", 40, Modifier.clickable(onClickLabel = tr("축하 다시 보기", "Celebrate again"), onClick = onCelebrate))
        Text(tr("주간 목표 달성", "Weekly goals reached"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.deep,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(C.lime).padding(horizontal = 10.dp, vertical = 5.dp))
    }
    val mark = when (r.tone) { Tone.GREAT -> "🏆"; Tone.GOOD -> "👍"; Tone.BEHIND -> "💪"; Tone.START -> "🏁" }
    Row(Modifier.padding(bottom = 9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (r.tone != Tone.GREAT) Text(mark, fontSize = 16.sp)
        Text(r.headline, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = C.deep, lineHeight = 1.35.em)
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(9.dp)).background(Color(0x40FFFFFF)).border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(9.dp)).padding(vertical = 8.dp)) {
        Stat(tr("운동", "Workouts"), "${r.count}", tr("회", ""), Modifier.weight(1f))
        StatLine()
        Stat(tr("운동 시간", "Time"), if (r.minutes >= 60) "${r.minutes / 60}" else "${r.minutes}", if (r.minutes >= 60) tr("시간 ${r.minutes % 60}분", "h ${r.minutes % 60}m") else tr("분", "min"), Modifier.weight(1.3f))
        StatLine()
        Stat(tr("운동한 날", "Active days"), "${r.activeDays}", tr("일", "/ 7"), Modifier.weight(1f))
    }
    r.lastMinutes?.let { last ->
        val diff = r.minutes - last
        val than = if (r.finished) tr("지난주", "last week") else tr("지난주 이맘때", "this point last week")
        Text(
            when {
                diff > 0 -> tr("${than}보다 ${spent(diff)} 더", "${spent(diff)} more than $than")
                diff < 0 -> tr("${than}보다 ${spent(-diff)} 덜", "${spent(-diff)} less than $than")
                else -> tr("${than}와 같아요", "Same as $than")
            },
            fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.onHighlight, modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun StatLine() = Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0x38235D48)))

/** 주간 목표 달성률 (오늘·기록 탭 같은 카드): 큰 %, n / 목표회 완료, 막대, 운동별 점. 부위 목표는 % 에 안 넣고 아래 한 줄 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GoalRate(rules: Rules, lines: List<GoalLine>, onCelebrate: () -> Unit) {
    val (parts, goals) = lines.partition { it.isPart }
    // 목표보다 더 한 것은 합계에 안 넣음 (헬스 5번으로 러닝 몫을 채운 것처럼 보이지 않게)
    val need = goals.sumOf { it.need }
    val have = goals.sumOf { minOf(it.have, it.need) }
    HighlightCard(Modifier.padding(top = 7.dp)) {
        if (goals.isEmpty()) {
            Text(tr("정한 주 횟수가 없어요", "No weekly goals set"), fontSize = 13.sp, color = C.sub)
            return@HighlightCard
        }
        val rate = if (need == 0) 0f else have.toFloat() / need
        Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), verticalAlignment = Alignment.Bottom) {
            Text("${(rate * 100).roundToInt()}%", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = C.ok, letterSpacing = (-0.045).em, lineHeight = 1.1.em, modifier = Modifier.weight(1f))
            if (have >= need) Bouncing("🏆", 18, Modifier.padding(end = 6.dp).clickable(onClickLabel = tr("축하 다시 보기", "Celebrate again"), onClick = onCelebrate))
            Text(tr("$have / ${need}회 완료", "$have / $need done"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.sub)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(8.dp)).background(C.tint)) {
            if (rate > 0f) Box(Modifier.fillMaxWidth(rate.coerceAtMost(1f)).height(6.dp).clip(RoundedCornerShape(8.dp)).background(BAR_FILL))
        }
        FlowRow(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            goals.forEach { g ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Dot(goalColor(rules, g.label))
                    Text(g.label, fontSize = 11.sp, color = C.sub)
                    Text(tr("${g.have}/${g.need}회", "${g.have}/${g.need}"), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = C.ink)
                }
            }
        }
        parts.forEach { p ->
            Text(tr("${p.label} ${p.have}/${p.need}회", "${p.label} ${p.have}/${p.need}"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = C.ok, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** 목표 이름(헬스·수영·러닝 또는 운동 이름) → 운동 색 */
private fun goalColor(rules: Rules, label: String): Color {
    val a = rules.activities.firstOrNull { it.groupName == label || shownName(it.name) == label } ?: return C.mid
    return color(a.id, a.name)
}

/** 계획과 다른 운동으로 대신 한 칸: "헬스 · 하체 대신 · 인정 👍" */
@Composable
internal fun InsteadOf(s: app.workoutplanner.planner.PlannedSession, modifier: Modifier = Modifier) {
    val o = s.insteadOf ?: return
    Text(tr("${nameOf(o)} 대신 · 운동한 걸로 인정 👍", "Instead of ${nameOf(o)} · still counts 👍"), fontSize = 11.sp, fontWeight = FontWeight.Medium, color = C.ok,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(C.okSoft).padding(horizontal = 6.dp, vertical = 3.dp))
}

/** 계속 살짝 튀는 이모지 (달성 표시) */
@Composable
internal fun Bouncing(emoji: String, size: Int, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "bounce")
    val y by t.animateFloat(0f, -8f, infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y")
    val s by t.animateFloat(1f, 1.08f, infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "s")
    Text(emoji, fontSize = size.sp, modifier = modifier.graphicsLayer { translationY = y * density; scaleX = s; scaleY = s })
}

@Composable
private fun Stat(label: String, value: String, unit: String, modifier: Modifier) = Column(modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(label, fontSize = 11.sp, color = C.onHighlight, maxLines = 1)
    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.Bottom) {
        Text(value, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, color = C.deep, letterSpacing = (-0.045).em, lineHeight = 1.17.em)
        Text(unit, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = C.ok, maxLines = 1, modifier = Modifier.padding(start = 1.dp, bottom = 3.dp))
    }
}

/** 요일별 운동 시간 막대 (시안: 왼쪽 눈금 0·절반·최대, 가로 줄 3개, 가장 많은 날만 진하게). 아래에 계획한 날 달성 한 줄 */
@Composable
internal fun DailyBars(r: WeekReport, today: LocalDate) = Column {
    Heading(tr("요일별 운동 시간", "Minutes by day"), unit = tr("분", "min"))
    Column(Modifier.padding(top = 7.dp).fillMaxWidth().clip(CARD_SHAPE).background(C.card).border(1.dp, C.line, CARD_SHAPE).padding(start = 13.dp, end = 13.dp, top = 9.dp, bottom = 10.dp)) {
        val peak = r.daily.max()
        val top = maxOf(60, (peak + 59) / 60 * 60)
        Row {
            Column(Modifier.width(27.dp).height(86.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.SpaceBetween) {
                listOf(top, top / 2, 0).forEach { Text("$it", fontSize = 9.sp, color = C.sub, lineHeight = 9.sp) }
            }
            Column(Modifier.padding(start = 5.dp).weight(1f)) {
                Box(Modifier.fillMaxWidth().height(86.dp).drawBehind {
                    listOf(0f, size.height / 2, size.height - 1f).forEach { y -> drawLine(C.line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) }
                }) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        r.daily.forEach { min ->
                            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                                if (min > 0) Box(
                                    Modifier.fillMaxWidth(0.67f).widthIn(max = 20.dp).fillMaxHeight(min.toFloat() / top)
                                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(Brush.verticalGradient(listOf(C.bar, C.mid))),
                                )
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().height(19.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
                    r.daily.indices.forEach { i ->
                        val d = r.weekStart.plusDays(i.toLong())
                        Text(dayName(d.dayOfWeek), fontSize = 10.sp, color = if (d == today) C.ok else C.sub, fontWeight = if (d == today) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        if (r.minutes == 0) Text(tr("아직 기록한 운동이 없어요", "No workouts logged yet"), fontSize = 12.sp, color = C.sub, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        val met = r.dayMet.count { it == true }
        val planned = r.dayMet.count { it != null }
        if (planned > 0) Text(tr("계획한 날 ${planned}일 중 ${met}일 달성", "$met of $planned planned days done"), fontSize = 11.sp, color = if (met == planned) C.ok else C.sub,
            fontWeight = if (met == planned) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(top = 6.dp))
    }
}

/** 피드백: 잘한 점(초록 ✓) → 남은 것(노랑 →) → 부족한 점(빨강 !). 연한 바탕 카드 */
@Composable
internal fun FeedbackList(r: WeekReport) = Column {
    Heading(if (r.finished) tr("한 주 돌아보기", "Week in review") else tr("지금까지 피드백", "How it's going"))
    Column(Modifier.padding(top = 7.dp).fillMaxWidth().clip(CARD_SHAPE).background(C.tint).border(1.dp, C.line, CARD_SHAPE).padding(horizontal = 13.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (r.feedback.isEmpty()) Text(tr("아직 말할 게 없어요. 운동을 기록하면 알려줄게요", "Nothing yet. Log a workout to get feedback"), fontSize = 12.sp, color = C.sub)
        r.feedback.forEach { f ->
            val (mark, fg, bg) = when (f.kind) {
                Feedback.Kind.GOOD -> Triple("✓", C.ok, C.okSoft)
                Feedback.Kind.TODO -> Triple("→", Color(0xFF805319), C.warnSoft)
                Feedback.Kind.SHORT -> Triple("!", Color(0xFF913728), Color(0xFFF8E7E5))
            }
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                    Text(mark, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = fg, textAlign = TextAlign.Center)
                }
                Text(f.text, fontSize = 12.sp, color = C.sub, modifier = Modifier.weight(1f).padding(top = 1.dp))
            }
        }
    }
}

/** 운동별 횟수·시간 */
@Composable
internal fun ActivityList(r: WeekReport) {
    if (r.byActivity.isEmpty()) return
    Column {
        Heading(tr("운동별", "By workout"))
        Column(Modifier.padding(top = 7.dp).fillMaxWidth().clip(CARD_SHAPE).background(C.card).border(1.dp, C.line, CARD_SHAPE).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val top = r.byActivity.maxOf { it.minutes }.coerceAtLeast(1)
            r.byActivity.forEach { a ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(color(a.activity, a.name))
                        Text(shownName(a.name), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.padding(start = 8.dp).weight(1f))
                        Text(tr("${a.count}회 · ", "${a.count}× · ") + spent(a.minutes), fontSize = 12.sp, color = C.sub)
                    }
                    Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(5.dp)).background(C.tint)) {
                        Box(Modifier.fillMaxWidth(a.minutes.toFloat() / top).height(5.dp).clip(RoundedCornerShape(5.dp)).background(color(a.activity, a.name)))
                    }
                }
            }
        }
    }
}
