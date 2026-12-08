package app.workoutplanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.CheckStatus
import app.workoutplanner.planner.MoveOption
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.WeekPlan
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** 플랜: 날짜 줄 → 고른 날 자세히, 또는 주간 전체. 다시 짠 계획 고르기도 여기서 (12/08: '변경' 탭 없앰). */
@Composable
internal fun PlanScreen(model: WorkoutModel, toSettings: () -> Unit) {
    val plan = model.plan ?: return
    val now = rememberNow()
    val end = plan.weekStart.plusDays(6)
    var picked by rememberSaveable(plan.weekStart.toString()) {
        mutableIntStateOf(ChronoUnit.DAYS.between(plan.weekStart, now.toLocalDate()).toInt().coerceIn(0, 6))
    }
    var whole by rememberSaveable { mutableStateOf(false) }
    var moving by remember { mutableStateOf<PlannedSession?>(null) }

    Title("플랜", "${plan.weekStart.monthValue}/${plan.weekStart.dayOfMonth} ~ ${end.monthValue}/${end.dayOfMonth}")
    if (model.pending) ProposedPlan(model, now)
    else model.replanNote?.let { Card { Text(it, fontSize = 13.sp, color = C.ink) } }

    Chips(listOf(false, true), whole, { if (it) "주간 전체" else "하루씩" }) { whole = it }
    if (whole) {
        WeekList(model, plan, now) { picked = it; whole = false }
    } else {
        DayStrip(plan, now.toLocalDate(), picked) { picked = it }
        DayDetail(model, plan, plan.weekStart.plusDays(picked.toLong()), now) { moving = it }
    }
    Checks(plan)
    Pill("계획 조건 수정", toSettings, ghost = true)
    moving?.let { MoveDialog(model, it) { moving = null } }
}

/** 요일·날짜·운동 점. 고른 날 = 초록, 오늘 = 초록 테두리 */
@Composable
private fun DayStrip(plan: WeekPlan, today: LocalDate, picked: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        (0..6).forEach { i ->
            val d = plan.weekStart.plusDays(i.toLong())
            val on = i == picked
            Column(
                Modifier.weight(1f).clip(ITEM_SHAPE).background(if (on) C.ok else C.card)
                    .border(1.dp, if (on || d == today) C.ok else C.line, ITEM_SHAPE).clickable { onPick(i) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(if (d == today) "오늘" else dayLabel(d), fontSize = 12.sp, color = if (on) Color.White else C.sub)
                Text("${d.dayOfMonth}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (on) Color.White else C.ink)
                Row(Modifier.padding(top = 4.dp).height(7.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    plan.sessions.filter { it.date == d }.forEach { Dot(if (on) Color.White else color(it), 6) }
                }
            }
        }
    }
}

@Composable
private fun DayDetail(model: WorkoutModel, plan: WeekPlan, d: LocalDate, now: LocalDateTime, onMove: (PlannedSession) -> Unit) {
    val list = plan.sessions.filter { it.date == d }
    Card {
        Text("${d.monthValue}월 ${d.dayOfMonth}일 ${dayLabel(d)}요일", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.ink,
            modifier = Modifier.padding(bottom = 4.dp))
        if (list.isEmpty()) Text("쉬는 날이에요", fontSize = 14.sp, color = C.sub, modifier = Modifier.padding(vertical = 8.dp))
        list.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = C.line)
            SessionItem(model, s, now) { onMove(s) }
        }
        // 그날 이야기가 나오는 이유만 그날 밑에 (비 예보 등). 추가·빠짐은 칸마다 붙는 이유로 대신함
        plan.reasons.filter { Reasons.day(d) in it && !isDiff(it) }.forEach { Why(it) }
    }
}

private fun isDiff(reason: String) = reason.startsWith("추가:") || reason.startsWith("빠짐:")

/** 주간 전체: 한눈에. 누르면 그날로 */
@Composable
private fun WeekList(model: WorkoutModel, plan: WeekPlan, now: LocalDateTime, onPick: (Int) -> Unit) = Card {
    (0..6).forEach { i ->
        val d = plan.weekStart.plusDays(i.toLong())
        val isToday = d == now.toLocalDate()
        if (i > 0) HorizontalDivider(color = C.line)
        Row(Modifier.fillMaxWidth().clickable { onPick(i) }.padding(vertical = 10.dp)) {
            Column(Modifier.width(52.dp)) {
                Text(if (isToday) "오늘" else dayLabel(d), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (isToday) C.ok else C.ink)
                Text("${d.monthValue}/${d.dayOfMonth}", fontSize = 12.sp, color = C.sub)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val list = plan.sessions.filter { it.date == d }
                if (list.isEmpty()) Text("쉬는 날", fontSize = 13.sp, color = C.sub)
                list.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.start.format(HM), fontSize = 13.sp, color = C.sub, modifier = Modifier.width(46.dp))
                        Row(Modifier.weight(1f)) { ExerciseName(s.name, s.part, color(s), fontSize = 14) }
                        val c = model.changes.firstOrNull { it.isFor(s) }
                        when {
                            s.done -> Chip("완료", C.ok, C.okSoft)
                            s.end <= now -> Chip("기록 없음", C.miss, C.soft)
                            c != null -> Chip(if (c.from != null) "자동 변경" else "새로 넣음", C.warn, C.warnSoft)
                        }
                    }
                }
            }
        }
    }
}

/** 조건 확인: 다 지켰으면 한 줄, 못 지킨 것은 늘 보임. 전체 표는 눌러야 펼침 */
@Composable
private fun Checks(plan: WeekPlan) {
    var open by rememberSaveable { mutableStateOf(false) }
    val bad = plan.checks.filter { it.status != CheckStatus.OK }
    Card {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (bad.isEmpty()) "내 조건을 모두 지켰어요" else "못 지킨 조건이 ${bad.size}개 있어요",
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (bad.isEmpty()) C.ok else C.warn, modifier = Modifier.weight(1f),
            )
            Text(if (open) "접기" else "자세히", fontSize = 13.sp, color = C.sub)
        }
        if (!open) {
            bad.forEach { Why("${it.rule}: ${it.detail}") }
        } else {
            plan.checks.forEach { c ->
                HorizontalDivider(color = C.line, modifier = Modifier.padding(top = 8.dp))
                Text(c.rule, fontSize = 13.sp, color = C.ink, modifier = Modifier.padding(top = 8.dp))
                Text(c.detail, fontSize = 12.5.sp, color = when (c.status) {
                    CheckStatus.OK -> C.ok
                    CheckStatus.NOT_POSSIBLE -> C.warn
                    CheckStatus.VIOLATED -> C.miss
                })
            }
        }
    }
}

/** 다시 짠 계획: 바뀐 칸에만 표시·이유. 누르기 전까지 지금 계획 그대로 (12/02 사용자 결정) */
@Composable
private fun ProposedPlan(model: WorkoutModel, now: LocalDateTime) {
    val rp = model.replan ?: return
    // 이미 시간이 지난 '못 함' 칸은 고를 것이 없으니 뺌
    val after = rp.after.filter { it.end > now }
    Card {
        Text("다시 짠 계획", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = C.ink)
        Text("${rp.at} · ${rp.cause}", fontSize = 12.5.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
        model.replanNote?.let { Why(it) }
        if (after.isEmpty()) Text("남은 운동이 없어요", fontSize = 13.sp, color = C.sub)
        after.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = C.line)
            Column(Modifier.padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${dayLabel(s.date)} ${s.start.format(HM)}", fontSize = 13.sp, color = C.sub, modifier = Modifier.width(68.dp))
                    ExerciseName(s.name, s.part, color(s), fontSize = 14)
                }
                rp.changes.firstOrNull { it.isFor(s) }?.let { ChangeLine(if (it.from != null) "자동 변경" else "새로 넣음", it.why) }
            }
        }
        // 옮긴 것이 아니라 아예 빠진 칸
        val movedFrom = rp.changes.mapNotNull { it.from }.toSet()
        rp.before.filter { b -> b.start !in movedFrom && rp.after.none { it.activity == b.activity && it.part == b.part && it.start == b.start } }
            .forEach { ChangeLine("빠짐", "${dayLabel(it.date)}요일 ${it.start.format(HM)} ${nameOf(it)}") }
        rp.reasons.filter { !isDiff(it) }.forEach { Why(it) }
        Pill("이걸로 바꾸기", { model.acceptReplan() })
        Pill("지금 계획 유지", { model.keepPlan() }, ghost = true)
    }
    Section("지금 계획")
}

/** 시간 변경: 조건을 안 깨는 이번 주 남은 시간만 보여줌 */
@Composable
internal fun MoveDialog(model: WorkoutModel, s: PlannedSession, onClose: () -> Unit) {
    val options by produceState<List<MoveOption>?>(null, s) { value = model.moveChoices(s) }
    var pick by remember { mutableStateOf<MoveOption?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = C.card,
        title = { Text("${nameOf(s)} 시간 변경", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("지금 ${dayLabel(s.date)}요일 ${span(s)}", fontSize = 13.sp, color = C.sub)
                val list = options
                when {
                    list == null -> Hint("옮길 수 있는 시간을 찾는 중…")
                    list.isEmpty() -> Hint("내 조건을 지키면서 옮길 수 있는 시간이 이번 주에 없어요")
                    else -> list.groupBy { it.session.date }.forEach { (d, day) ->
                        Ask("${dayLabel(d)}요일 ${d.monthValue}/${d.dayOfMonth}")
                        Chips<MoveOption?>(day, pick, { it?.session?.start?.format(HM).orEmpty() }) { pick = it }
                    }
                }
                pick?.caution?.let { Why("피하려던 조건이에요: $it") }
            }
        },
        confirmButton = { TextButton({ pick?.let { model.move(s, it); onClose() } }, enabled = pick != null) { Text("바꾸기") } },
        dismissButton = { TextButton(onClose) { Text("닫기") } },
    )
}
