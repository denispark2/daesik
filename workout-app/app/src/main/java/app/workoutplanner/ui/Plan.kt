package app.workoutplanner.ui

import app.workoutplanner.data.PlanOps
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.em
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
import app.workoutplanner.planner.Holidays
import app.workoutplanner.planner.CheckStatus
import app.workoutplanner.planner.MoveOption
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.SessionChange
import app.workoutplanner.planner.WeekPlan
import app.workoutplanner.planner.isKorean
import app.workoutplanner.planner.monthDay
import app.workoutplanner.planner.monthName
import app.workoutplanner.planner.plural
import app.workoutplanner.planner.tr
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * 플랜: 주 날짜 줄 → 고른 날 자세히, 또는 주간 전체 (12/08 피그마 디자인). 다시 짠 계획 고르기도 여기서.
 * ‹ › = 지난주에 한 운동 보기, 다음 주 미리보기 (12/13). 다음 주는 저장하지 않고 보여주기만 함.
 */
@Composable
internal fun PlanScreen(model: WorkoutModel, toSettings: () -> Unit) {
    val plan = model.plan ?: return
    val now = rememberNow()
    // 날이 바뀌면 다시 오늘부터
    var picked by rememberSaveable(plan.weekStart.toString(), now.toLocalDate().toString()) {
        mutableIntStateOf(ChronoUnit.DAYS.between(plan.weekStart, now.toLocalDate()).toInt().coerceIn(0, 6))
    }
    var weeksAgo by rememberSaveable(plan.weekStart.toString()) { mutableIntStateOf(0) }
    var whole by rememberSaveable { mutableStateOf(false) }
    var moving by remember { mutableStateOf<PlannedSession?>(null) }
    val week = plan.weekStart.minusWeeks(weeksAgo.toLong())
    // weeksAgo = -1 → 다음 주 미리보기 (그때만 계산)
    val preview by produceState<WeekPlan?>(null, weeksAgo, plan, model.rules) { if (weeksAgo < 0) value = model.nextWeekPreview() }
    val sessions = when {
        weeksAgo == 0 -> plan.sessions
        weeksAgo < 0 -> preview?.sessions.orEmpty()
        else -> model.history.filter { it.date >= week && it.date < week.plusDays(7) }
    }
    val day = week.plusDays(picked.toLong())

    Title(tr("플랜", "Plan"), tr("내 생활에 맞춘 일주일", "Your week, your way"), size = 28) { LinkText(tr("조건 수정", "Edit settings"), 12, onClick = toSettings) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (model.pending) ProposedPlan(model, now)
        else model.replanNote?.let { Card { Text(it, fontSize = 13.sp, color = C.ink) } }

        Row(Modifier.heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("${day.year}년 ${day.monthValue}월", "${monthName(day)} ${day.year}") + when {
                weeksAgo < 0 -> " · " + tr("다음 주", "Next week")
                weeksAgo > 0 -> " · " + (if (weeksAgo == 1) tr("지난주", "Last week") else tr("${weeksAgo}주 전", "$weeksAgo weeks ago"))
                else -> ""
            },
                fontSize = 18.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.weight(1f))
            // 다음 주를 보는 중이면 지난 기록이 없어도 이번 주로 돌아올 수 있어야 함 (12/22)
            val older = weeksAgo < 0 || model.history.firstOrNull()?.let { it.date < week } ?: false
            GlyphButton(R.drawable.ic_prev_18, if (weeksAgo < 0) tr("이번 주 보기", "This week") else tr("지난주 보기", "Previous week"), if (older) C.sub else C.edge, older, shift = 15, slim = true) { weeksAgo++ }
            GlyphButton(R.drawable.ic_chevron_18, tr("다음 주 보기", "Next week"), if (weeksAgo >= 0) C.sub else C.edge, weeksAgo >= 0, shift = 15, slim = true) { weeksAgo-- }
        }
        if (weeksAgo < 0) Prose(
            if (preview == null) tr("다음 주 계획 짜는 중…", "Planning next week…")
            else tr("미리보기예요. 이번 주 기록과 날씨에 따라 다음 주가 되면 다시 짜요.", "Preview only. It's replanned next week with your latest workouts and weather."),
            12.sp, C.warn, modifier = Modifier.fillMaxWidth().clip(PANEL_SHAPE).background(C.warnSoft).padding(12.dp),
        )
        DayStrip(week, sessions, now.toLocalDate(), if (whole) -1 else picked) { picked = it; whole = false }
        Heading(if (whole) tr("주간 전체", "Full week") else tr("${day.dayOfMonth}일 ${dayLabel(day)}요일", "${dayLabel(day)}, ${monthDay(day)}") + holidayTail(day), action = if (whole) tr("하루씩", "By day") else tr("주간 전체", "Full week")) { whole = !whole }
        if (whole) {
            WeekList(model, week, sessions, now) { picked = it; whole = false }
        } else {
            val list = sessions.filter { it.date == day }
            if (list.isEmpty()) HighlightCard(shape = RoundedCornerShape(16.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 13.dp)) { Text(if (weeksAgo > 0) tr("한 운동이 없어요", "No workouts logged") else tr("쉬는 날이에요", "Rest day"), fontSize = 13.sp, color = C.onHighlight) }
            list.forEach { s -> SessionCard(model, s, now, preview = weeksAgo < 0) { moving = s } }
            // 그날 이야기가 나오는 이유만 그날 밑에 (비 예보 등). 추가·빠짐은 칸마다 붙는 이유로 대신함
            if (weeksAgo == 0) plan.reasons.filter { Reasons.day(day) in it && !Reasons.isDiff(it) }.forEach { Text(it, fontSize = 12.sp, color = C.sub) }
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
    val shape = RoundedCornerShape(10.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (0..6).forEach { i ->
            val d = week.plusDays(i.toLong())
            val on = i == picked
            Column(
                Modifier.weight(1f).heightIn(min = 64.dp).clip(shape).background(if (on) C.ok else Color.Transparent)
                    .border(1.dp, if (d == today) C.ok else Color.Transparent, shape).selectable(on, role = Role.Tab) { onPick(i) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(dayLabel(d), fontSize = 11.sp, color = if (on) Color.White else if (Holidays.on(d)) C.miss else C.sub)
                Text("${d.dayOfMonth}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (on) Color.White else C.ink, lineHeight = 1.15.em)
                Row(Modifier.height(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    sessions.filter { it.date == d }.forEach { Dot(if (on) C.lime else color(it), 4) }
                }
            }
        }
    }
}

/** 운동 하나: 시간, 이름, 실외·실내, 자동으로 옮긴 이유, 할 수 있는 일(시간 변경·기록 확인) */
@Composable
internal fun SessionCard(model: WorkoutModel, s: PlannedSession, now: LocalDateTime, preview: Boolean = false, onMove: () -> Unit) {
    val before = model.rules.reminderMinutesBefore
    // 시안 「legacy-slot」: 연두 그러데이션 카드, 왼쪽 시작·끝 시각, 그림 + 이름, 실내·실외 칩
    HighlightCard(shape = RoundedCornerShape(16.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Column(Modifier.width(wide(59)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(s.start.format(HM), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.ink)
                Text(s.shownEnd.format(HM), fontSize = 12.sp, color = C.onHighlight)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text((emojiOf(s.activity)?.let { "$it " } ?: "") + nameOf(s), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, letterSpacing = (-0.035).em, modifier = Modifier.weight(1f))
                    Chip(placeOf(model, s), C.ok, C.mint)
                }
                Text(tr("${s.shownMinutes}분", "${s.shownMinutes} min") + if (s.done) tr(" · 완료", " · Done") else if (before > 0 && s.start > now && !preview && s.date != model.restDay) tr(" · 시작 ${before}분 전 알림", " · Reminder $before min before") else "", fontSize = 12.sp, color = C.onHighlight)
                InsteadOf(s)
            }
        }
        if (preview) return@HighlightCard
        if (!s.done) ChangeBox(model, s, Modifier.padding(top = 8.dp))
        Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.Center) {
            when {
                s.done -> DoneActions(model, s)
                s.end <= now && PlanOps.key(s) in model.checked -> Text(tr("안 함", "Skipped"), fontSize = 12.sp, color = C.onHighlight, modifier = Modifier.padding(top = 8.dp))
                s.end <= now -> LinkText(tr("기록 확인", "Check workout"), weight = FontWeight.Bold) { model.checkRecord(s) }
                s.fixed -> Text(tr("고정 일정", "Fixed workout"), fontSize = 12.sp, color = C.onHighlight, modifier = Modifier.padding(top = 8.dp))
                else -> LinkText(tr("시간 변경", "Change time"), weight = FontWeight.Bold, onClick = onMove)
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
    if (c.from != null) tr("자동으로 옮긴 운동", "Moved automatically") else tr("새로 넣은 운동", "New workout"),
    c.from?.let { "${at(it)} → ${at(c.start)}" }, c.why, modifier,
)

private fun at(t: LocalDateTime) = tr("${dayLabel(t.toLocalDate())}요일 ${t.format(HM)}", "${dayLabel(t.toLocalDate())} ${t.format(HM)}")

@Composable
private fun NoteBox(title: String, strong: String?, text: String?, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.warnSoft).padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp),
) {
    Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF805319))
    strong?.let { Text(it, fontSize = 12.sp, color = Color(0xFF805319)) }
    text?.let { Prose(it, 12.sp, Color(0xFF805319)) }
}

/** 고른 날 다음에 할 운동 2개. 누르면 그날로 */
@Composable
private fun Following(plan: WeekPlan, day: LocalDate, now: LocalDateTime, onPick: (LocalDate) -> Unit) {
    val next = plan.sessions.filter { it.date > day && !it.done && it.end > now }.take(2)
    if (next.isEmpty()) return
    Column(Modifier.padding(top = 6.dp)) {
        Section(tr("이어지는 운동", "Coming up"))
        next.forEach { s ->
            Row(Modifier.fillMaxWidth().clip(ITEM_SHAPE).clickable(role = Role.Button) { onPick(s.date) }.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${s.date.dayOfMonth} ${dayLabel(s.date)}", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.sub, modifier = Modifier.width(wide(if (isKorean) 40 else 48)))
                Column(Modifier.weight(1f)) {
                    Text((emojiOf(s.activity)?.let { "$it " } ?: "") + nameOf(s), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.ink)
                    Text(span(s), fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp))
                }
                Glyph(R.drawable.ic_chevron_16, C.sub)
            }
        }
    }
}

/** 주간 전체: 한눈에. 누르면 그날로 */
@Composable
private fun WeekList(model: WorkoutModel, week: LocalDate, sessions: List<PlannedSession>, now: LocalDateTime, onPick: (Int) -> Unit) = HighlightCard(shape = RoundedCornerShape(16.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
    (0..6).forEach { i ->
        val d = week.plusDays(i.toLong())
        if (i > 0) HorizontalDivider(color = Color(0x38235D48))
        Row(Modifier.fillMaxWidth().clickable { onPick(i) }.heightIn(min = 48.dp).padding(vertical = 12.dp)) {
            Text("${d.dayOfMonth} ${dayLabel(d)}", fontSize = 12.sp, fontWeight = if (d == now.toLocalDate()) FontWeight.Bold else FontWeight.Medium,
                color = if (d == now.toLocalDate()) C.ok else C.sub, modifier = Modifier.width(wide(if (isKorean) 44 else 50)).padding(top = 2.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val list = sessions.filter { it.date == d }
                Holidays.name(d)?.let { Text(it, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = C.miss) }
                if (list.isEmpty()) Text(if (d < now.toLocalDate()) tr("한 운동 없음", "No workouts logged") else tr("쉬는 날", "Rest day"), fontSize = 13.sp, color = C.sub)
                list.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.start.format(HM), fontSize = 13.sp, color = C.sub, modifier = Modifier.width(wide(46)))
                        Row(Modifier.weight(1f)) { ExerciseName(s.name, s.part, color(s), fontSize = 14) }
                        val c = model.changes.firstOrNull { it.isFor(s) }
                        when {
                            s.done -> Chip(tr("완료", "Done"), C.ok, C.okSoft)
                            s.end <= now && PlanOps.key(s) in model.checked -> Chip(tr("안 함", "Skipped"), C.sub, C.soft)
                            s.end <= now -> Chip(tr("기록 없음", "Not logged"), C.miss, C.soft)
                            c != null -> Chip(if (c.from != null) tr("자동 변경", "Moved") else tr("새로 넣음", "Added"), C.warn, C.warnSoft)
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
    Column(Modifier.fillMaxWidth().padding(top = 3.dp).clip(RoundedCornerShape(13.dp)).background(if (fine) C.mint else C.warnSoft).clickable(role = Role.Button) { open = !open }.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Glyph(if (fine) R.drawable.ic_check else R.drawable.ic_info, if (fine) C.ok else C.warn)
            Column(Modifier.weight(1f)) {
                Text(if (fine) tr("내 조건을 모두 지켰어요", "Fits all your rules") else tr("못 지킨 조건이 ${bad.size}개 있어요", "${plural(bad.size, "rule")} not met"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (fine) C.ok else C.warn)
                Text(tr("운동 횟수 · 회복 간격 · 가능한 시간", "Weekly goals · Recovery · Available times"), fontSize = 11.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp))
            }
            Glyph(R.drawable.ic_chevron_16, if (fine) C.ok else C.warn, Modifier.rotate(if (open) 90f else 0f), if (open) tr("접기", "Hide") else tr("자세히", "Details"))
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
        Text(tr("다시 짠 계획", "New plan"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = C.ink)
        Text("${rp.at} · ${rp.cause.replaceFirstChar { it.uppercase() }}", fontSize = 12.5.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
        model.replanNote?.let { Why(it) }
        if (after.isEmpty()) Text(tr("남은 운동이 없어요", "No workouts left"), fontSize = 13.sp, color = C.sub)
        after.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = C.line)
            Column(Modifier.padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${dayLabel(s.date)} ${s.start.format(HM)}", fontSize = 13.sp, color = C.sub, modifier = Modifier.width(wide(68)))
                    ExerciseName(s.name, s.part, color(s), fontSize = 14)
                }
                rp.changes.firstOrNull { it.isFor(s) }?.let { ChangeBox(it, Modifier.padding(top = 8.dp)) }
            }
        }
        // 옮긴 것이 아니라 아예 빠진 칸
        val movedFrom = rp.changes.mapNotNull { it.from }.toSet()
        rp.before.filter { b -> b.start !in movedFrom && rp.after.none { it.activity == b.activity && it.part == b.part && it.start == b.start } }
            .forEach { NoteBox(tr("빠진 운동", "Removed"), "${at(it.start)} ${nameOf(it)}", null, Modifier.padding(top = 8.dp)) }
        rp.reasons.filter { !Reasons.isDiff(it) }.forEach { Why(it) }
        Pill(tr("이걸로 바꾸기", "Use this plan"), { model.acceptReplan() })
        Pill(tr("지금 계획 유지", "Keep current plan"), { model.keepPlan() }, ghost = true)
    }
    Section(tr("지금 계획", "Current plan"))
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
        title = { DialogTitle(tr("${nameOf(s)} 시간 변경", "Change time: ${nameOf(s)}")) },
        text = {
            Column {
                Text(tr("지금 ${dayLabel(s.date)}요일 ${span(s)}", "Current: ${dayLabel(s.date)} ${span(s)}"), fontSize = 13.sp, color = C.sub)
                val list = options
                when {
                    list == null -> Hint(tr("옮길 수 있는 시간을 찾는 중…", "Finding available times…"))
                    pick == null -> Hint(tr("내 조건을 지키면서 옮길 수 있는 시간이 이번 주에 없어요", "No other times this week fit your rules"))
                    else -> {
                        val days = remember(list) { list.groupBy { it.session.date } }
                        val dates = remember(list) { days.keys.toList() }
                        val date = pick.session.date
                        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Wheel(tr("날짜", "Date"), dates, date, { tr("${dayLabel(it)} ${it.monthValue}/${it.dayOfMonth}", "${dayLabel(it)} ${monthDay(it)}") }, Modifier.weight(1f)) { d ->
                                // 날짜를 바꾸면 그날 되는 시간 중 지금 고른 시각과 가장 가까운 것
                                if (d != date) picked = days.getValue(d).minBy { Duration.between(pick.session.start.toLocalTime(), it.session.start.toLocalTime()).abs() }
                            }
                            key(date) { Wheel(tr("시각", "Time"), days.getValue(date), pick, { it.session.start.format(HM) }, Modifier.weight(1f)) { picked = it } }
                        }
                        Hint(tr("내 조건을 지키는 시간만 나와요", "Showing only times that fit your rules"))
                    }
                }
                pick?.caution?.let { Why(tr("피하려던 조건이에요: $it", "On your avoid list: $it")) }
            }
        },
        confirmButton = { TextButton({ pick?.let { model.move(s, it); onClose() } }, enabled = pick != null) { Text(tr("바꾸기", "Change")) } },
        dismissButton = { TextButton(onClose) { Text(tr("닫기", "Close")) } },
    )
}
