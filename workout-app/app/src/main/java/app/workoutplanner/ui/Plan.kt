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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.R
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.CheckStatus
import app.workoutplanner.planner.MoveOption
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.SessionChange
import app.workoutplanner.planner.WeekPlan
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * 플랜: 주 날짜 줄 → 고른 날 자세히, 또는 주간 전체 (12/08 피그마 디자인). 다시 짠 계획 고르기도 여기서.
 * ‹ › = 지난주에 한 운동 보기. 다음 주 계획은 그 주가 돼야 짜므로 이번 주가 끝.
 */
@Composable
internal fun PlanScreen(model: WorkoutModel, toSettings: () -> Unit) {
    val plan = model.plan ?: return
    val now = rememberNow()
    var picked by rememberSaveable(plan.weekStart.toString()) {
        mutableIntStateOf(ChronoUnit.DAYS.between(plan.weekStart, now.toLocalDate()).toInt().coerceIn(0, 6))
    }
    var weeksAgo by rememberSaveable(plan.weekStart.toString()) { mutableIntStateOf(0) }
    var whole by rememberSaveable { mutableStateOf(false) }
    var moving by remember { mutableStateOf<PlannedSession?>(null) }
    val week = plan.weekStart.minusWeeks(weeksAgo.toLong())
    val sessions = if (weeksAgo == 0) plan.sessions else model.history.filter { it.date >= week && it.date < week.plusDays(7) }
    val day = week.plusDays(picked.toLong())

    Title("플랜", "내 생활에 맞춘 일주일") { LinkText("조건 수정", 12, onClick = toSettings) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (model.pending) ProposedPlan(model, now)
        else model.replanNote?.let { Card { Text(it, fontSize = 13.sp, color = C.ink) } }

        Row(Modifier.height(26.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${day.year}년 ${day.monthValue}월" + if (weeksAgo > 0) " · ${if (weeksAgo == 1) "지난주" else "${weeksAgo}주 전"}" else "",
                fontSize = 18.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.weight(1f))
            val older = model.history.firstOrNull()?.let { it.date < week } ?: false
            GlyphButton(R.drawable.ic_prev_18, "지난주 보기", if (older) C.sub else C.edge, older, shift = 21) { weeksAgo++ }
            GlyphButton(R.drawable.ic_chevron_18, "다음 주 보기", if (weeksAgo > 0) C.sub else C.edge, weeksAgo > 0, shift = 13) { weeksAgo-- }
        }
        DayStrip(week, sessions, now.toLocalDate(), if (whole) -1 else picked) { picked = it; whole = false }
        Heading(if (whole) "주간 전체" else "${day.dayOfMonth}일 ${dayLabel(day)}요일", action = if (whole) "하루씩" else "주간 전체") { whole = !whole }
        if (whole) {
            WeekList(model, week, sessions, now) { picked = it; whole = false }
        } else {
            val list = sessions.filter { it.date == day }
            if (list.isEmpty()) Card { Text(if (weeksAgo > 0) "한 운동이 없어요" else "쉬는 날이에요", fontSize = 14.sp, color = C.sub) }
            list.forEach { s -> SessionCard(model, s, now) { moving = s } }
            // 그날 이야기가 나오는 이유만 그날 밑에 (비 예보 등). 추가·빠짐은 칸마다 붙는 이유로 대신함
            if (weeksAgo == 0) plan.reasons.filter { Reasons.day(day) in it && !isDiff(it) }.forEach { Text(it, fontSize = 12.sp, color = C.sub) }
        }
        if (weeksAgo == 0) {
            Checks(plan)
            if (!whole) Following(plan, day, now) { picked = ChronoUnit.DAYS.between(week, it).toInt() }
        }
    }
    moving?.let { MoveDialog(model, it) { moving = null } }
}

/** 요일·날짜·운동 점. 고른 날 = 초록, 오늘 = 초록 테두리 */
@Composable
private fun DayStrip(week: LocalDate, sessions: List<PlannedSession>, today: LocalDate, picked: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        (0..6).forEach { i ->
            val d = week.plusDays(i.toLong())
            val on = i == picked
            Column(
                Modifier.weight(1f).clip(PANEL_SHAPE).background(if (on) C.ok else Color.Transparent)
                    .border(1.dp, if (d == today) C.ok else Color.Transparent, PANEL_SHAPE).selectable(on, role = Role.Tab) { onPick(i) }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(dayLabel(d), fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (on) Color.White else C.sub)
                Text("${d.dayOfMonth}", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.White else C.ink)
                Row(Modifier.height(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    sessions.filter { it.date == d }.forEach { Dot(if (on) C.lime else color(it), 4) }
                }
            }
        }
    }
}

/** 운동 하나: 시간, 이름, 실외·실내, 자동으로 옮긴 이유, 할 수 있는 일(시간 변경·기록 확인) */
@Composable
internal fun SessionCard(model: WorkoutModel, s: PlannedSession, now: LocalDateTime, onMove: () -> Unit) {
    val before = model.rules.reminderMinutesBefore
    val outdoor = placeOf(model, s) == "실외"
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(73.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(s.start.format(HM), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.ink)
                Text(s.shownEnd.format(HM), fontSize = 12.sp, color = C.sub)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(nameOf(s), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.weight(1f))
                    Chip(placeOf(model, s), if (outdoor) C.run else C.sub, if (outdoor) C.runSoft else C.soft)
                }
                Text("${s.shownMinutes}분" + if (s.done) " · 완료" else if (before > 0 && s.start > now) " · 시작 ${before}분 전 알림" else "", fontSize = 12.sp, color = C.sub)
            }
        }
        if (!s.done) ChangeBox(model, s, Modifier.padding(top = 12.dp))
        Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
            when {
                s.done -> DoneActions(model, s)
                s.end <= now -> LinkText("기록 확인", weight = FontWeight.Bold) { model.checkRecord(s) }
                s.fixed -> Text("고정 일정", fontSize = 13.sp, color = C.sub, modifier = Modifier.padding(top = 8.dp))
                else -> LinkText("시간 변경", weight = FontWeight.Bold, onClick = onMove)
            }
        }
    }
}

/** 자동으로 바뀐 칸에만: 무엇이 어디서 어디로, 왜 */
@Composable
internal fun ChangeBox(model: WorkoutModel, s: PlannedSession, modifier: Modifier = Modifier) {
    model.changes.firstOrNull { it.isFor(s) }?.let { ChangeBox(it, modifier) }
}

@Composable
private fun ChangeBox(c: SessionChange, modifier: Modifier = Modifier) = NoteBox(
    if (c.from != null) "자동으로 옮긴 운동" else "새로 넣은 운동",
    c.from?.let { "${at(it)} → ${at(c.start)}" }, c.why, modifier,
)

private fun at(t: LocalDateTime) = "${dayLabel(t.toLocalDate())}요일 ${t.format(HM)}"

@Composable
private fun NoteBox(title: String, strong: String?, text: String?, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.warnSoft).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = C.warn)
    strong?.let { Text(it, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.ink) }
    text?.let { Text(it, fontSize = 12.sp, color = C.sub) }
}

private fun isDiff(reason: String) = reason.startsWith("추가:") || reason.startsWith("빠짐:")

/** 고른 날 다음에 할 운동 2개. 누르면 그날로 */
@Composable
private fun Following(plan: WeekPlan, day: LocalDate, now: LocalDateTime, onPick: (LocalDate) -> Unit) {
    val next = plan.sessions.filter { it.date > day && !it.done && it.end > now }.take(2)
    if (next.isEmpty()) return
    Column {
        Section("이어지는 운동")
        next.forEach { s ->
            Row(Modifier.fillMaxWidth().clip(ITEM_SHAPE).clickable(role = Role.Button) { onPick(s.date) }.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${s.date.dayOfMonth} ${dayLabel(s.date)}", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.sub, modifier = Modifier.width(40.dp))
                Column(Modifier.weight(1f)) {
                    Text(nameOf(s), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = C.ink)
                    Text(span(s), fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp))
                }
                Glyph(R.drawable.ic_chevron_16, C.sub)
            }
        }
    }
}

/** 주간 전체: 한눈에. 누르면 그날로 */
@Composable
private fun WeekList(model: WorkoutModel, week: LocalDate, sessions: List<PlannedSession>, now: LocalDateTime, onPick: (Int) -> Unit) = Card {
    (0..6).forEach { i ->
        val d = week.plusDays(i.toLong())
        if (i > 0) HorizontalDivider(color = C.line)
        Row(Modifier.fillMaxWidth().clickable { onPick(i) }.padding(vertical = 10.dp)) {
            Text("${d.dayOfMonth} ${dayLabel(d)}", fontSize = 12.sp, fontWeight = if (d == now.toLocalDate()) FontWeight.Bold else FontWeight.Medium,
                color = if (d == now.toLocalDate()) C.ok else C.sub, modifier = Modifier.width(44.dp).padding(top = 2.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val list = sessions.filter { it.date == d }
                if (list.isEmpty()) Text(if (d < now.toLocalDate()) "한 운동 없음" else "쉬는 날", fontSize = 13.sp, color = C.sub)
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
    val fine = bad.isEmpty()
    Column(Modifier.fillMaxWidth().clip(PANEL_SHAPE).background(if (fine) C.okSoft else C.warnSoft).clickable(role = Role.Button) { open = !open }.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Glyph(if (fine) R.drawable.ic_check else R.drawable.ic_info, if (fine) C.ok else C.warn)
            Column(Modifier.weight(1f)) {
                Text(if (fine) "내 조건을 모두 지켰어요" else "못 지킨 조건이 ${bad.size}개 있어요", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (fine) C.ok else C.warn)
                Text("운동 횟수 · 회복 간격 · 가능한 시간", fontSize = 11.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp))
            }
            Glyph(R.drawable.ic_chevron_16, if (fine) C.ok else C.warn, Modifier.rotate(if (open) 90f else 0f), if (open) "접기" else "자세히")
        }
        (if (open) plan.checks else bad).forEach { c ->
            Text(c.rule, fontSize = 13.sp, color = C.ink, modifier = Modifier.padding(top = 10.dp))
            Text(c.detail, fontSize = 12.sp, color = when (c.status) {
                CheckStatus.OK -> C.ok
                CheckStatus.NOT_POSSIBLE -> C.warn
                CheckStatus.VIOLATED -> C.miss
            })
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
                rp.changes.firstOrNull { it.isFor(s) }?.let { ChangeBox(it, Modifier.padding(top = 8.dp)) }
            }
        }
        // 옮긴 것이 아니라 아예 빠진 칸
        val movedFrom = rp.changes.mapNotNull { it.from }.toSet()
        rp.before.filter { b -> b.start !in movedFrom && rp.after.none { it.activity == b.activity && it.part == b.part && it.start == b.start } }
            .forEach { NoteBox("빠진 운동", "${at(it.start)} ${nameOf(it)}", null, Modifier.padding(top = 8.dp)) }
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
    var picked by remember { mutableStateOf<MoveOption?>(null) }
    // 처음엔 지금 시간과 가장 가까운 시간
    val pick = picked ?: options?.minByOrNull { Duration.between(s.start, it.session.start).abs() }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = C.card,
        title = { DialogTitle("${nameOf(s)} 시간 변경") },
        text = {
            Column {
                Text("지금 ${dayLabel(s.date)}요일 ${span(s)}", fontSize = 13.sp, color = C.sub)
                val list = options
                when {
                    list == null -> Hint("옮길 수 있는 시간을 찾는 중…")
                    pick == null -> Hint("내 조건을 지키면서 옮길 수 있는 시간이 이번 주에 없어요")
                    else -> {
                        val days = remember(list) { list.groupBy { it.session.date } }
                        val dates = remember(list) { days.keys.toList() }
                        val date = pick.session.date
                        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Wheel("날짜", dates, date, { "${dayLabel(it)} ${it.monthValue}/${it.dayOfMonth}" }, Modifier.weight(1f)) { d ->
                                // 날짜를 바꾸면 그날 되는 시간 중 지금 고른 시각과 가장 가까운 것
                                if (d != date) picked = days.getValue(d).minBy { Duration.between(pick.session.start.toLocalTime(), it.session.start.toLocalTime()).abs() }
                            }
                            key(date) { Wheel("시각", days.getValue(date), pick, { it.session.start.format(HM) }, Modifier.weight(1f)) { picked = it } }
                        }
                        Hint("내 조건을 지키는 시간만 나와요")
                    }
                }
                pick?.caution?.let { Why("피하려던 조건이에요: $it") }
            }
        },
        confirmButton = { TextButton({ pick?.let { model.move(s, it); onClose() } }, enabled = pick != null) { Text("바꾸기") } },
        dismissButton = { TextButton(onClose) { Text("닫기") } },
    )
}
