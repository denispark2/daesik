package app.workoutplanner.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.R
import app.workoutplanner.data.ManualEntry
import app.workoutplanner.data.PlanOps
import app.workoutplanner.data.RecordAsk
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.WeekReports
import app.workoutplanner.planner.monthDay
import app.workoutplanner.planner.tr

/** 이름, 아이콘 (12/14 최종 시안 하단 바) */
private val TABS get() = listOf(
    tr("오늘", "Today") to R.drawable.ic_tab_today, tr("플랜", "Plan") to R.drawable.ic_tab_plan, tr("기록", "History") to R.drawable.ic_tab_record, tr("내 설정", "Settings") to R.drawable.ic_tab_settings,
)

/** 바탕: 오른쪽 위에서 퍼지는 연두빛 (시안 radial-gradient(105% 45% at 98% 0%, #E8F1E3, #F6F7F3 55%)) */
private fun Modifier.paper() = drawBehind {
    drawRect(C.bg)
    val rx = size.width * 1.05f
    val ry = size.height * 0.45f
    val center = androidx.compose.ui.geometry.Offset(size.width * 0.98f, 0f)
    scale(1f, ry / rx, pivot = center) {
        drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(0f to C.mint, 0.55f to C.bg, 1f to C.bg, center = center, radius = rx), rx, center)
    }
}

@Composable
fun WorkoutApp(model: WorkoutModel) {
    // 하단 버튼 또는 옆으로 밀어서 넘김 (12/16). 버튼은 바로, 밀면 손가락을 따라 넘어감
    val pager = rememberPagerState { TABS.size }
    val go = { i: Int -> pager.requestScrollToPage(i) }
    // 고치던 설정은 다른 탭으로 밀었다 돌아와도 남음 (저장하거나 취소할 때까지)
    val draft = remember(model.rules) { mutableStateOf(model.rules) }
    // 내 설정 안에서 연 화면 (후기·백업·개인정보). 빈 글자 = 설정 목록
    val settingsPage = rememberSaveable { mutableStateOf("") }
    // 질문 끝나면 날씨용 위치 권한 (대략 위치) → 허용하면 위치 한 번 받고 날씨 받아 다시 짬
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) model.locateAndRefreshWeather()
    }
    when (model.needsOnboarding) {
        null -> { Box(Modifier.fillMaxSize().background(C.bg)); return }
        true -> {
            Box(Modifier.fillMaxSize()) {
                Onboarding(model) {
                    if (model.working != null) return@Onboarding // 계산 중에 또 누름
                    model.finishOnboarding(it); go(0)
                    if (model.location == null) askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                model.working?.let { Working(it) }
            }
            return
        }
        false -> Unit
    }
    LaunchedEffect(model.requestedTab) { model.requestedTab?.let { go(it); model.requestedTab = null } }
    Box(Modifier.fillMaxSize().paper()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                // 다른 탭에 갔다 오면 맨 위부터
                Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(remember { ScrollState(0) }).padding(horizontal = 25.dp)) {
                    when (page) {
                        0 -> TodayScreen(model, toRecords = { go(2) }) { go(WorkoutModel.TAB_PLAN) }
                        WorkoutModel.TAB_PLAN -> PlanScreen(model) { go(WorkoutModel.TAB_SETTINGS) }
                        2 -> RecordScreen(model) { go(0) }
                        else -> SettingsScreen(model, draft, settingsPage)
                    }
                    Spacer(Modifier.height(24.dp))
                }
                if (page == WorkoutModel.TAB_SETTINGS && settingsPage.value.isEmpty()) SaveBar(model, draft) { go(WorkoutModel.TAB_PLAN) }
                }
            }
            HorizontalDivider(color = C.edge)
            Row(Modifier.fillMaxWidth().background(C.card).navigationBarsPadding().padding(horizontal = 12.dp)) {
                TABS.forEachIndexed { i, (name, icon) ->
                    val on = i == pager.currentPage
                    Column(
                        Modifier.weight(1f).heightIn(min = 56.dp).selectable(on, role = Role.Tab) { go(i) }.padding(top = 9.dp, bottom = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Glyph(icon, if (on) C.ok else C.sub2)
                        Text(name, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, color = if (on) C.ok else C.sub2, maxLines = 1)
                    }
                }
            }
        }
        model.recordAsk?.let { RecordDialog(model, it) }
        model.manual?.let { ManualDialog(model, it) }
        model.celebrate?.let { Celebration(it) { model.celebrate = null } }
        model.working?.let { Working(it) }
    }
}

/** 계획 짜는 동안 화면 전체를 덮고 문장 + 도는 표시. 뒤 화면은 눌리지 않음. */
@Composable
private fun Working(text: String) {
    Box(
        Modifier.fillMaxSize().background(Color(0x66000000))
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.clip(RoundedCornerShape(16.dp)).background(C.card).padding(horizontal = 28.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.material3.CircularProgressIndicator(color = C.ok, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(14.dp))
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.ink)
            Spacer(Modifier.height(4.dp))
            Text(tr("조건이 많으면 몇 초 걸려요", "This can take a few seconds"), fontSize = 12.sp, color = C.sub)
        }
    }
}

// ---------- 기록 ----------

/** 「기록 확인」에서 삼성헬스 기록을 못 찾았을 때 */
@Composable
private fun RecordDialog(model: WorkoutModel, ask: RecordAsk) = AlertDialog(
    onDismissRequest = { model.recordAsk = null },
    containerColor = C.card,
    title = { DialogTitle(tr("기록 확인", "Check workout")) },
    text = { Text(ask.text, fontSize = 14.sp) },
    confirmButton = { TextButton({ model.recordAsk = null; model.manual = ManualEntry(ask.session) }) { Text(tr("직접 입력", "Log manually")) } },
    dismissButton = {
        Row {
            TextButton({ model.recordAsk = null; model.replanAfterCheck(listOf(PlanOps.key(ask.session))) }) { Text(tr("다시 짜기", "Replan")) }
            TextButton({ model.recordAsk = null }) { Text(tr("닫기", "Close")) }
        }
    },
)

/** 이번 주·이번 달에 한 횟수와 시간, 지난 운동 목록, 맨 아래 기록을 가져오는 곳 (12/08 피그마 디자인). */
@Composable
private fun RecordScreen(model: WorkoutModel, toToday: () -> Unit) {
    val now = rememberNow()
    var month by rememberSaveable { mutableStateOf(false) }
    // 주간: back = 몇 주 전. 이번 주는 계획 칸 포함(못 한 것·남은 것도 피드백에 씀), 지난 주는 한 운동만 남아 있음
    var back by rememberSaveable { mutableIntStateOf(0) }
    val monday = model.plan?.weekStart ?: PlanOps.thisWeek()
    val week = monday.minusWeeks(back.toLong())
    fun inWeek(d: java.time.LocalDate, w: java.time.LocalDate) = d >= w && d < w.plusDays(7)
    val weekAll = if (back == 0) model.plan?.sessions.orEmpty() else model.history.filter { inWeek(it.date, week) }
    val report = remember(weekAll, model.history, model.rules, now.toLocalDate(), now.hour) {
        WeekReports.build(
            model.rules, week, weekAll, model.history.filter { inWeek(it.date, week.minusDays(7)) }, now,
            hasLastWeek = model.history.any { it.date < week },
        )
    }
    val thisWeek = weekAll.filter { it.done || it.end <= now }
    val list = if (!month) thisWeek else (model.history + model.plan?.sessions.orEmpty().filter { !it.done && it.end <= now })
        .filter { it.date.year == now.year && it.date.monthValue == now.monthValue }
    val done = list.filter { it.done }

    Title(tr("기록", "History"), tr("꾸준함이 쌓이는 곳", "Every workout counts"))
    Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
        // 이번 주 / 이번 달: 연한 바탕 안에 고른 쪽만 흰 칸
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(C.tint).border(1.dp, C.line, RoundedCornerShape(11.dp)).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(false to tr("이번 주", "This week"), true to tr("이번 달", "This month")).forEach { (m, name) ->
                val on = m == month
                Box(
                    Modifier.weight(1f).heightIn(min = 34.dp).shadow(if (on) 1.dp else 0.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(if (on) C.card else Color.Transparent)
                        .selectable(on, role = Role.Tab) { month = m },
                    contentAlignment = Alignment.Center,
                ) { Text(name, fontSize = 13.sp, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Normal, color = if (on) C.ink else C.sub, textAlign = TextAlign.Center) }
            }
        }
        if (month) Row(Modifier.padding(top = 2.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Total(tr("완료한 운동", "Workouts"), done.size, tr("회", ""), Modifier.weight(1f))
            Total(tr("총 운동 시간", "Total time"), done.sumOf { it.shownMinutes }, tr("분", "min"), Modifier.weight(1f))
        }
        else {
            WeekNav(week, back, older = model.history.any { it.date < week }, onBack = { back++ }, onForward = { back-- })
            // 시안 순서: 요약 → 주간 목표 달성률 → 요일별 시간 → 피드백 → 운동별 → 운동 기록
            ReportCard(report) { model.celebrate = app.workoutplanner.data.Celebrate.WEEK }
            Column { Heading(tr("주간 목표 달성률", "Weekly goals")); GoalRate(model.rules, report.goals) { model.celebrate = app.workoutplanner.data.Celebrate.WEEK } }
            DailyBars(report, now.toLocalDate())
            FeedbackList(report)
            ActivityList(report)
            if (list.isNotEmpty()) Section(tr("운동 기록", "Workouts"))
        }
        model.syncNote?.let { Text(it, fontSize = 12.sp, color = C.ok, modifier = Modifier.fillMaxWidth().clip(PANEL_SHAPE).background(C.okSoft).padding(12.dp)) }
        if (list.isEmpty()) EmptyRecords(
            when {
                model.history.isEmpty() -> tr("첫 운동을 기다리고 있어요", "No workouts yet")
                month -> tr("이번 달 첫 운동을 기다려요", "No workouts this month")
                back > 0 -> tr("이 주에 한 운동이 없어요", "No workouts that week")
                else -> tr("이번 주 첫 운동을 기다려요", "No workouts this week")
            },
            toToday,
        )
        else Card {
            list.sortedByDescending { it.start }.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(color = C.line)
                RecordRow(model, s)
            }
        }
        Pill(tr("+ 운동 직접 기록", "+ Log workout"), { model.manual = ManualEntry(null) }, ghost = true, modifier = Modifier)
        Source(model)
    }
}

@Composable
private fun Total(label: String, value: Int, unit: String, modifier: Modifier) = Column(modifier) {
    Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.sub)
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("$value", fontSize = 42.sp, fontWeight = FontWeight.SemiBold, color = C.ink)
        Text(unit, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.sub)
    }
}

@Composable
private fun EmptyRecords(title: String, toToday: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(CARD_SHAPE).background(C.card).padding(start = 24.dp, end = 24.dp, top = 30.dp, bottom = 26.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    Glyph(R.drawable.ic_calendar_check)
    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = C.ink)
    Text(tr("운동을 마치면 이곳에\n나만의 기록이 쌓여요.", "Completed workouts\nwill appear here."), fontSize = 13.sp, color = C.sub, textAlign = TextAlign.Center)
    Text(
        tr("오늘 운동 확인", "View today's workout"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.ok, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.okSoft).clickable(role = Role.Button, onClick = toToday).padding(11.dp),
    )
}

@Composable
private fun RecordRow(model: WorkoutModel, s: PlannedSession) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        // 운동 사진: 삼성헬스 기록이면 워치가 잰 종류, 아니면 그 운동의 종류 (ExerciseImages)
        WorkoutThumb(ExerciseImages.of(model.rules, s), modifier = Modifier.padding(end = 10.dp))
        Column(Modifier.weight(1f)) {
            ExerciseName(s.name, s.part, color(s))
            Text(
                tr("${s.date.monthValue}/${s.date.dayOfMonth} ${dayLabel(s.date)}", "${dayLabel(s.date)}, ${monthDay(s.date)}") + " ${span(s)}" + if (s.done) tr(" · ${s.shownMinutes}분", " · ${s.shownMinutes} min") else "",
                fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(start = 16.dp, top = 2.dp),
            )
            InsteadOf(s, Modifier.padding(start = 16.dp, top = 4.dp))
        }
        if (s.done) Chip(tr("완료", "Done"), C.ok, C.okSoft)
        else if (PlanOps.key(s) in model.checked) Chip(tr("안 함", "Skipped"), C.sub, C.soft)
        else LinkText(tr("기록 확인", "Check workout")) { model.checkRecord(s) }
    }
    if (s.done) DoneActions(model, s, Modifier.padding(start = 16.dp))
}

@Composable
private fun Source(model: WorkoutModel) = Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
    Section(tr("기록을 가져오는 곳", "Synced from"))
    Card {
    HealthLink(model)
    Text(
        tr("앱을 열 때와 운동이 끝나고 ${model.rules.recordCheck.delayMinutes}분 뒤에 맞춰요. 삼성헬스에서 고치거나 지운 기록도 그대로 따라가요.\n걷기와 일립티컬(걷기가 잘못 기록된 것)은 운동 횟수에 포함하지 않아요.", "Syncs when you open the app and ${model.rules.recordCheck.delayMinutes} min after each workout, including edits and deletions.\nWalking and elliptical (mislogged walks) aren't counted."),
        fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = 8.dp),
    )
    if (model.syncedAt != null) Pill(tr("지금 맞추기", "Sync now"), { model.syncNow() }, ghost = true)
    }
}
