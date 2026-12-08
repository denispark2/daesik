package app.workoutplanner.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.data.Celebrate
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.PlanJson
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Summaries
import app.workoutplanner.planner.Target
import app.workoutplanner.planner.TimeWindow
import app.workoutplanner.planner.countRules
import app.workoutplanner.planner.groups
import app.workoutplanner.planner.withMinimum
import app.workoutplanner.reminder.Reminders
import app.workoutplanner.weather.WeatherSync
import java.io.File
import java.time.Duration
import java.time.LocalTime

/**
 * 내 설정: 칸마다 읽기 쉬운 문장 하나로 보여주고, 누르면 그 칸만 펼쳐서 고침 (12/08 피그마 의견).
 * 운동 목표 / 가능한 시간 / 고정 일정 / 회복·배치 조건 / 날씨. 나머지는 「더 보기」.
 */
@Composable
internal fun SettingsScreen(model: WorkoutModel, toPlan: () -> Unit) {
    val ctx = LocalContext.current
    var draft by remember(model.rules) { mutableStateOf(model.rules) }
    var open by rememberSaveable { mutableStateOf("") }
    var jsonOpen by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var more by rememberSaveable { mutableStateOf(false) }
    val changed = draft != model.rules
    val toggle = { title: String -> open = if (open == title) "" else title }

    Title("내 설정", if (changed) "아직 저장 안 했어요. 아래 저장 버튼을 눌러야 반영돼요" else "누르면 펼쳐서 고칠 수 있어요")

    SettingCard("운동 목표", Summaries.goals(draft), open, toggle) {
        ActivityListEditor(draft, { draft = it })
        Ask("주에 몇 번 이상")
        draft.groups.forEach { g ->
            val t = Target(group = g)
            val rule = draft.countRules.firstOrNull { it.target == t }
            Stepper(g, rule?.min ?: 0, "회") { draft = draft.withMinimum(t, it.coerceAtMost(rule?.max ?: 7)) }
        }
    }
    SettingCard("가능한 시간", Summaries.times(draft).replace(" · ", "\n"), open, toggle) { TimeEditor(draft) { draft = it } }
    SettingCard("고정 일정", Summaries.fixed(draft), open, toggle) { FixedListEditor(draft) { draft = it } }
    SettingCard("회복·배치 조건", Summaries.conditions(draft), open, toggle) {
        ConstraintListEditor(draft, show = { !Summaries.isGoal(it) }) { draft = it }
        Ask("하루")
        Stepper("하루 최대", draft.day.maxSessions, "개") { draft = draft.copy(day = draft.day.copy(maxSessions = it)) }
        Stepper("운동 사이", draft.day.minGapMinutes, "분", step = 30) { draft = draft.copy(day = draft.day.copy(minGapMinutes = it)) }
        Stepper("평일 2개는 주", draft.day.weekdayDoubleMaxPerWeek, "회까지") { draft = draft.copy(day = draft.day.copy(weekdayDoubleMaxPerWeek = it)) }
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) model.locateAndRefreshWeather() else msg = "위치 권한이 없어 날씨를 못 받아요"
    }
    SettingCard("날씨", model.weatherAt?.let { "${it.replace('T', ' ')}에 받음" } ?: "아직 못 받았어요", open, toggle) {
        model.weatherNote?.let { Why(it) }
        Line("인증키", if (WeatherSync.hasKey()) "있음" else "없음 (local.properties)", if (WeatherSync.hasKey()) C.ok else C.miss)
        Line("위치", model.location?.let { it.adminArea ?: "받음 (시·도 모름)" } ?: "없음", if (model.location != null) C.ok else C.warn)
        Hint("앱을 열 때와 매일 아침 5시 반쯤 받아요. 예보가 바뀌면 남은 계획을 다시 짜서 물어봐요. 예보는 약 3일 뒤까지만 있어요")
        if (model.location != null) Pill("날씨 지금 받기", { model.refreshWeather() }, ghost = true)
        Pill(if (model.location == null) "위치 받기" else "위치 다시 받기", { askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, ghost = true)
    }
    msg?.let { Why(it) }
    if (changed) {
        Pill("저장하고 다시 짜기", { model.saveRules(draft); toPlan() })
        Pill("바꾼 것 취소", { draft = model.rules }, ghost = true)
    }
    Spacer(Modifier.height(10.dp))

    Toggle("더 보기", more) { more = it }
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
        if (draft.exceptions.isNotEmpty() || draft.facilities.isNotEmpty()) {
            Section("예외 일정·시설 (JSON 편집에서 바꿈)")
            Card {
                draft.exceptions.forEach { Line("예외: ${it.label}", "${it.start.toString().replace('T', ' ')} ~ ${it.end.toString().replace('T', ' ')}", C.ink) }
                draft.facilities.forEach { f -> Line(f.name, "${f.open.start}~${f.open.end}" + f.closures.joinToString("") { " · ${it.label}" }, C.ink) }
            }
        }
        Pill("처음 질문 다시 하기 (장소·날씨 기준·알림)", { model.restartOnboarding() }, ghost = true)
        Pill("규칙 JSON 편집", { jsonOpen = true }, ghost = true)
        Pill("rules.json 가져오기", {
            val f = File(ctx.getExternalFilesDir(null), "rules.json")
            msg = if (!f.exists()) "파일 없음: ${f.absolutePath}" else runCatching { draft = PlanJson.rules(f.readText()); "가져옴 — 저장을 눌러야 적용돼요" }
                .getOrElse { "읽기 실패: ${it.message}" }
        }, ghost = true)
        Pill("알림 테스트 (10초 뒤)", { Reminders.test(ctx); msg = "10초 뒤 알림이 와요 (알림 권한 필요)" }, ghost = true)
        Pill("주간 목표 달성 화면 미리보기", { model.celebrate = Celebrate.WEEK }, ghost = true)
    }

    if (jsonOpen) JsonDialog(draft, onClose = { jsonOpen = false }) { draft = it; jsonOpen = false }
}

/** 제목 + 한 줄 문장. 누르면 고치는 칸이 펼쳐짐 (한 번에 하나만) */
@Composable
private fun SettingCard(title: String, summary: String, opened: String, onToggle: (String) -> Unit, content: @Composable ColumnScope.() -> Unit) = Card {
    val open = opened == title
    Row(Modifier.fillMaxWidth().clickable { onToggle(title) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, color = C.sub)
            Text(summary, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = C.ink, modifier = Modifier.padding(top = 3.dp))
        }
        Text(if (open) "접기" else "수정", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = C.ok, modifier = Modifier.padding(start = 12.dp))
    }
    if (open) {
        HorizontalDivider(color = C.line, modifier = Modifier.padding(vertical = 12.dp))
        content()
    }
}

/** 시간대마다 시작·끝을 30분씩. 시간대를 새로 넣거나 빼는 것은 처음 질문에서 */
@Composable
private fun TimeEditor(rules: Rules, onChange: (Rules) -> Unit) {
    fun set(ai: Int, wi: Int, w: TimeWindow) {
        if (Duration.between(w.start, w.end).toMinutes() < 30) return // 시작이 끝을 넘거나 30분보다 짧아짐
        onChange(rules.copy(availability = rules.availability.mapIndexed { i, a ->
            if (i != ai) a else a.copy(windows = a.windows.mapIndexed { j, o -> if (j == wi) w else o })
        }))
    }
    rules.availability.forEachIndexed { ai, a ->
        a.windows.forEachIndexed { wi, w ->
            Ask(Summaries.days(a.days) + if (a.windows.size > 1) " ${wi + 1}" else "")
            TimeRow("시작", w.start) { set(ai, wi, w.copy(start = it)) }
            TimeRow("끝", w.end) { set(ai, wi, w.copy(end = it)) }
        }
    }
    Hint("출근 전·점심처럼 시간대를 더 넣거나 빼려면 「더 보기」 → 처음 질문 다시 하기")
}

@Composable
private fun TimeRow(label: String, t: LocalTime, onChange: (LocalTime) -> Unit) {
    val m = t.hour * 60 + t.minute
    fun at(x: Int) {
        if (x in 0..23 * 60 + 59) onChange(LocalTime.of(x / 60, x % 60))
    }
    StepRow(label, "$t", { at(m - 30) }, { at(m + 30) })
}

@Composable
private fun Stepper(label: String, value: Int, unit: String, step: Int = 1, onChange: (Int) -> Unit) =
    StepRow(label, "$value$unit", { onChange((value - step).coerceAtLeast(0)) }, { onChange(value + step) })

@Composable
private fun StepRow(label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, color = C.ink, modifier = Modifier.weight(1f))
        Round("−", minus)
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.ink, textAlign = TextAlign.Center, modifier = Modifier.width(76.dp))
        Round("+", plus)
    }
}

@Composable
private fun Round(t: String, onClick: () -> Unit) =
    Box(Modifier.size(36.dp).clip(CircleShape).background(C.soft).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(t, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.ink)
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
                OutlinedTextField(text, { text = it }, textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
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
