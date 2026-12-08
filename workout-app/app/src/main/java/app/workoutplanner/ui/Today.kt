package app.workoutplanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.data.PlanOps
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Summaries
import app.workoutplanner.planner.def
import app.workoutplanner.planner.minimumRules
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
internal fun dayLabel(d: LocalDate) = DAY_LABEL[d.dayOfWeek.value - 1]
internal fun span(s: PlannedSession) = "${s.start.format(HM)}–${s.end.format(HM)}"
internal fun nameOf(s: PlannedSession) = s.name + (s.part?.let { " · $it" } ?: "")

/** 지금 시각 (30초마다 새로) → 운동 전·중·후에 맞춰 버튼이 바뀜 */
@Composable
internal fun rememberNow(): LocalDateTime {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(30_000)
        }
    }
    return now
}

/** 오늘: 다음 운동 하나를 크게, 나머지는 아래 목록 (12/08 피그마 의견). */
@Composable
internal fun TodayScreen(model: WorkoutModel, toPlan: () -> Unit) {
    val plan = model.plan ?: return
    val now = rememberNow()
    val today = now.toLocalDate()
    val list = plan.sessions.filter { it.date == today }
    val left = list.filter { !it.done }
    val running = left.firstOrNull { PlanOps.key(it) == model.started?.key }
    // 하던 것 → 아직 안 끝난 것 → 시간은 지났는데 기록이 없는 것
    val main = running ?: left.firstOrNull { it.end > now } ?: left.lastOrNull()
    var moving by remember { mutableStateOf<PlannedSession?>(null) }

    Title("오늘", "${today.monthValue}월 ${today.dayOfMonth}일 ${dayLabel(today)}요일")
    if (model.pending) PendingBanner(model.replan?.cause.orEmpty(), toPlan)

    if (main == null) {
        val next = plan.sessions.firstOrNull { !it.done && it.start > now }
        Card {
            Text(if (list.isEmpty()) "오늘은 쉬는 날" else "오늘 운동을 다 했어요", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = C.ink)
            Text(
                next?.let { "다음은 ${dayLabel(it.date)}요일 ${it.start.format(HM)} ${nameOf(it)}" } ?: "이번 주 남은 운동이 없어요",
                fontSize = 14.sp, color = C.sub, modifier = Modifier.padding(top = 8.dp),
            )
        }
    } else {
        NextCard(model, main, now, isRunning = main === running, onMove = { moving = main }, onRest = { model.skipToday(); toPlan() })
    }

    val rest = list.filter { it !== main }
    if (rest.isNotEmpty()) {
        Section("오늘 다른 운동")
        Card {
            rest.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(color = C.line)
                SessionItem(model, s, now, onMove = { moving = s })
            }
        }
    }
    Section("이번 주")
    Card { Goals(model) }
    moving?.let { MoveDialog(model, it) { moving = null } }
}

@Composable
private fun NextCard(model: WorkoutModel, s: PlannedSession, now: LocalDateTime, isRunning: Boolean, onMove: () -> Unit, onRest: () -> Unit) {
    val over = s.end <= now
    val before = model.rules.reminderMinutesBefore
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(color(s))
            Text(
                when {
                    isRunning -> "운동 중"
                    over -> "기록이 아직 없어요"
                    else -> "다음 운동"
                },
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.sub, modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(
            if (isRunning || over) nameOf(s) else "${Summaries.partOfDay(s.start.toLocalTime())}엔 ${nameOf(s)}",
            fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.padding(top = 8.dp),
        )
        Text(detail(model, s), fontSize = 15.sp, color = C.ink, modifier = Modifier.padding(top = 6.dp))
        val note = when {
            isRunning -> "${model.started?.at}에 시작했어요"
            over -> "했으면 워치 기록을 확인하거나 직접 표시해요"
            before > 0 && s.start.minusMinutes(before.toLong()) > now -> "운동 ${before}분 전에 알려드려요"
            s.start > now -> "${ChronoUnit.MINUTES.between(now, s.start) + 1}분 뒤 시작이에요"
            else -> null
        }
        note?.let { Text(it, fontSize = 13.sp, color = C.sub, modifier = Modifier.padding(top = 4.dp)) }
        ChangeNote(model, s)
        // 운동 전 → 시작, 하는 중 → 끝, 시간이 지남 → 기록 확인
        when {
            isRunning -> Pill("운동 끝", { model.markDone(s) })
            over -> Pill("기록 확인", { model.checkRecord(s) })
            else -> Pill("운동 시작", { model.start(s) })
        }
        if (!isRunning) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                if (!s.fixed) LinkText("시간 변경", onMove)
                LinkText("오늘은 쉬기", onRest)
            }
        }
    }
}

private fun detail(model: WorkoutModel, s: PlannedSession) =
    "${span(s)} · ${if (model.rules.def(s.activity).outdoor) "야외" else "실내"} · ${s.minutes}분"

@Composable
internal fun LinkText(text: String, onClick: () -> Unit) = Text(
    text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.ok, textAlign = TextAlign.Center,
    modifier = Modifier.clip(ITEM_SHAPE).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
)

/** 자동으로 바뀐 칸에만: [자동 변경] (누르는 「시간 변경」과 헷갈리지 않게) + 이유 */
@Composable
internal fun ChangeNote(model: WorkoutModel, s: PlannedSession) {
    val c = model.changes.firstOrNull { it.isFor(s) } ?: return
    ChangeLine(if (c.from != null) "자동 변경" else "새로 넣음", c.why)
}

@Composable
internal fun ChangeLine(badge: String, why: String) =
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Chip(badge, C.warn, C.warnSoft)
        Text(why, fontSize = 12.5.sp, lineHeight = 18.sp, color = C.ink, modifier = Modifier.padding(start = 8.dp))
    }

/** 운동 한 줄: 이름, 시간, 상태 또는 할 수 있는 일(시간 변경·기록 확인) + 바뀐 이유 */
@Composable
internal fun SessionItem(model: WorkoutModel, s: PlannedSession, now: LocalDateTime, onMove: () -> Unit) {
    val over = !s.done && s.end <= now
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ExerciseName(s.name, s.part, color(s), fontSize = 16)
                Text(detail(model, s), fontSize = 13.sp, color = C.sub, modifier = Modifier.padding(start = 17.dp, top = 3.dp))
            }
            when {
                s.done -> Chip("완료", C.ok, C.okSoft)
                over -> LinkText("기록 확인") { model.checkRecord(s) }
                s.fixed -> Chip("고정 일정", C.sub, C.soft)
                else -> LinkText("시간 변경", onMove)
            }
        }
        if (!s.done) ChangeNote(model, s)
    }
}

/** 다시 짠 계획이 기다리는 중 → 플랜 탭에서 고름 */
@Composable
private fun PendingBanner(cause: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(CARD_SHAPE).background(C.warnSoft).border(1.dp, C.line, CARD_SHAPE)
        .clickable(onClick = onClick).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text("다시 짠 계획이 있어요", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.ink)
        Text(cause, fontSize = 12.5.sp, color = C.sub)
    }
    Text("보기", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.ok)
}

/** 주 최소 횟수마다 한 줄: 이름, 한 만큼 채운 칸, "1/4회" */
@Composable
private fun Goals(model: WorkoutModel) {
    val goals = model.rules.minimumRules
    if (goals.isEmpty()) Hint("정한 주 횟수가 없어요")
    goals.forEach { c ->
        val first = model.rules.activities.firstOrNull { c.target.activity == it.id || (c.target.activity == null && it.groupName == c.target.group) }
        val name = c.target.activity?.let { model.rules.def(it).name } ?: c.target.group ?: "운동"
        val (have, need) = model.progress(c)
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(118.dp)) { ExerciseName(name, c.target.part, color(first?.id ?: "", first?.name ?: name), fontSize = 14) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(need) { i -> Box(Modifier.weight(1f).height(6.dp).clip(ITEM_SHAPE).background(if (i < have) C.ok else C.line)) }
            }
            Text("$have/${need}회", fontSize = 13.sp, color = C.ink, textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
        }
    }
}
