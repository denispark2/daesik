package app.workoutplanner.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import app.workoutplanner.data.PlanOps
import app.workoutplanner.data.RecordAsk
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.health.HealthRecords

private val TABS = listOf("오늘", "플랜", "기록", "내 설정")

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
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(remember(tab) { ScrollState(0) }).padding(horizontal = 12.dp)) {
                when (tab) {
                    0 -> TodayScreen(model) { tab = WorkoutModel.TAB_PLAN }
                    WorkoutModel.TAB_PLAN -> PlanScreen(model) { tab = 3 }
                    2 -> RecordScreen(model)
                    else -> SettingsScreen(model) { tab = WorkoutModel.TAB_PLAN }
                }
                Spacer(Modifier.height(14.dp))
            }
            HorizontalDivider(color = C.line)
            Row(Modifier.fillMaxWidth().background(C.card).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp)) {
                TABS.forEachIndexed { i, name ->
                    Text(
                        name, fontSize = 13.sp,
                        fontWeight = if (i == tab) FontWeight.Bold else FontWeight.Normal,
                        color = if (i == tab) C.ok else C.sub,
                        modifier = Modifier.weight(1f).clickable { tab = i }.padding(vertical = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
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

/** 지난 운동이 먼저, 삼성헬스 연결은 맨 아래 '데이터 출처'로 (12/08 피그마 의견). */
@Composable
private fun RecordScreen(model: WorkoutModel) {
    val ctx = LocalContext.current
    val now = rememberNow()
    var granted by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { granted = runCatching { HealthRecords.granted(ctx) }.getOrDefault(false) }
    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        granted = it.containsAll(HealthRecords.PERMISSIONS)
    }
    val past = model.plan?.sessions.orEmpty().filter { it.done || it.end <= now }
    Title("기록", "이번 주 ${past.count { it.done }}번 했어요")
    Card {
        if (past.isEmpty()) Text("이번 주 지난 운동이 아직 없어요", fontSize = 14.sp, color = C.sub)
        past.sortedByDescending { it.start }.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = C.line)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ExerciseName(s.name, s.part, color(s))
                    Text("${dayLabel(s.date)}요일 ${span(s)}", fontSize = 13.sp, color = C.sub, modifier = Modifier.padding(start = 17.dp, top = 3.dp))
                }
                if (s.done) {
                    Column(horizontalAlignment = Alignment.End) {
                        Chip("완료", C.ok, C.okSoft)
                        Text(if (PlanOps.key(s) in model.fromWatch) "워치 기록" else "직접 표시", fontSize = 11.5.sp, color = C.sub, modifier = Modifier.padding(top = 3.dp))
                    }
                } else {
                    LinkText("기록 확인") { model.checkRecord(s) }
                }
            }
        }
    }
    Section("데이터 출처")
    Card {
        val available = HealthRecords.available(ctx)
        Line("삼성헬스 (Health Connect)", when {
            !available -> "앱 설치 필요"
            granted == true -> "연결됨"
            granted == false -> "권한 필요"
            else -> "확인 중"
        }, if (available && granted == true) C.ok else C.warn)
        if (available && granted == false) Pill("기록 읽기 허용하기", { ask.launch(HealthRecords.PERMISSIONS) }, ghost = true)
        Hint("운동이 끝나고 ${model.rules.recordCheck.delayMinutes}분 뒤 자동으로 확인해요. 직접 표시한 운동은 워치 기록이 와도 한 번만 세요. 걷기는 안 세요")
    }
}
