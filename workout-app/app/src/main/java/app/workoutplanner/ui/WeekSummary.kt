package app.workoutplanner.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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

/** 기록 탭 '이번 주': 삼성헬스 주간 요약처럼 한눈에 + 잘한 점·부족한 점 (12/13) */

internal fun spent(min: Int) = tr(WeekReports.time(min), WeekReports.timeEn(min))

/** "이번 주 · 12/7 – 12/13" + ‹ › */
@Composable
internal fun WeekNav(week: LocalDate, back: Int, older: Boolean, onBack: () -> Unit, onForward: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(
            when (back) { 0 -> tr("이번 주", "This week"); 1 -> tr("지난주", "Last week"); else -> tr("${back}주 전", "$back weeks ago") },
            fontSize = 18.sp, fontWeight = FontWeight.Bold, color = C.ink,
        )
        val end = week.plusDays(6)
        Text("${week.monthValue}/${week.dayOfMonth} – ${end.monthValue}/${end.dayOfMonth}", fontSize = 12.sp, color = C.sub)
    }
    GlyphButton(R.drawable.ic_prev_18, tr("지난주 보기", "Previous week"), if (older) C.sub else C.edge, older, shift = 21, onClick = onBack)
    GlyphButton(R.drawable.ic_chevron_18, tr("다음 주 보기", "Next week"), if (back > 0) C.sub else C.edge, back > 0, shift = 13, onClick = onForward)
}

/** 진녹색 요약 카드: 한 줄 평가, 횟수·시간·운동한 날, 지난주와 비교 */
@Composable
internal fun ReportCard(r: WeekReport, onCelebrate: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(CARD_SHAPE).background(C.deep).padding(22.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    // 목표를 다 채운 주: 통통 튀는 트로피 + 라임색 배지. 트로피를 누르면 축하 화면 다시 보기
    if (r.tone == Tone.GREAT) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Bouncing("🏆", 44, Modifier.clickable(onClickLabel = tr("축하 다시 보기", "Celebrate again"), onClick = onCelebrate))
        Text(tr("주간 목표 달성", "Weekly goals reached"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.deep,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(C.lime).padding(horizontal = 10.dp, vertical = 5.dp))
    }
    val mark = when (r.tone) { Tone.GREAT -> ""; Tone.GOOD -> "👍  "; Tone.BEHIND -> "💪  "; Tone.START -> "🏁  " }
    Text("$mark${r.headline}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = C.card)
    Row {
        Stat(tr("운동", "Workouts"), "${r.count}", tr("회", ""), Modifier.weight(1f))
        Stat(tr("운동 시간", "Time"), if (r.minutes >= 60) "${r.minutes / 60}" else "${r.minutes}", if (r.minutes >= 60) tr("시간 ${r.minutes % 60}분", "h ${r.minutes % 60}m") else tr("분", "min"), Modifier.weight(1.3f))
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
            fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (diff >= 0) C.lime else C.deepSub,
        )
    }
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
private fun Stat(label: String, value: String, unit: String, modifier: Modifier) = Column(modifier) {
    Text(label, fontSize = 12.sp, color = C.deepSub)
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(value, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = C.card)
        Text(unit, fontSize = 12.sp, color = C.deepSub, modifier = Modifier.padding(bottom = 6.dp))
    }
}

/** 요일별 운동 시간 막대. 오늘 = 진한 초록, 아직 안 온 날 = 연하게 */
@Composable
internal fun DailyBars(r: WeekReport, today: LocalDate) = Card {
    Section(tr("요일별 운동 시간", "Minutes by day"))
    val top = maxOf(r.daily.max(), 30)
    if (r.minutes == 0) Text(tr("아직 기록한 운동이 없어요", "No workouts logged yet"), fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.fillMaxWidth().padding(top = 14.dp).height(if (r.minutes == 0) 40.dp else 130.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        r.daily.forEachIndexed { i, min ->
            val d = r.weekStart.plusDays(i.toLong())
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                if (min > 0) Text("$min", fontSize = 10.sp, color = C.sub)
                Box(
                    Modifier.padding(top = 2.dp).width(18.dp).height(if (min > 0) (90f * min / top).coerceAtLeast(4f).dp else 3.dp)
                        .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                        .background(if (min == 0) C.line else if (d == today) C.ok else C.ok.copy(alpha = 0.55f)),
                )
                Text(dayName(d.dayOfWeek), fontSize = 11.sp, fontWeight = if (d == today) FontWeight.Bold else FontWeight.Normal,
                    color = if (d > today) C.edge else if (d == today) C.ok else C.sub, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
    // 그날 계획 달성 = 초록 ✓, 못 채운 날 = 회색 점
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        r.dayMet.forEach { met ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                when (met) {
                    true -> Box(Modifier.size(18.dp).clip(CircleShape).background(C.ok), contentAlignment = Alignment.Center) {
                        Text("✓", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = C.card)
                    }
                    false -> Box(Modifier.size(6.dp).clip(CircleShape).background(C.edge))
                    null -> Box(Modifier.size(18.dp))
                }
            }
        }
    }
    val met = r.dayMet.count { it == true }
    val planned = r.dayMet.count { it != null }
    if (planned > 0) Text(tr("계획한 날 ${planned}일 중 ${met}일 달성", "$met of $planned planned days done"), fontSize = 12.sp, color = if (met == planned) C.ok else C.sub,
        fontWeight = if (met == planned) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(top = 8.dp))
}

/** 주간 목표: 운동마다 n / 목표 + 막대, 채우면 ✓ */
@Composable
internal fun GoalList(r: WeekReport) = Card {
    Section(tr("주간 목표", "Weekly goals"))
    if (r.goals.isEmpty()) Text(tr("정한 주 횟수가 없어요", "No weekly goals set"), fontSize = 13.sp, color = C.sub, modifier = Modifier.padding(top = 8.dp))
    r.goals.forEach { g ->
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = C.ink, modifier = Modifier.weight(1f))
                Text(tr("${g.have} / ${g.need}회", "${g.have} / ${g.need}"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (g.met) C.ok else C.sub)
                if (g.met) Text(" ✓", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.ok)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(g.need) { i -> Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(if (i < g.have) C.ok else C.line)) }
            }
        }
    }
}

/** 피드백: 잘한 점(초록) → 남은 것(노랑) → 부족한 점(빨강) */
@Composable
internal fun FeedbackList(r: WeekReport) = Card {
    Section(if (r.finished) tr("한 주 돌아보기", "Week in review") else tr("지금까지 피드백", "How it's going"))
    if (r.feedback.isEmpty()) Text(tr("아직 말할 게 없어요. 운동을 기록하면 알려줄게요", "Nothing yet. Log a workout to get feedback"), fontSize = 13.sp, color = C.sub, modifier = Modifier.padding(top = 8.dp))
    r.feedback.forEach { f ->
        val (mark, fg, bg) = when (f.kind) {
            Feedback.Kind.GOOD -> Triple("✓", C.ok, C.okSoft)
            Feedback.Kind.TODO -> Triple("→", C.warn, C.warnSoft)
            Feedback.Kind.SHORT -> Triple("!", C.miss, Color(0xFFF8E7E5))
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                Text(mark, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = fg, textAlign = TextAlign.Center)
            }
            Text(f.text, fontSize = 13.sp, color = C.ink, modifier = Modifier.weight(1f))
        }
    }
}

/** 운동별 횟수·시간 */
@Composable
internal fun ActivityList(r: WeekReport) {
    if (r.byActivity.isEmpty()) return
    Card {
        Section(tr("운동별", "By workout"))
        val top = r.byActivity.maxOf { it.minutes }.coerceAtLeast(1)
        r.byActivity.forEach { a ->
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(color(a.activity, a.name), 8)
                    Text(shownName(a.name), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = C.ink, modifier = Modifier.padding(start = 8.dp).weight(1f))
                    Text(tr("${a.count}회 · ", "${a.count}× · ") + spent(a.minutes), fontSize = 12.sp, color = C.sub)
                }
                Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(C.soft)) {
                    Box(Modifier.fillMaxWidth(a.minutes.toFloat() / top).height(5.dp).clip(RoundedCornerShape(3.dp)).background(color(a.activity, a.name)))
                }
            }
        }
    }
}
