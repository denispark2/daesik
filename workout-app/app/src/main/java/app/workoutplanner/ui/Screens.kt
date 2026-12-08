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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import app.workoutplanner.R
import app.workoutplanner.data.PlanOps
import app.workoutplanner.data.RecordAsk
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.health.HealthRecords
import app.workoutplanner.planner.PlannedSession

/** 이름, 아이콘. 설정 아이콘만 고른 탭용 그림이 따로 (안쪽 동그라미가 바탕색) */
private val TABS = listOf(
    "오늘" to R.drawable.ic_home, "플랜" to R.drawable.ic_plan, "기록" to R.drawable.ic_record, "내 설정" to R.drawable.ic_settings,
)

@Composable
fun WorkoutApp(model: WorkoutModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // 질문 끝나면 날씨용 위치 권한 (대략 위치) → 허용하면 위치 한 번 받고 날씨 받아 다시 짬
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) model.locateAndRefreshWeather()
    }
    when (model.needsOnboarding) {
        null -> { Box(Modifier.fillMaxSize().background(C.bg)); return }
        true -> {
            Box(Modifier.fillMaxSize()) {
                Onboarding {
                    if (model.working != null) return@Onboarding // 계산 중에 또 누름
                    model.finishOnboarding(it); tab = 0
                    if (model.location == null) askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                model.working?.let { Working(it) }
            }
            return
        }
        false -> Unit
    }
    model.requestedTab?.let { tab = it; model.requestedTab = null }
    Box(Modifier.fillMaxSize().background(C.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(Modifier.weight(1f).verticalScroll(remember(tab) { ScrollState(0) }).padding(horizontal = 24.dp)) {
                when (tab) {
                    0 -> TodayScreen(model) { tab = WorkoutModel.TAB_PLAN }
                    WorkoutModel.TAB_PLAN -> PlanScreen(model) { tab = WorkoutModel.TAB_SETTINGS }
                    2 -> RecordScreen(model) { tab = 0 }
                    else -> SettingsScreen(model) { tab = WorkoutModel.TAB_PLAN }
                }
                Spacer(Modifier.height(24.dp))
            }
            HorizontalDivider(color = C.line)
            Row(Modifier.fillMaxWidth().background(C.card).navigationBarsPadding().padding(horizontal = 12.dp)) {
                TABS.forEachIndexed { i, (name, icon) ->
                    val on = i == tab
                    Column(
                        Modifier.weight(1f).selectable(on, role = Role.Tab) { tab = i }.padding(top = 10.dp, bottom = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (icon == R.drawable.ic_settings) Glyph(if (on) R.drawable.ic_settings_on else icon)
                        else Glyph(icon, if (on) C.ok else C.sub)
                        Text(name, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) C.ok else C.sub)
                    }
                }
            }
        }
        model.recordAsk?.let { RecordDialog(model, it) }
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
            Text("규칙이 많으면 몇 초 걸려요", fontSize = 12.sp, color = C.sub)
        }
    }
}

// ---------- 기록 ----------

/** 「기록 확인」에서 같은 운동 기록을 못 찾았을 때. 한 번 '함'이 되면 나중에 워치 기록이 와도 다시 안 셈. */
@Composable
private fun RecordDialog(model: WorkoutModel, ask: RecordAsk) = AlertDialog(
    onDismissRequest = { model.recordAsk = null },
    containerColor = C.card,
    title = { Text("기록 확인", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
    text = { Text(ask.text, fontSize = 14.sp) },
    confirmButton = { TextButton({ model.recordAsk = null; model.markDone(ask.session) }) { Text("계획대로 했어요") } },
    dismissButton = {
        Row {
            TextButton({ model.recordAsk = null; model.replanAfterCheck(PlanOps.key(ask.session), ask.actual) }) { Text("다시 짜기") }
            TextButton({ model.recordAsk = null }) { Text("닫기") }
        }
    },
)

/** 이번 주·이번 달에 한 횟수와 시간, 지난 운동 목록, 맨 아래 기록을 가져오는 곳 (12/08 피그마 디자인). */
@Composable
private fun RecordScreen(model: WorkoutModel, toToday: () -> Unit) {
    val now = rememberNow()
    var month by rememberSaveable { mutableStateOf(false) }
    val thisWeek = model.plan?.sessions.orEmpty().filter { it.done || it.end <= now }
    val list = if (!month) thisWeek else (model.history + thisWeek.filter { !it.done })
        .filter { it.date.year == now.year && it.date.monthValue == now.monthValue }
    val done = list.filter { it.done }

    Title("기록", "꾸준함이 쌓이는 곳")
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.okSoft).padding(4.dp)) {
            listOf(false to "이번 주", true to "이번 달").forEach { (m, name) ->
                val on = m == month
                Text(
                    name, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) C.ok else C.sub, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (on) C.card else Color.Transparent)
                        .selectable(on, role = Role.Tab) { month = m }.padding(8.dp),
                )
            }
        }
        Row(Modifier.padding(top = 2.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Total("완료한 운동", done.size, "회", Modifier.weight(1f))
            Total("총 운동 시간", done.sumOf { it.minutes }, "분", Modifier.weight(1f))
        }
        if (list.isEmpty()) EmptyRecords(if (model.history.isEmpty()) "첫 운동을 기다리고 있어요" else "${if (month) "이번 달" else "이번 주"} 첫 운동을 기다려요", toToday)
        else Card {
            list.sortedByDescending { it.start }.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(color = C.line)
                RecordRow(model, s)
            }
        }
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
    Text("운동을 마치면 이곳에\n나만의 기록이 쌓여요.", fontSize = 13.sp, color = C.sub, textAlign = TextAlign.Center)
    Text(
        "오늘 운동 확인", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = C.ok, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.okSoft).clickable(role = Role.Button, onClick = toToday).padding(11.dp),
    )
}

@Composable
private fun RecordRow(model: WorkoutModel, s: PlannedSession) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        ExerciseName(s.name, s.part, color(s))
        Text("${s.date.monthValue}/${s.date.dayOfMonth} ${dayLabel(s.date)} ${span(s)}", fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(start = 16.dp, top = 2.dp))
    }
    if (s.done) {
        Column(horizontalAlignment = Alignment.End) {
            Chip("완료", C.ok, C.okSoft)
            Text(if (PlanOps.key(s) in model.fromWatch) "워치 기록" else "직접 표시", fontSize = 11.sp, color = C.sub, modifier = Modifier.padding(top = 3.dp))
        }
    } else {
        LinkText("기록 확인") { model.checkRecord(s) }
    }
}

@Composable
private fun Source(model: WorkoutModel) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { granted = runCatching { HealthRecords.granted(ctx) }.getOrDefault(false) }
    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        granted = it.containsAll(HealthRecords.PERMISSIONS)
    }
    val available = HealthRecords.available(ctx)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("기록을 가져오는 곳")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(C.okSoft).padding(10.dp)) { Glyph(R.drawable.ic_sync) }
            Column(Modifier.weight(1f)) {
                Text("삼성헬스", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.ink)
                Text("Health Connect", fontSize = 11.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp))
            }
            Text(
                when {
                    !available -> "앱 설치 필요"
                    granted == true -> "연결됨"
                    granted == false -> "권한 필요"
                    else -> "확인 중"
                },
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (available && granted == true) C.ok else C.warn,
            )
        }
        if (available && granted == false) Pill("기록 읽기 허용하기", { ask.launch(HealthRecords.PERMISSIONS) }, ghost = true, modifier = Modifier)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("운동 종료 ${model.rules.recordCheck.delayMinutes}분 뒤 자동으로 확인해요.", fontSize = 12.sp, color = C.sub)
            Text("직접 완료한 운동도 한 번만 집계해요.\n걷기는 운동 횟수에 포함하지 않아요.", fontSize = 12.sp, color = C.sub)
        }
    }
}
