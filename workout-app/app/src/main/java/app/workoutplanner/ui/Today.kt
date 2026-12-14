package app.workoutplanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import app.workoutplanner.planner.CountRule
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

/** 오늘: 다음 운동 하나를 진녹색 카드로 크게, 그 아래 이번 주 횟수 (12/08 피그마 디자인). 종 = 운동 전 알림 설정 */
@Composable
internal fun TodayScreen(model: WorkoutModel, toPlan: () -> Unit) {
    val plan = model.plan ?: return
    val now = rememberNow()
    val today = now.toLocalDate()
    val list = plan.sessions.filter { it.date == today }
    val left = list.filter { !it.done && PlanOps.key(it) !in model.checked }
    val running = left.firstOrNull { PlanOps.key(it) == model.started?.key }
    // 하던 것 → 아직 안 끝난 것 → 시간은 지났는데 기록이 없는 것
    val main = running ?: left.firstOrNull { it.end > now } ?: left.lastOrNull()
    var moving by remember { mutableStateOf<PlannedSession?>(null) }
    var alarm by remember { mutableStateOf(false) }
    val alarmOn = model.rules.reminderMinutesBefore > 0 && Reminders.canNotify(LocalContext.current)

    Title(tr("오늘", "Today"), tr("${today.monthValue}월 ${today.dayOfMonth}일 ${dayLabel(today)}요일", "${dayLabel(today)}, ${monthDay(today)}")) {
        GlyphButton(R.drawable.ic_bell, if (alarmOn) tr("운동 전 알림 설정, 켜짐", "Workout reminders, on") else tr("운동 전 알림 설정, 꺼짐", "Workout reminders, off"), if (alarmOn) C.ink else C.sub.copy(alpha = 0.5f), shift = 11) { alarm = true }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
                // 오늘 계획 달성 (다른 운동으로 대신한 것 포함): 튀는 메달 + 칭찬. 메달을 누르면 축하 화면 다시
                if (met) DeepCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Bouncing("🏅", 46, Modifier.clickable(onClickLabel = tr("축하 다시 보기", "Celebrate again")) { model.celebrate = Celebrate.DAY })
                        Text(tr("오늘 계획 달성", "Today's plan done"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.deep,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(C.lime).padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                    Text(tr("잘했어요!\n오늘 할 운동을 다 했어요", "Well done!\nAll of today's workouts are done"), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.card, letterSpacing = (-0.6).sp)
                    Text(
                        tr("${list.size}개 · ${list.sumOf { it.shownMinutes }}분", "${list.size} · ${list.sumOf { it.shownMinutes }} min") +
                            (next?.let { tr(" · 다음은 ${dayLabel(it.date)}요일 ${it.start.format(HM)} ${nameOf(it)}", " · Next: ${nameOf(it)}, ${dayLabel(it.date)} ${it.start.format(HM)}") } ?: ""),
                        fontSize = 13.sp, color = C.deepSub,
                    )
                }
                else DeepCard {
                    Text(if (list.isEmpty()) tr("오늘은\n쉬는 날", "Rest day\ntoday") else if (list.none { it.done }) tr("오늘 남은\n운동이 없어요", "Nothing left\nfor today") else tr("오늘 운동을\n다 했어요", "All done\nfor today"), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = C.card, letterSpacing = (-0.6).sp)
                    Text(
                        next?.let { tr("다음은 ${dayLabel(it.date)}요일 ${it.start.format(HM)} ${nameOf(it)}", "Next: ${nameOf(it)}, ${dayLabel(it.date)} ${it.start.format(HM)}") } ?: tr("이번 주 남은 운동이 없어요", "No workouts left this week"),
                        fontSize = 13.sp, color = C.deepSub,
                    )
                }
                Spacer(Modifier.height(8.dp))
            } else {
                NextCard(model, main, now, isRunning = main === running, alarmOn = alarmOn)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally)) {
                    if (main === running) LinkText(tr("시작 취소", "Undo start"), color = C.sub) { model.cancelStart() }
                    else {
                        if (!main.fixed) LinkText(tr("시간 변경", "Change time")) { moving = main }
                        LinkText(tr("직접 입력", "Log manually")) { model.manual = ManualEntry(main) }
                        LinkText(tr("오늘은 쉬기", "Rest today"), color = C.sub) { model.skipToday(); toPlan() }
                    }
                }
            }
        }
        listOf(tr("오늘 남은 운동", "Still to do today") to left.filter { it !== main }, tr("오늘 한 운동", "Done today") to list.filter { it.done }).forEach { (title, some) ->
            if (some.isNotEmpty()) Section(title)
            some.forEach { s -> SessionCard(model, s, now) { moving = s } }
        }
        Rhythm(model)
        Row(Modifier.fillMaxWidth().clip(ITEM_SHAPE).clickable(role = Role.Button, onClick = toPlan).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("다음 운동까지 미리 확인해요", "See what's next"), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = C.ink)
                Text(tr("이번 주 계획 보기", "View this week's plan"), fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = 3.dp))
            }
            Glyph(R.drawable.ic_chevron_20)
        }
    }
    moving?.let { MoveDialog(model, it) { moving = null } }
    if (alarm) ReminderDialog(model, now) { alarm = false }
}

@Composable
private fun DeepCard(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.deep).padding(22.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
)

@Composable
private fun NextCard(model: WorkoutModel, s: PlannedSession, now: LocalDateTime, isRunning: Boolean, alarmOn: Boolean) {
    val over = s.end <= now
    val before = model.rules.reminderMinutesBefore
    DeepCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    isRunning -> tr("운동 중", "Working out")
                    over -> tr("기록이 아직 없어요", "Not logged yet")
                    else -> "NEXT UP"
                },
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = C.lime, modifier = Modifier.weight(1f),
            )
            Text("${placeOf(model, s)} · " + tr("${s.minutes}분", "${s.minutes} min"), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.deepSub)
        }
        Text(
            if (isRunning || over) nameOf(s) else Summaries.headline(s),
            fontSize = 30.sp, fontWeight = FontWeight.Bold, color = C.card, letterSpacing = (-0.6).sp,
        )
        Row(Modifier.padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s.start.format(HM), fontSize = 29.sp, fontWeight = FontWeight.SemiBold, color = C.card)
            Text("— ${s.end.format(HM)}", fontSize = 18.sp, color = C.deepSub)
        }
        val note = when {
            isRunning -> tr("${model.startedAt?.format(HM)}에 시작했어요", "Started at ${model.startedAt?.format(HM)}")
            over -> tr("했으면 삼성헬스 기록을 확인하거나 직접 입력해요", "Done? Check Samsung Health or log it manually")
            alarmOn && s.start.minusMinutes(before.toLong()) > now -> tr("시작 ${before}분 전에 알려드려요", "Reminder set for $before min before")
            s.start > now && !alarmOn -> tr("알림이 꺼져 있어요. 종을 눌러 켜요", "Reminders are off. Tap the bell to turn them on")
            s.start > now -> (ChronoUnit.MINUTES.between(now, s.start) + 1).let { tr("${it}분 뒤 시작이에요", "Starts in $it min") }
            else -> null
        }
        note?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph(R.drawable.ic_clock)
                Text(it, fontSize = 12.sp, color = C.deepSub)
            }
        }
        ChangeBox(model, s)
        // 운동 전 → 시작, 하는 중 → 끝, 시간이 지남 → 기록 확인
        when {
            isRunning -> LimeButton(tr("운동 끝", "Finish"), R.drawable.ic_check) { model.finish(s) }
            over -> LimeButton(tr("기록 확인", "Check workout"), R.drawable.ic_check) { model.checkRecord(s) }
            else -> LimeButton(tr("운동 시작", "Start"), R.drawable.ic_play) { model.start(s) }
        }
    }
}

@Composable
private fun LimeButton(text: String, icon: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(PANEL_SHAPE).background(C.lime).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
) {
    Glyph(icon, C.deep)
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.deep)
}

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
    Modifier.fillMaxWidth().clip(PANEL_SHAPE).background(C.okSoft).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Text(tag, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = C.ok)
    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.ink)
    Text(body, fontSize = 13.sp, color = C.sub)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(yes, onYes)
        Pill(no, onNo, ghost = true)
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

/** 이번 주의 리듬: 운동마다 카드 하나(한 줄에 3개), 부위 목표는 아래 한 줄씩 */
@Composable
private fun Rhythm(model: WorkoutModel) {
    val (parts, goals) = model.rules.minimumRules.partition { it.target.part != null }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("이번 주의 리듬", "This week's progress"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.weight(1f))
            // 목표보다 더 한 것은 합계에 안 넣음 (헬스 5번으로 러닝 몫을 채운 것처럼 보이지 않게)
            val have = goals.sumOf { g -> model.progress(g).let { (h, n) -> minOf(h, n) } }
            if (goals.isNotEmpty()) Text("$have / ${goals.sumOf { it.min }}" + tr("회", ""), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.sub)
        }
        // 주간 목표를 다 채움: 라임색 띠 + 튀는 트로피 (누르면 축하 화면 다시)
        val all = model.rules.minimumRules
        if (all.isNotEmpty() && all.all { model.progress(it).let { (h, n) -> h >= n } }) Row(
            Modifier.fillMaxWidth().clip(PANEL_SHAPE).background(C.lime).clickable(role = Role.Button) { model.celebrate = Celebrate.WEEK }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Bouncing("🏆", 28)
            Column {
                Text(tr("주간 목표 달성!", "Weekly goals reached!"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.deep)
                Text(tr("이번 주 정말 잘했어요. 남은 운동은 보너스예요", "Great week! Anything more is a bonus"), fontSize = 12.sp, color = C.deep)
            }
        }
        if (goals.isEmpty()) Text(tr("정한 주 횟수가 없어요", "No weekly goals set"), fontSize = 13.sp, color = C.sub)
        goals.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { g -> Box(Modifier.weight(1f)) { GoalCard(model, g) } }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        parts.forEach { p ->
            val (have, need) = model.progress(p)
            Row {
                Text(tr("${Summaries.partOf(model.rules, p.target)} 목표", "${Summaries.partOf(model.rules, p.target)} goal"), fontSize = 12.sp, color = C.sub, modifier = Modifier.weight(1f))
                Text(tr("$have / ${need}회", "$have / $need"), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.sub)
            }
        }
    }
}

@Composable
private fun GoalCard(model: WorkoutModel, g: CountRule) {
    val (have, need) = model.progress(g)
    val name = model.rules.label(g.target)
    val first = model.rules.activities.firstOrNull { g.target.activity == it.id || (g.target.activity == null && it.groupName == g.target.group) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Dot(color(first?.id ?: "", first?.name ?: name))
            Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.ink, maxLines = 1)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("$have", fontSize = 27.sp, fontWeight = FontWeight.SemiBold, color = C.ink)
            Text("/ $need", fontSize = 13.sp, color = C.sub)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(need) { i -> Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i < have) C.ok else C.line)) }
        }
    }
}
