package app.workoutplanner.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.R
import app.workoutplanner.data.Celebrate
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.PlanJson
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Summaries
import app.workoutplanner.planner.Target
import app.workoutplanner.planner.DayWindows
import app.workoutplanner.planner.TimeChoices
import app.workoutplanner.planner.countRules
import app.workoutplanner.planner.groups
import app.workoutplanner.planner.label
import app.workoutplanner.planner.minimumRules
import app.workoutplanner.planner.monthDay
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.tr
import app.workoutplanner.planner.withMinimum
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDateTime

/**
 * 내 설정: 목표는 큰 숫자, 나머지는 카드 없이 짧은 문장. 누르면 그 칸만 펼쳐서 고침 (12/08 피그마 디자인).
 * 운동 목표 / 가능한 시간 / 고정 일정 / 회복·배치 조건 / 실외 운동 조건. 나머지는 「더 보기」.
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
    val problem = when {
        draft.activities.isEmpty() -> tr("운동을 하나 이상 넣어 주세요", "Add at least one workout")
        draft.availability.all { it.windows.isEmpty() } -> tr("운동할 시간을 하나 이상 넣어 주세요", "Add at least one time you can work out")
        draft.availability.any { TimeChoices.overlaps(it.windows) } -> tr("가능한 시간이 서로 겹쳐요", "Your available times overlap")
        else -> null
    }
    val toggle = { title: String -> open = if (open == title) "" else title }

    Title(tr("내 설정", "Settings"), if (changed) tr("아직 저장 안 했어요. 아래 저장 버튼을 눌러야 반영돼요", "Not saved yet. Tap Save below to apply") else tr("나에게 맞는 운동 리듬", "Your own workout rhythm"))
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        GoalPanel(draft, open == GOALS, { toggle(GOALS) }) {
            ActivityListEditor(draft, { draft = it })
            Ask(tr("주에 몇 번 이상", "Weekly minimum"))
            draft.groups.forEach { g ->
                val t = Target(group = g)
                val rule = draft.countRules.firstOrNull { it.target == t }
                Stepper(shownName(g), rule?.min ?: 0, tr("회", "×")) { draft = draft.withMinimum(t, it.coerceAtMost(rule?.max ?: 7)) }
            }
        }
        Setting(tr("가능한 시간", "Available times"), open, toggle, summary = {
            val times = Summaries.times(draft)
            if (times.isEmpty()) Small(tr("정한 시간이 없어요", "No times set"))
            times.forEach { (days, time) ->
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(days, fontSize = 13.sp, color = C.sub, modifier = Modifier.weight(1f))
                    Text(time, fontSize = 14.sp, color = C.ink)
                }
            }
        }) { TimeEditor(draft) { draft = it } }
        Setting(tr("고정 일정", "Fixed schedule"), open, toggle, icon = if (draft.fixed.isEmpty()) R.drawable.ic_plus else R.drawable.ic_chevron_18, summary = { Small(Summaries.fixed(draft)) }) {
            FixedListEditor(draft) { draft = it }
        }
        Setting(tr("회복·배치 조건", "Recovery and spacing"), open, toggle, action = tr("자세히", "Details"), summary = {
            Summaries.rests(draft).forEach { Text(it, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.ink, modifier = Modifier.padding(top = 8.dp)) }
            Small(Summaries.limits(draft).joinToString("\n"), 9)
        }) {
            ConstraintListEditor(draft, show = { !Summaries.isGoal(it) }) { draft = it }
            Ask(tr("하루", "Per day"))
            Stepper(tr("하루 최대", "Most in a day"), draft.day.maxSessions, tr("개", "")) { draft = draft.copy(day = draft.day.copy(maxSessions = it)) }
            DurationRow(tr("운동 사이", "Between workouts"), draft.day.minGapMinutes, 0..MAX_GAP) { draft = draft.copy(day = draft.day.copy(minGapMinutes = it)) }
            Stepper(tr("평일 2개는 주", "Weekdays with two workouts"), draft.day.weekdayDoubleMaxPerWeek, tr("회까지", "× a week")) { draft = draft.copy(day = draft.day.copy(weekdayDoubleMaxPerWeek = it)) }
        }
        val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) model.locateAndRefreshWeather() else msg = tr("위치 권한이 없어 날씨를 못 받아요", "No location permission, so we can't get the weather")
        }
        Setting(tr("실외 운동 조건", "Outdoor conditions"), open, toggle, summary = {
            Text(Summaries.outdoor(draft.weather), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.ink, modifier = Modifier.padding(top = 8.dp))
            Small(tr("날씨 예보: ${weatherText(model.weatherAt)}", "Forecast: ${weatherText(model.weatherAt)}"))
        }) {
            OutdoorEditor(draft.weather) { draft = draft.copy(weather = it) }
            HorizontalDivider(Modifier.padding(top = 14.dp, bottom = 8.dp), color = C.line)
            Ask(tr("날씨 예보", "Forecast"))
            model.weatherNote?.let { Why(it) }
            Line(tr("위치", "Location"), model.location?.let { it.adminArea ?: tr("받음 (시·도 모름)", "Received (area unknown)") } ?: tr("없음", "None"), if (model.location != null) C.ok else C.warn)
            Hint(tr("앱을 열 때와 매일 아침 5시 반쯤 받아요. 예보가 바뀌면 남은 계획을 다시 짜서 물어봐요. 비·눈과 기온은 7일 뒤까지, 미세먼지는 4일 뒤쯤까지예요", "Updated when you open the app and around 5:30 every morning. If the forecast changes, we replan the rest of the week and ask you first. Rain, snow and temperature cover 7 days, air quality about 4"))
            if (model.location != null) Pill(tr("날씨 지금 받기", "Update forecast now"), { model.refreshWeather() }, ghost = true)
            Pill(if (model.location == null) tr("위치 받기", "Get location") else tr("위치 다시 받기", "Update location"), { askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, ghost = true)
            val uri = LocalUriHandler.current
            LinkText(tr("Weather data by Open-Meteo.com (CC BY 4.0) · 미세먼지 CAMS", "Weather data by Open-Meteo.com (CC BY 4.0) · Air quality: CAMS"), 11, C.sub) { uri.openUri("https://open-meteo.com/") }
        }
        msg?.let { Why(it) }
        if (changed) Column {
            problem?.let { Text(it, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.miss) }
            Pill(tr("저장하고 다시 짜기", "Save and replan"), { model.saveRules(draft); toPlan() }, enabled = problem == null)
            Pill(tr("바꾼 것 취소", "Discard changes"), { draft = model.rules }, ghost = true)
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LinkText(if (more) tr("접기", "Hide") else tr("더 보기", "More"), 12, C.sub) { more = !more } }
        if (more) {
            Section(tr("넣는 순서", "Planning order"))
            Card {
                Ask(tr("최소 횟수 넣는 순서", "Order for weekly minimums"))
                PriorityEditor(draft) { draft = it }
                Ask(tr("빈 시간 채우는 순서", "Order for filling free time"))
                FillOrderEditor(draft) { draft = it }
                Stepper(tr("빈 시간 채우기", "Fill free time"), draft.fill.extraUpToPerDay, tr("개까지", " a day")) { draft = draft.copy(fill = draft.fill.copy(extraUpToPerDay = it)) }
                DurationRow(tr("기록 보정", "Record padding"), draft.recordPaddingMinutes, 0..120) { draft = draft.copy(recordPaddingMinutes = it) }
            }
            if (draft.exceptions.isNotEmpty() || draft.facilities.isNotEmpty()) {
                Section(tr("예외 일정·시설 (JSON 편집에서 바꿈)", "Exceptions and facilities (change in JSON)"))
                Card {
                    draft.exceptions.forEach { Line(tr("예외: ${it.label}", "Exception: ${it.label}"), "${it.start.toString().replace('T', ' ')} ~ ${it.end.toString().replace('T', ' ')}", C.ink) }
                    draft.facilities.forEach { f -> Line(shownName(f.name), "${f.open.start}~${f.open.end}" + f.closures.joinToString("") { " · ${it.label}" }, C.ink) }
                }
            }
            Column {
                Pill(tr("처음 질문 다시 하기", "Redo setup questions"), { model.restartOnboarding() }, ghost = true)
                Pill(tr("조건 JSON 편집", "Edit settings JSON"), { jsonOpen = true }, ghost = true)
                Pill(tr("rules.json 가져오기", "Import rules.json"), {
                    val f = File(ctx.getExternalFilesDir(null), "rules.json")
                    msg = if (!f.exists()) tr("파일 없음: ${f.absolutePath}", "File not found: ${f.absolutePath}") else runCatching { draft = PlanJson.rules(f.readText()); tr("가져옴 — 저장을 눌러야 적용돼요", "Imported. Tap Save to apply") }
                        .getOrElse { tr("읽기 실패: ${it.message}", "Couldn't read it: ${it.message}") }
                }, ghost = true)
                Pill(tr("주간 목표 달성 화면 미리보기", "Preview the weekly goal screen"), { model.celebrate = Celebrate.WEEK }, ghost = true)
            }
        }
    }

    if (jsonOpen) JsonDialog(draft, onClose = { jsonOpen = false }) { draft = it; jsonOpen = false }
}

private val GOALS get() = tr("운동 목표", "Workout goals")

/** "12월 7일 12:00에 받았어요" */
private fun weatherText(at: String?): String {
    val t = at?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return tr("아직 못 받았어요", "Not received yet")
    return monthDay(t.toLocalDate()).let { tr("$it ${t.format(HM)}에 받았어요", "updated $it, ${t.format(HM)}") }
}

@Composable
private fun Small(text: String, top: Int = 5) = Text(text, fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = top.dp))

/** 운동 목표: 운동마다 주 횟수를 큰 숫자로 (한 줄에 3개), 부위 목표는 아래 한 줄 */
@Composable
private fun GoalPanel(r: Rules, open: Boolean, onToggle: () -> Unit, editor: @Composable ColumnScope.() -> Unit) = Column {
    val (parts, goals) = r.minimumRules.partition { it.target.part != null }
    Column(
        Modifier.fillMaxWidth().clip(CARD_SHAPE).background(C.okSoft).clickable(role = Role.Button, onClick = onToggle).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SettingHead(GOALS, if (open) tr("접기", "Hide") else tr("수정", "Edit"))
        if (goals.isEmpty()) Text(tr("주 횟수를 정하지 않았어요", "No weekly goals set"), fontSize = 12.sp, color = C.sub)
        goals.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { g ->
                    Column(Modifier.weight(1f)) {
                        Text(r.label(g.target), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.sub, maxLines = 1)
                        Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${g.min}", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = C.ok)
                            Text(tr("회 / 주", "a week"), fontSize = 11.sp, color = C.sub)
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        parts.forEach { p -> Text(tr("${Summaries.partOf(r, p.target)}는 주 ${p.min}회", "${Summaries.partOf(r, p.target)} ${p.min}× a week"), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.ok) }
    }
    if (open) Editor(editor)
}

@Composable
private fun SettingHead(title: String, action: String?, icon: Int? = null) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.weight(1f))
    if (action != null && icon == null) Text(action, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.ok)
}

/** 제목 + 짧은 요약. 누르면 고치는 칸이 아래에 펼쳐짐 (한 번에 하나만). icon 이 있으면 글자 대신 아이콘 */
@Composable
private fun Setting(
    title: String, opened: String, onToggle: (String) -> Unit, action: String = tr("수정", "Edit"), icon: Int? = null,
    summary: @Composable ColumnScope.() -> Unit, editor: @Composable ColumnScope.() -> Unit,
) = Column {
    val open = opened == title
    Row(Modifier.fillMaxWidth().clip(ITEM_SHAPE).clickable(role = Role.Button) { onToggle(title) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SettingHead(title, if (open) tr("접기", "Hide") else action, if (open) null else icon)
            summary()
        }
        if (icon != null && !open) Glyph(icon, label = tr("수정", "Edit"))
    }
    if (open) Editor(editor)
}

@Composable
private fun Editor(content: @Composable ColumnScope.() -> Unit) {
    Spacer(Modifier.height(12.dp))
    Card(content)
}

/** 평일·주말 시간대 고르기·더하기·빼기 (첫 질문과 같은 칸). 요일을 따로 나눈 규칙이면 나눈 그대로 */
@Composable
private fun TimeEditor(rules: Rules, onChange: (Rules) -> Unit) {
    val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    val rest = DayOfWeek.entries.filter { d -> rules.availability.none { d in it.days } }
    // 시간을 다 빼서 규칙에 없는 요일도 다시 넣을 수 있게
    val all = rules.availability + rest.groupBy { it in weekend }.values.map { DayWindows(it, emptyList()) }
    all.forEachIndexed { i, a ->
        if (i > 0) HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 18.dp), color = C.line)
        Times(Summaries.days(a.days), a.windows, if (weekend.containsAll(a.days)) TimeChoices.weekendIdeas else TimeChoices.weekdayIdeas) { w ->
            onChange(rules.copy(availability = all.mapIndexed { j, o -> if (j == i) o.copy(windows = w) else o }.filter { it.windows.isNotEmpty() || it in rules.availability || it.days == a.days }))
        }
    }
}

/** 왼쪽 이름, 오른쪽 시간 칸 (누르면 다이얼) */
@Composable
private fun DurationRow(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, color = C.ink, modifier = Modifier.weight(1f))
        DurationField(label, value, range, Modifier.width(148.dp), onChange = onChange)
    }

@Composable
private fun Stepper(label: String, value: Int, unit: String, onChange: (Int) -> Unit) =
    StepRow(label, "$value$unit", { onChange((value - 1).coerceAtLeast(0)) }, { onChange(value + 1) })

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
        title = { DialogTitle(tr("조건 JSON", "Settings JSON")) },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 420.dp))
                err?.let { Text(it, color = C.miss, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton({ runCatching { PlanJson.rules(text) }.onSuccess(onApply).onFailure { err = tr("형식 오류: ${it.message?.take(120)}", "Format error: ${it.message?.take(120)}") } }) { Text(tr("적용", "Apply")) }
        },
        dismissButton = { TextButton(onClose) { Text(tr("닫기", "Close")) } },
    )
}
