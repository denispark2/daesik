package app.workoutplanner.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.data.Celebrate
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.label
import app.workoutplanner.planner.minimumRules
import app.workoutplanner.planner.CheckStatus
import app.workoutplanner.planner.PlanJson
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.Rules
import app.workoutplanner.reminder.Reminders
import app.workoutplanner.health.HealthRecords
import app.workoutplanner.weather.WeatherSync
import android.Manifest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.LaunchedEffect
import androidx.health.connect.client.PermissionController
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val TABS = listOf("오늘", "이번 주", "기록", "변경", "규칙")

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
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                when (tab) {
                    0 -> TodayScreen(model) { tab = 3 }
                    1 -> WeekScreen(model)
                    2 -> RecordScreen(model)
                    3 -> ReplanScreen(model)
                    else -> RulesScreen(model) { tab = 3 }
                }
                Spacer(Modifier.height(14.dp))
            }
            Row(Modifier.fillMaxWidth().background(C.bg).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp)) {
                TABS.forEachIndexed { i, name ->
                    Text(
                        name, fontSize = 12.sp,
                        fontWeight = if (i == tab) FontWeight.Bold else FontWeight.Normal,
                        color = if (i == tab) C.ink else Color(0xFF9A9A9E),
                        modifier = Modifier.weight(1f).clickable { tab = i }.padding(vertical = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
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
            androidx.compose.material3.CircularProgressIndicator(color = C.ink, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(14.dp))
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.ink)
            Spacer(Modifier.height(4.dp))
            Text("규칙이 많으면 몇 초 걸려요", fontSize = 12.sp, color = C.sub)
        }
    }
}

// ---------- ① 오늘 ----------

@Composable
private fun TodayScreen(model: WorkoutModel, toReplan: () -> Unit) {
    val today = LocalDate.now()
    val plan = model.plan ?: return
    val list = plan.sessions.filter { it.date == today }
    val dayNo = java.time.temporal.ChronoUnit.DAYS.between(plan.weekStart, today) + 1
    Title("오늘 할 운동", "${today.monthValue}월 ${today.dayOfMonth}일 (${Reasons.day(today).takeLast(2).take(1)}) · 주간 계획 ${dayNo}일째")
    Card { Rings(model) }
    Card {
        if (list.isEmpty()) Text("오늘은 계획된 운동이 없어요.", fontSize = 14.sp, color = C.sub)
        list.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = C.line)
            SessionRow(s, model.rules.recordPaddingMinutes, onDone = { model.markDone(s) })
        }
        Why(todayWhy(model, list))
    }
    if (list.any { !it.done }) Pill("오늘은 못 해요 → 다시 짜기", { model.skipToday(); toReplan() }, ghost = true)
}

private fun todayWhy(model: WorkoutModel, list: List<PlannedSession>): String {
    val r = model.plan?.reasons.orEmpty()
    val day = list.firstOrNull()?.let { Reasons.day(it.date) }
    return r.firstOrNull { day != null && it.contains(day) } ?: r.firstOrNull() ?: defaultWhy(model)
}

/** 바꾼 이유가 없을 때 (12/04 집 확인: "날씨는 다음 단계에서 연결돼요"가 남아 있었음 — 날씨는 이미 연결됨) */
private fun defaultWhy(model: WorkoutModel): String = when {
    model.rules.activities.none { it.outdoor } -> "규칙대로 짠 계획이에요."
    model.weatherAt != null -> "규칙과 날씨 예보대로 짠 계획이에요."
    else -> "규칙대로 짠 계획이에요. 날씨 예보를 아직 못 받아 날씨는 안 봤어요 ('규칙' 탭 날씨 칸)."
}

@Composable
private fun SessionRow(s: PlannedSession, padding: Int, onDone: (() -> Unit)?) {
    val missed = !s.done && s.end < LocalDateTime.now()
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(s.start.format(HM), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF444444), modifier = Modifier.width(48.dp))
        Dot(s)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(Reasons.what(s), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("준비 포함 ${s.minutes}분 (기록 ${s.minutes - padding}분까지)", fontSize = 12.sp, color = C.sub)
        }
        when {
            s.done -> Chip("완료", C.ok, Color(0xFFE3F5EB))
            missed -> Chip("못 함", C.miss, Color(0xFFFDE8E8))
            onDone != null -> Box(Modifier.clickable(onClick = onDone)) { Chip("끝!", Color.White, C.ok) }
            else -> Chip("예정", Color(0xFF555555), Color(0xFFEEF0F3))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Rings(model: WorkoutModel) {
    // 주 최소 횟수 규칙마다 링 하나 (운동을 추가하면 같이 늘어남)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
        model.rules.minimumRules.forEach { c ->
            val first = model.rules.activities.firstOrNull { c.target.activity == it.id || (c.target.activity == null && it.groupName == c.target.group) }
            val col = if (c.target.part != null) C.leg else color(first?.id ?: "", first?.name ?: model.rules.label(c.target))
            val (have, need) = model.progress(c)
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(64.dp)) {
                        val st = 7.dp.toPx()
                        val sz = Size(size.width - st, size.height - st)
                        val tl = Offset(st / 2, st / 2)
                        drawArc(Color(0xFFECEEF1), 0f, 360f, false, tl, sz, style = Stroke(st))
                        val p = if (need == 0) 1f else (have.toFloat() / need).coerceAtMost(1f)
                        drawArc(col, -90f, 360f * p, false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
                    }
                    Text("$have/$need", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(model.rules.label(c.target), fontSize = 11.sp, color = C.sub, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

// ---------- ② 이번 주 ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekScreen(model: WorkoutModel) {
    val plan = model.plan ?: return
    val end = plan.weekStart.plusDays(6)
    Title("이번 주 계획", "${plan.weekStart.monthValue}/${plan.weekStart.dayOfMonth} ~ ${end.monthValue}/${end.dayOfMonth}")
    FlowRow(Modifier.padding(start = 6.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        plan.sessions.map { Reasons.what(it) to color(it) }.distinct().forEach { (n, c) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(c))
                Text(" $n", fontSize = 11.sp, color = C.sub)
            }
        }
    }
    Card {
        (0L..6L).forEach { i ->
            val d = plan.weekStart.plusDays(i)
            if (i > 0) HorizontalDivider(color = C.line)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(48.dp)) {
                    Text(Reasons.day(d).takeLast(2).take(1), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = if (d == LocalDate.now()) C.ok else Color(0xFF333333))
                    Text("${d.monthValue}/${d.dayOfMonth}", fontSize = 11.sp, color = C.sub)
                }
                val list = plan.sessions.filter { it.date == d }
                if (list.isEmpty()) Text("쉼", fontSize = 11.sp, color = C.sub)
                FlowRow {
                    list.forEach { s ->
                        val missed = !s.done && s.end < LocalDateTime.now()
                        Text(
                            "${s.start.format(HM)} ${Reasons.what(s)}${if (s.done) " ✓" else ""}",
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                            textDecoration = if (missed) TextDecoration.LineThrough else null,
                            modifier = Modifier.padding(end = 4.dp, top = 2.dp, bottom = 2.dp).alpha(if (missed) 0.45f else 1f)
                                .clip(RoundedCornerShape(99.dp)).background(color(s)).padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
    Section("규칙 확인")
    Card {
        plan.checks.forEachIndexed { i, c ->
            if (i > 0) HorizontalDivider(color = C.line)
            Line("${c.status.mark} ${c.rule}", c.detail, when (c.status) {
                CheckStatus.OK -> C.ok; CheckStatus.NOT_POSSIBLE -> C.warn; CheckStatus.VIOLATED -> C.miss
            })
        }
    }
    if (plan.unmet.isNotEmpty()) {
        Section("지킬 수 없는 규칙")
        Card { plan.unmet.forEach { Why("${it.rule}: ${it.reason}") } }
    }
    Pill("주간 목표 달성 보기 (미리보기)", { model.celebrate = Celebrate.WEEK }, ghost = true)
}

// ---------- ③ 기록 비교 (3단계) ----------

@Composable
private fun RecordScreen(model: WorkoutModel) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { granted = runCatching { HealthRecords.granted(ctx) }.getOrDefault(false) }
    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        granted = it.containsAll(HealthRecords.PERMISSIONS)
    }
    Title("계획 vs 실제", "워치 기록 (삼성헬스 → Health Connect)")
    Card {
        val available = HealthRecords.available(ctx)
        Line("Health Connect", if (available) "있음" else "없음 (설치 필요)", if (available) C.ok else C.miss)
        Line("운동 기록 읽기 권한", when (granted) { true -> "허용"; false -> "안 됨"; null -> "확인 중" }, if (granted == true) C.ok else C.warn)
        if (available && granted == false) Pill("권한 허용하기", { ask.launch(HealthRecords.PERMISSIONS) })
        Why("운동 끝나고 ${model.rules.recordCheck.delayMinutes}분 뒤 워치 기록을 봐요. 같은 시간대(앞뒤 ${model.rules.recordCheck.toleranceMinutes}분)에 같은 운동이면 '함', 다른 운동이면 바꿔서 한 걸로, 없으면 다시 짤지 물어봐요. 걷기는 안 셈.")
    }
    val past = model.plan?.sessions.orEmpty().filter { it.end < LocalDateTime.now() }
    if (past.isNotEmpty()) {
        Section("이번 주 지난 운동")
        Card {
            past.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(color = C.line)
                Line("${Reasons.at(s)} ${Reasons.what(s)}", if (s.done) "함" else "기록 없음", if (s.done) C.ok else C.miss)
            }
        }
    }
}

// ---------- ④ 다시 짠 계획 ----------

@Composable
private fun ReplanScreen(model: WorkoutModel) {
    // 다시 짠 계획만 보여주고 바꿀지 유지할지 물음 (누르기 전까지 지금 계획 그대로)
    val rp = model.replan
    val status = when {
        model.pending -> "바꿀지 골라 주세요"
        rp?.decision == "바꿈" -> "이 계획으로 바꿨어요"
        rp?.decision == "유지" -> "지금 계획을 유지했어요 (이 계획은 안 씀)"
        else -> null
    }
    Title("다시 짠 계획", rp?.let { "${it.at} · ${it.cause}" + (status?.let { s -> " · $s" } ?: "") } ?: "아직 다시 짠 적 없음")
    if (rp == null) {
        Card { Text("규칙을 바꾸거나 '오늘은 못 해요'를 누르면 남은 날을 다시 짜서 여기에 보여줘요. 바꿀지 유지할지는 직접 골라요.", fontSize = 14.sp) }
        return
    }
    model.replanNote?.let { Card { Why(it) } }
    Card {
        if (rp.after.isEmpty()) Text("남은 운동 없음", fontSize = 13.sp, color = C.sub)
        rp.after.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = C.line)
            Line("${Reasons.at(s)} ${Reasons.what(s)}", "${s.minutes}분", color(s))
        }
    }
    val why = rp.reasons.filter { !it.startsWith("추가:") && !it.startsWith("빠짐:") }
    if (why.isNotEmpty()) {
        Section("이유")
        Card { why.forEach { Why(it) } }
    }
    if (model.pending) {
        Pill("이걸로 바꾸기", { model.acceptReplan() })
        Pill("지금 계획 유지", { model.keepPlan() }, ghost = true)
    }
}

// ---------- ⑤ 내 규칙 ----------

@Composable
private fun RulesScreen(model: WorkoutModel, toReplan: () -> Unit) {
    val ctx = LocalContext.current
    var draft by remember(model.rules) { mutableStateOf(model.rules) }
    var jsonOpen by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var more by rememberSaveable { mutableStateOf(false) }
    Title("내 규칙", "바꾸고 저장하면 남은 날을 다시 짜요")

    // 자주 고치는 것만 위에, 나머지는 「더 보기」 안 (12/04 사용자 결정 "'내 규칙' 탭도 줄여줘")
    Section("운동")
    Card { ActivityListEditor(draft, { draft = it }) }
    Section("운동 규칙")
    Card { ConstraintListEditor(draft) { draft = it } }
    Section("고정 일정 (강습 등)")
    Card { FixedListEditor(draft) { draft = it } }
    Section("하루")
    Card {
        Stepper("하루 최대", draft.day.maxSessions, "개") { draft = draft.copy(day = draft.day.copy(maxSessions = it)) }
        Stepper("운동 사이", draft.day.minGapMinutes, "분", step = 30) { draft = draft.copy(day = draft.day.copy(minGapMinutes = it)) }
        Stepper("평일 2개는 주", draft.day.weekdayDoubleMaxPerWeek, "회까지") { draft = draft.copy(day = draft.day.copy(weekdayDoubleMaxPerWeek = it)) }
    }
    Section("날씨")
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) model.locateAndRefreshWeather() else msg = "위치 권한이 없어 날씨를 못 받아요"
    }
    Card {
        Line("받은 시각", model.weatherAt?.replace('T', ' ') ?: "아직 없음", if (model.weatherAt != null) C.ok else C.warn)
        model.weatherNote?.let { Why(it) }
        if (model.location == null) Pill("위치 받기", { askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, ghost = true)
        else Pill("날씨 지금 받기", { model.refreshWeather() }, ghost = true)
    }
    msg?.let { Why(it) }
    Pill("저장하고 다시 짜기", {
        model.saveRules(draft); toReplan()
    })
    Pill("처음 질문 다시 하기 (운동 시간·장소 바꾸기)", { model.restartOnboarding() }, ghost = true)

    Toggle("더 보기 (넣는 순서·시간표·날씨 자세히·JSON·알림 테스트)", more) { more = it }
    if (more) {
        Section("넣는 순서")
        Card {
            Ask("최소 횟수 넣는 순서")
            PriorityEditor(draft) { draft = it }
            Ask("빈 시간 채우는 순서")
            FillOrderEditor(draft) { draft = it }
            Stepper("빈 시간 채우기", draft.fill.extraUpToPerDay, "개까지") { draft = draft.copy(fill = draft.fill.copy(extraUpToPerDay = it)) }
            Stepper("기록 보정", draft.recordPaddingMinutes, "분", step = 5) { draft = draft.copy(recordPaddingMinutes = it) }
        }
        Section("시간·일정 (JSON 편집에서 바꿈)")
        Card {
            draft.availability.forEach { a ->
                Line(a.days.joinToString("") { Reasons.day(LocalDate.of(2027, 3, 1).plusDays(it.value - 1L)).takeLast(2).take(1) },
                    a.windows.joinToString(", ") { "${it.start}~${it.end}" })
            }
            draft.exceptions.forEach { Line("예외: ${it.label}", "${it.start.toString().replace('T', ' ')} ~ ${it.end.toString().replace('T', ' ')}") }
            draft.facilities.forEach { f ->
                Line(f.name, "${f.open.start}~${f.open.end}" + f.closures.joinToString("") { " · ${it.label}" })
            }
        }
        Section("날씨 자세히 (기상청 단기예보 + 에어코리아 미세먼지)")
        Card {
            Line("인증키", if (WeatherSync.hasKey()) "있음" else "없음 (local.properties)", if (WeatherSync.hasKey()) C.ok else C.miss)
            Line("위치", model.location?.let { it.adminArea ?: "받음 (시·도 모름)" } ?: "없음", if (model.location != null) C.ok else C.warn)
            Why("앱을 열 때(30분에 한 번)와 매일 아침 5시 반쯤 받아요. 비·눈·미세먼지·추위·폭염 판정이 바뀌면 남은 계획을 다시 짜요. 단기예보는 약 3일 뒤까지라 그 뒤는 날씨 없이 짜고, 매일 새로 받을 때 반영돼요.")
            Pill("위치 다시 받기", { askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, ghost = true)
        }
        Pill("규칙 JSON 편집", { jsonOpen = true }, ghost = true)
        Pill("rules.json 가져오기", {
            val f = File(ctx.getExternalFilesDir(null), "rules.json")
            msg = if (!f.exists()) "파일 없음: ${f.absolutePath}" else runCatching { draft = PlanJson.rules(f.readText()); "가져옴 — 저장을 눌러야 적용돼요" }
                .getOrElse { "읽기 실패: ${it.message}" }
        }, ghost = true)
        Pill("알림 테스트 (10초 뒤)", { Reminders.test(ctx); msg = "10초 뒤 알림이 와요 (알림 권한 필요)" }, ghost = true)
    }

    if (jsonOpen) JsonDialog(draft, onClose = { jsonOpen = false }) { draft = it; jsonOpen = false }
}

@Composable
private fun Stepper(label: String, value: Int, unit: String, step: Int = 1, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        Round("−") { onChange((value - step).coerceAtLeast(0)) }
        Text("$value$unit", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.ok, modifier = Modifier.width(76.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Round("+") { onChange(value + step) }
    }
}

@Composable
private fun Round(t: String, onClick: () -> Unit) =
    Box(Modifier.size(32.dp).clip(CircleShape).background(C.soft).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(t, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }

@Composable
private fun JsonDialog(rules: Rules, onClose: () -> Unit, onApply: (Rules) -> Unit) {
    var text by remember { mutableStateOf(PlanJson.toJson(rules)) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("규칙 JSON") },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 420.dp))
                err?.let { Text(it, color = C.miss, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton({ runCatching { PlanJson.rules(text) }.onSuccess(onApply).onFailure { err = "형식 오류: ${it.message?.take(120)}" } }) { Text("적용") }
        },
        dismissButton = { TextButton(onClose) { Text("닫기") } },
    )
}

