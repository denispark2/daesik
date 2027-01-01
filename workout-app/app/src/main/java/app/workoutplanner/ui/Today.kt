package app.workoutplanner.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import app.workoutplanner.planner.Holidays
import app.workoutplanner.planner.GoalLine
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.R
import app.workoutplanner.data.ManualEntry
import app.workoutplanner.data.Celebrate
import app.workoutplanner.data.PlanOps
import app.workoutplanner.health.HealthRecords
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.Condition
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.SleepAdvice
import app.workoutplanner.planner.TimeAdvice
import app.workoutplanner.planner.Summaries
import app.workoutplanner.planner.dayName
import app.workoutplanner.planner.def
import app.workoutplanner.planner.label
import app.workoutplanner.planner.minimumRules
import app.workoutplanner.planner.monthDay
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.tr
import app.workoutplanner.reminder.Reminders
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
internal fun dayLabel(d: LocalDate) = dayName(d.dayOfWeek)
/** 공휴일이면 날짜 뒤에 붙일 이름: " · 추석" */
internal fun holidayTail(d: LocalDate) = Holidays.name(d)?.let { " · $it" }.orEmpty()
internal fun span(s: PlannedSession) = "${s.start.format(HM)}–${s.shownEnd.format(HM)}"
internal fun nameOf(s: PlannedSession) = shownName(s.name) + (s.part?.let { " · ${shownName(it)}" } ?: "")
internal fun placeOf(model: WorkoutModel, s: PlannedSession) = if (model.rules.def(s.activity).outdoor) tr("실외", "Outdoor") else tr("실내", "Indoor")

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

/**
 * 오늘 (12/14 최종 시안): 날짜 · 「오늘의 운동」 · 예정·완료 개수 → 다음 운동 사진 카드 + 작은 버튼 →
 * 주간 목표 달성률 → 오늘 운동 일정. 종 = 운동 전 알림 설정 (시안엔 없지만 기능이라 오른쪽 위에 둠)
 */
@Composable
internal fun TodayScreen(model: WorkoutModel, toRecords: () -> Unit, toPlan: () -> Unit) {
    val plan = model.plan ?: return
    val now = rememberNow()
    val today = now.toLocalDate()
    val list = plan.sessions.filter { it.date == today }.sortedBy { it.start }
    val left = list.filter { !it.done && PlanOps.key(it) !in model.checked }
    val running = left.firstOrNull { PlanOps.key(it) == model.started?.key }
    // 하던 것 → 아직 안 끝난 것 → 시간은 지났는데 기록이 없는 것
    val main = running ?: left.firstOrNull { it.end > now } ?: left.lastOrNull()
    var moving by remember { mutableStateOf<PlannedSession?>(null) }
    var alarm by remember { mutableStateOf(false) }
    val alarmOn = model.rules.reminderMinutesBefore > 0 && Reminders.canNotify(LocalContext.current)

    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 17.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(tr("${today.monthValue}월 ${today.dayOfMonth}일 ${dayLabel(today)}요일", "${dayLabel(today)}, ${monthDay(today)}") + holidayTail(today), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.sub)
            Text(tr("오늘의 운동", "Today's workouts"), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, letterSpacing = (-0.06).em, lineHeight = 1.17.em, modifier = Modifier.padding(top = 5.dp))
            Text(tr("예정 ${left.size}개 · 완료 ${list.count { it.done }}개", "${left.size} to go · ${list.count { it.done }} done"), fontSize = 13.sp, color = C.sub, modifier = Modifier.padding(top = 6.dp))
        }
        GlyphButton(R.drawable.ic_bell, if (alarmOn) tr("운동 전 알림 설정, 켜짐", "Workout reminders, on") else tr("운동 전 알림 설정, 꺼짐", "Workout reminders, off"), if (alarmOn) C.ink else C.sub.copy(alpha = 0.5f), shift = 13) { alarm = true }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (model.health == HealthRecords.Link.OFF) Card { HealthLink(model) }
        if (model.pending) PendingBanner(model.replan?.cause.orEmpty().replaceFirstChar { it.uppercase() }, toPlan)
        else {
            // 삼성헬스 기록으로 하는 조언 (12/14). 고정 일정(수영 강습 등)만 남은 날은 쉬기 권유 안 함
            val todo = left.filter { it.end > now }
            model.sleepAdvice?.let { a ->
                if (todo.any { !it.fixed }) SleepCard(a, keepsFixed = todo.any { it.fixed }, onRest = { model.restForSleep(); toPlan() }, onKeep = { model.keepAfterSleep() })
            }
            model.timeAdvice?.let { a -> TimeCard(a, onAccept = { model.acceptTime(a); toPlan() }, onDismiss = { model.dismissTime(a) }) }
        }
        Column {
            if (main == null) {
                val next = plan.sessions.firstOrNull { !it.done && it.start > now }
                val met = list.isNotEmpty() && list.all { it.done }
                // 연두 카드: 「오늘 운동 완료!」 또는 「오늘 일정은 여기까지」 + 다음 운동. 다 했으면 튀는 메달 (누르면 축하 화면 다시)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(0f to C.mint, 0.58f to C.mint, 1f to C.bg)).border(1.dp, C.edge, RoundedCornerShape(18.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                list.isEmpty() -> tr("오늘은 쉬는 날", "Rest day today")
                                met -> tr("오늘 운동 완료!", "Today's workouts done!")
                                else -> tr("오늘 일정은 여기까지", "That's it for today")
                            },
                            fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, letterSpacing = (-0.05).em,
                        )
                        Text(
                            next?.let { tr("다음 운동은 ${dayLabel(it.date)}요일 ${it.start.format(HM)} ${nameOf(it)}", "Next: ${nameOf(it)}, ${dayLabel(it.date)} ${it.start.format(HM)}") } ?: tr("이번 주 남은 운동이 없어요", "No workouts left this week"),
                            fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (met) Bouncing("🏅", 34, Modifier.clickable(onClickLabel = tr("축하 다시 보기", "Celebrate again")) { model.celebrate = Celebrate.DAY })
                }
            } else {
                NextCard(model, main, now, isRunning = main === running, alarmOn = alarmOn)
                // 시안의 작은 버튼 2개 + 직접 입력 (기록 탭까지 안 가도 되게)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (main === running) SmallButton(tr("시작 취소", "Undo start")) { model.cancelStart() }
                    else {
                        if (!main.fixed) SmallButton(tr("시간 변경", "Change time")) { moving = main }
                        SmallButton(tr("오늘은 쉬기", "Rest today")) { model.skipToday(); toPlan() }
                        SmallButton(tr("직접 입력", "Log manually")) { model.manual = ManualEntry(main) }
                    }
                }
            }
        }
        Column(Modifier.padding(top = 3.dp)) {
            Heading(tr("주간 목표 달성률", "Weekly goals"), action = tr("기록 보기 →", "History →"), onClick = toRecords)
            GoalRate(model.rules, model.rules.minimumRules.map { g -> model.progress(g).let { (h, n) -> GoalLine(model.rules.label(g.target), h, n, g.target.part != null) } }) { model.celebrate = Celebrate.WEEK }
        }
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Heading(tr("운동 일정", "Schedule"), action = tr("주간 플랜 →", "Weekly plan →"), onClick = toPlan)
            if (list.isEmpty()) Card { Text(tr("오늘은 쉬는 날이에요", "Rest day today"), fontSize = 12.sp, color = C.sub) }
            list.forEach { s -> WorkoutRow(model, s, now, isRunning = s === running) { moving = s } }
        }
    }
    moving?.let { MoveDialog(model, it) { moving = null } }
    if (alarm) ReminderDialog(model, now) { alarm = false }
}

/** 오늘 운동 한 줄: 그림 + 이름, 시각 · 분, 상태 칩. 누르면 할 수 있는 일 (시간 변경·기록 확인) */
@Composable
private fun WorkoutRow(model: WorkoutModel, s: PlannedSession, now: LocalDateTime, isRunning: Boolean, onMove: () -> Unit) {
    val skipped = PlanOps.key(s) in model.checked
    val over = s.end <= now
    val action: (() -> Unit)? = when {
        s.done || skipped -> null
        over -> { { model.checkRecord(s) } }
        s.fixed || isRunning -> null
        else -> onMove
    }
    Column(Modifier.fillMaxWidth().clip(PANEL_SHAPE).background(C.card).border(1.dp, C.line, PANEL_SHAPE)
        .then(if (action != null) Modifier.clickable(role = Role.Button, onClickLabel = if (over) tr("기록 확인", "Check workout") else tr("시간 변경", "Change time"), onClick = action) else Modifier)
        .padding(horizontal = 11.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text((emojiOf(s.activity)?.let { "$it " } ?: "") + nameOf(s), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, letterSpacing = (-0.025).em)
                Text("${s.start.format(HM)} · " + tr("${s.shownMinutes}분", "${s.shownMinutes} min"), fontSize = 11.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp))
            }
            when {
                s.done -> Chip(tr("완료", "Done"), C.forest, Color(0xFFE8F4EE))
                isRunning -> Chip(tr("운동 중", "In progress"), C.ok, C.mint)
                skipped -> Chip(tr("안 함", "Skipped"), C.sub, C.soft)
                over -> Chip(tr("기록 확인", "Check"), C.miss, Color(0xFFF8E7E5))
                else -> Chip(tr("예정", "Planned"), Color(0xFF385286), C.tint)
            }
        }
        InsteadOf(s, Modifier.padding(top = 6.dp))
        if (!s.done) ChangeBox(model, s, Modifier.padding(top = 8.dp))
    }
}

/**
 * 다음 운동 카드 사진: 운동 종류별 사진 25장 중 그 운동 것 (ExerciseImages). 사진 없는 운동은 초록 그러데이션만.
 * 어둡게 덮는 정도는 시안 그대로: 수영 사진·헬스(근력·웨이트) 사진은 시안의 수영·헬스 값, 나머지는 러닝 값
 */
private data class Photo(val id: Int, val bottom: Color, val clear: Float, val stops: Array<Pair<Float, Color>>)

private fun photoOf(id: Int?): Photo? = when (id) {
    null -> null
    R.drawable.ex_pool, R.drawable.ex_open -> Photo(id, Color(0x80173E32), 0.2f, arrayOf(
        0.04f to Color(0xFF173E32), 0.31f to Color(0xF0214F3F), 0.54f to Color(0x982C5F4B), 0.83f to Color(0x1F387257), 1f to Color(0x1F387257)))
    R.drawable.ex_strength, R.drawable.ex_weight -> Photo(id, Color(0x70173E32), 0.2f, arrayOf(
        0.04f to Color(0xFF173E32), 0.31f to Color(0xF3214F3F), 0.55f to Color(0x9E2C5F4B), 0.86f to Color(0x20387257), 1f to Color(0x20387257)))
    else -> Photo(id, Color(0x93173E32), 0.3f, arrayOf(
        0.05f to Color(0xFF173E32), 0.25f to Color(0xFB214F3F), 0.5f to Color(0xB52C5F4B), 0.8f to Color(0x39387257), 1f to Color(0x1C387257)))
}

private val HERO_SHAPE = RoundedCornerShape(20.dp)
private val HERO_BG = Brush.linearGradient(0.03f to C.deep, 0.52f to Color(0xFF2A5847), 1f to C.mid, start = Offset(0f, 0f), end = Offset(1000f, 430f))

/** 다음 운동: 진녹색 + 운동 사진, 이름 크게, 시간·분·실내외, 연두 버튼 */
@Composable
private fun NextCard(model: WorkoutModel, s: PlannedSession, now: LocalDateTime, isRunning: Boolean, alarmOn: Boolean) {
    val over = s.end <= now
    val before = model.rules.reminderMinutesBefore
    val photo = photoOf(ExerciseImages.of(model.rules, s))
    Box(Modifier.fillMaxWidth().heightIn(min = 201.dp).clip(HERO_SHAPE).background(HERO_BG)) {
        if (photo != null) {
            // 사진은 오른쪽 85%에만 (왼쪽 글자 자리는 진녹색)
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                Image(painterResource(photo.id), null, Modifier.fillMaxHeight().fillMaxWidth(0.85f), contentScale = ContentScale.Crop)
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, photo.clear to Color.Transparent, 1f to photo.bottom)))
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(*photo.stops)))
        }
        Column(Modifier.padding(19.dp)) {
            Text(
                when {
                    isRunning -> tr("운동 중", "Working out")
                    over -> tr("기록이 아직 없어요", "Not logged yet")
                    else -> tr("다음 운동", "Next up")
                },
                fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = C.mint,
            )
            Text(nameOf(s), fontSize = 35.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, letterSpacing = (-0.05).em, lineHeight = 1.2.em, modifier = Modifier.padding(top = 7.dp, bottom = 5.dp))
            Text("${span(s)} · " + tr("${s.minutes}분", "${s.minutes} min") + " · ${placeOf(model, s)}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.mint, modifier = Modifier.padding(top = 4.dp))
            // 운동 전 → 시작, 하는 중 → 끝, 시간이 지남 → 기록 확인
            when {
                isRunning -> LimeButton(tr("운동 끝", "Finish")) { model.finish(s) }
                over -> LimeButton(tr("기록 확인", "Check workout")) { model.checkRecord(s) }
                else -> LimeButton(tr("운동 시작", "Start")) { model.start(s) }
            }
            val note = when {
                isRunning -> tr("${model.startedAt?.format(HM)}에 시작했어요", "Started at ${model.startedAt?.format(HM)}")
                over -> tr("했으면 삼성헬스 기록을 확인하거나 직접 입력해요", "Done? Check Samsung Health or log it manually")
                s.date == model.restDay -> tr("오늘은 쉬기로 해서 알림이 안 와요", "Resting today, so no reminders")
                alarmOn && s.start.minusMinutes(before.toLong()) > now -> tr("시작 ${before}분 전 알림", "Reminder $before min before")
                s.start > now && !alarmOn -> tr("알림이 꺼져 있어요. 종을 눌러 켜요", "Reminders are off. Tap the bell to turn them on")
                s.start > now -> (ChronoUnit.MINUTES.between(now, s.start) + 1).let { tr("${it}분 뒤 시작이에요", "Starts in $it min") }
                else -> null
            }
            note?.let { Text(it, fontSize = 11.sp, color = C.mint, modifier = Modifier.padding(top = 7.dp)) }
        }
    }
    ChangeBox(model, s, Modifier.padding(top = 8.dp))
}

@Composable
private fun LimeButton(text: String, onClick: () -> Unit) = Text(
    text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.ink,
    modifier = Modifier.padding(top = 13.dp).heightIn(min = 37.dp).widthIn(min = 84.dp).clip(BUTTON_SHAPE).background(C.lime)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 11.dp, vertical = 8.dp),
    textAlign = TextAlign.Center,
)

/** 어젯밤 잠이 평소보다 적음 → 오늘 쉬기 권유. 권유만 하고 바꾸는 건 [오늘은 쉬기]를 눌러야 */
@Composable
private fun SleepCard(a: SleepAdvice, keepsFixed: Boolean, onRest: () -> Unit, onKeep: () -> Unit) = AdviceCard(
    tag = tr("컨디션", "Condition"),
    title = tr("어젯밤 ${Condition.hm(a.lastMinutes)} 잤어요", "You slept ${Condition.hm(a.lastMinutes)} last night"),
    body = tr(
        "평소(최근 2주 평균 ${Condition.hm(a.usualMinutes)})보다 ${Condition.hm(a.shortBy)} 적어요. 오늘 운동은 쉬고 남은 계획을 다시 짤까요?",
        "That's ${Condition.hm(a.shortBy)} less than usual (2-week average ${Condition.hm(a.usualMinutes)}). Rest today and replan the rest of the week?",
    ) + (if (keepsFixed) tr(" 수영 강습 같은 고정 일정은 그대로 둬요.", " Fixed sessions like lessons stay as they are.") else ""),
    yes = tr("오늘은 쉬기", "Rest today"), no = tr("그대로 하기", "Keep my plan"), onYes = onRest, onNo = onKeep,
)

/** 실제로 운동한 시각이 계획과 자주 다름 → 그 시각에 먼저 넣자고 권유 */
@Composable
private fun TimeCard(a: TimeAdvice, onAccept: () -> Unit, onDismiss: () -> Unit) {
    val days = Summaries.days(a.days)
    AdviceCard(
        tag = tr("운동 시간", "Workout time"),
        title = tr("${days}엔 주로 ${a.usual.format(HM)}쯤 운동했어요", "On ${days.lowercase()} you usually start around ${a.usual.format(HM)}"),
        body = tr(
            "최근 4주 ${a.total}번 중 ${a.near}번이 이 시간 앞뒤였어요. 계획은 주로 ${a.planned.format(HM)}에 잡혔어요. 앞으로 이 시간에 가까운 칸부터 넣을까요? (고정 일정은 그대로)",
            "${a.near} of your last ${a.total} workouts started around then, but the plan usually picked ${a.planned.format(HM)}. Plan around this time from now on? (Fixed sessions stay as they are)",
        ),
        yes = tr("이 시간으로 짜기", "Use this time"), no = tr("괜찮아요", "No thanks"), onYes = onAccept, onNo = onDismiss,
    )
}

@Composable
private fun AdviceCard(tag: String, title: String, body: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(PANEL_SHAPE).background(C.mint).border(1.dp, C.edge, PANEL_SHAPE).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Text(tag, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = C.ok)
    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.ink)
    Text(body, fontSize = 13.sp, color = C.sub)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(yes, onYes, modifier = Modifier.weight(1f).padding(top = 8.dp))
        Pill(no, onNo, ghost = true, modifier = Modifier.weight(1f).padding(top = 8.dp))
    }
}

/** 다시 짠 계획이 기다리는 중 → 플랜 탭에서 고름 */
@Composable
private fun PendingBanner(cause: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(PANEL_SHAPE).background(C.warnSoft).clickable(role = Role.Button, onClick = onClick).padding(14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(tr("다시 짠 계획이 있어요", "New plan ready"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.warn)
        Text(cause, fontSize = 12.sp, color = C.sub)
    }
    Glyph(R.drawable.ic_chevron_16, C.warn)
}
