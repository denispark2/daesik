package app.workoutplanner.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.R
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Summaries
import app.workoutplanner.planner.Target
import app.workoutplanner.planner.DayWindows
import app.workoutplanner.planner.TimeChoices
import app.workoutplanner.planner.countRules
import app.workoutplanner.planner.describe
import app.workoutplanner.planner.groups
import app.workoutplanner.planner.label
import app.workoutplanner.planner.minimumRules
import app.workoutplanner.planner.monthDay
import app.workoutplanner.planner.order
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.tr
import app.workoutplanner.planner.withMinimum
import app.workoutplanner.planner.withPartCount
import java.time.DayOfWeek
import java.time.LocalDateTime

/**
 * 내 설정: 목표는 연두 카드에 큰 숫자, 나머지는 줄로 나눈 짧은 문장. 누르면 그 칸만 펼쳐서 고침 (12/14 최종 시안).
 * 운동 목표 / 가능한 시간 / 고정 일정 / 운동 규칙(순서·쉬기) / 실외 운동 조건. 넣는 순서·기록 보정은 화면에서 뺌 (12/15, 저장된 값은 그대로 씀).
 */
@Composable
internal fun SettingsScreen(model: WorkoutModel, editing: MutableState<Rules>, page: MutableState<String>) {
    var draft by editing
    var open by rememberSaveable { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    when (page.value) {
        "review" -> { ReviewScreen { page.value = "" }; return }
        "backup" -> { BackupScreen(model) { page.value = ""; model.backupNote = null }; return }
        "privacy" -> { PrivacyScreen { page.value = "" }; return }
    }
    val changed = draft != model.rules
    val toggle = { title: String -> open = if (open == title) "" else title }

    Title(tr("내 설정", "Settings"), if (changed) tr("아직 저장 안 했어요. 아래 저장 버튼을 눌러야 반영돼요", "Unsaved changes. Tap Save below to apply") else tr("나에게 맞는 운동 리듬", "Make it work for you"))
    Column {
        GoalPanel(draft, open == GOALS, { toggle(GOALS) }) {
            ActivityListEditor(draft, { draft = it })
            Ask(if (draft.fill.used) tr("주에 몇 번 이상", "Weekly minimum") else tr("주에 몇 번", "Times per week"))
            draft.groups.forEach { g ->
                val t = Target(group = g)
                val rule = draft.countRules.firstOrNull { it.target == t }
                Stepper(shownName(g), rule?.min ?: 0, tr("회", "×")) { draft = draft.withMinimum(t, it.coerceAtMost(rule?.max ?: 7)) }
            }
            val parts = draft.activities.flatMap { a -> a.parts.map { Target(activity = a.id, part = it) } }
            if (parts.isNotEmpty()) Ask(tr("부위는 주에 몇 번 (0 = 정하지 않음)", "Body parts per week (0 = not set)"))
            parts.forEach { t ->
                Stepper(draft.label(t), draft.countRules.firstOrNull { it.target == t }?.min ?: 0, tr("회", "×")) { draft = draft.withPartCount(t, it.coerceAtMost(7)) }
            }
        }
        Setting(tr("가능한 시간", "Available times"), open, toggle, summary = {
            val times = Summaries.times(draft)
            if (times.isEmpty()) Small(tr("정한 시간이 없어요", "No available times set"))
            times.forEach { (days, time) ->
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(days, fontSize = 13.sp, color = C.sub, modifier = Modifier.weight(1f))
                    Text(time, fontSize = 14.sp, color = C.ink)
                }
            }
        }) { TimeEditor(draft) { draft = it } }
        Setting(tr("고정 일정", "Fixed workouts"), open, toggle, icon = if (draft.fixed.isEmpty()) R.drawable.ic_plus else R.drawable.ic_chevron_18, summary = { Small(Summaries.fixed(draft)) }) {
            FixedListEditor(draft) { draft = it }
        }
        Setting(tr("못 하는 날", "Unavailable days"), open, toggle, icon = if (draft.offDays.isEmpty()) R.drawable.ic_plus else R.drawable.ic_chevron_18, summary = {
            Small(Summaries.offDays(draft).joinToString("\n").ifEmpty { tr("헬스장 휴무, 출장처럼 운동을 못 하는 날", "Days you can't work out, like gym closures or trips") })
        }) {
            OffDayListEditor(draft) { draft = it }
        }
        Setting(tr("운동 규칙", "Workout rules"), open, toggle, summary = {
            draft.order?.let { Text(tr("순서: ", "Order: ") + draft.describe(it), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.ink, modifier = Modifier.padding(top = 8.dp)) }
            Summaries.rests(draft).forEach { Text(it, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.ink, modifier = Modifier.padding(top = 8.dp)) }
            Small(Summaries.limits(draft).joinToString("\n"), 9)
        }) {
            RuleEditor(draft) { draft = it }
            Ask(tr("하루", "Per day"))
            Stepper(tr("하루 최대", "Max per day"), draft.day.maxSessions, tr("개", "")) { draft = draft.copy(day = draft.day.copy(maxSessions = it)) }
            DurationRow(tr("운동 사이", "Between workouts"), draft.day.minGapMinutes, 0..MAX_GAP) { draft = draft.copy(day = draft.day.copy(minGapMinutes = it)) }
        }
        val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) model.locateAndRefreshWeather() else msg = tr("위치 권한이 없어 날씨를 못 받아요", "Allow location access to get forecasts")
        }
        Setting(tr("실외 운동 조건", "Outdoor conditions"), open, toggle, summary = {
            Text(Summaries.outdoor(draft.weather), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = C.ink, modifier = Modifier.padding(top = 8.dp))
            Small(tr("날씨 예보: ${weatherText(model.weatherAt)}", "Forecast: ${weatherText(model.weatherAt)}"))
        }) {
            OutdoorEditor(draft.weather) { draft = draft.copy(weather = it) }
            HorizontalDivider(Modifier.padding(top = 14.dp, bottom = 8.dp), color = C.line)
            Ask(tr("날씨 예보", "Forecast"))
            model.weatherNote?.let { Why(it) }
            Line(tr("위치", "Location"), model.location?.let { it.adminArea ?: tr("받음 (시·도 모름)", "Set (area unknown)") } ?: tr("없음", "None"), if (model.location != null) C.ok else C.warn)
            Hint(tr("앱을 열 때, 매일 아침 5시 반쯤, 실외 운동 3시간 전·1시간 전에 받아요. 날씨에 걸리면 남은 계획을 바로 바꾸고 알려 줘요. 비·눈과 기온은 7일 뒤까지, 미세먼지는 4일 뒤쯤까지예요", "Updates when you open the app, daily around 5:30, and 3 h and 1 h before outdoor workouts. If the weather gets in the way, we replan right away and let you know. Covers 7 days (air quality: about 4)"))
            if (model.location != null) Pill(tr("날씨 지금 받기", "Update forecast now"), { model.refreshWeather() }, ghost = true)
            Pill(if (model.location == null) tr("위치 받기", "Get location") else tr("위치 다시 받기", "Update location"), { askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, ghost = true)
            val uri = LocalUriHandler.current
            LinkText(tr("Weather data by Open-Meteo.com (CC BY 4.0) · 미세먼지 CAMS", "Weather data by Open-Meteo.com (CC BY 4.0) · Air quality: CAMS"), 11, C.sub) { uri.openUri("https://open-meteo.com/") }
        }
        msg?.let { Why(it) }
        Pill(tr("후기 쓰기", "Write a review"), { page.value = "review" }, ghost = true, modifier = Modifier.padding(top = 22.dp))
        Pill(tr("기록 내보내기·가져오기", "Back up or restore data"), { page.value = "backup" }, ghost = true)
        // 12/13 사용자 결정: JSON 편집·rules.json 가져오기·달성 화면 미리보기·예외 일정 표시(JSON 전용)는 화면에서 뺌 (숨김 버튼도 안 만듦)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LinkText(tr("처음 질문 다시 하기", "Redo setup"), 12, C.sub) { model.restartOnboarding() } }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LinkText(tr("개인정보처리방침", "Privacy policy"), 12, C.sub) { page.value = "privacy" } }
    }

}

/** 고친 게 있으면 화면 아래에 늘 보이는 저장 줄 (12/22: 맨 아래까지 내려야 보여서 저장을 빼먹기 쉬웠음) */
@Composable
internal fun SaveBar(model: WorkoutModel, editing: MutableState<Rules>, toPlan: () -> Unit) {
    val draft = editing.value
    if (draft == model.rules) return
    val problem = when {
        draft.activities.isEmpty() -> tr("운동을 하나 이상 넣어 주세요", "Add at least one workout")
        draft.availability.all { it.windows.isEmpty() } -> tr("운동할 시간을 하나 이상 넣어 주세요", "Add at least one available time")
        draft.availability.any { TimeChoices.overlaps(it.windows) } -> tr("가능한 시간이 서로 겹쳐요", "Your available times overlap")
        else -> null
    }
    Column(Modifier.fillMaxWidth().background(C.card)) {
        HorizontalDivider(color = C.edge)
        Column(Modifier.padding(horizontal = 25.dp, vertical = 10.dp)) {
            problem?.let { Text(it, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.miss, modifier = Modifier.padding(bottom = 8.dp)) }
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Pill(tr("취소", "Discard"), { editing.value = model.rules }, ghost = true, modifier = Modifier.weight(1f))
                Pill(tr("저장하고 다시 짜기", "Save and replan"), { model.saveRules(draft); toPlan() }, enabled = problem == null, modifier = Modifier.weight(2.2f))
            }
        }
    }
}

private val GOALS get() = tr("운동 목표", "Workout goals")

/** "12월 7일 12:00에 받았어요" */
private fun weatherText(at: String?): String {
    val t = at?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return tr("아직 못 받았어요", "not updated yet")
    return monthDay(t.toLocalDate()).let { tr("$it ${t.format(HM)}에 받았어요", "updated $it, ${t.format(HM)}") }
}

@Composable
private fun Small(text: String, top: Int = 6) = Prose(text, 12.sp, C.sub, modifier = Modifier.padding(top = top.dp))

/** 운동 목표: 운동마다 주 횟수를 큰 숫자로 (한 줄에 3개), 부위 목표는 아래 한 줄 */
@Composable
private fun GoalPanel(r: Rules, open: Boolean, onToggle: () -> Unit, editor: @Composable ColumnScope.() -> Unit) = Column {
    val (parts, goals) = r.minimumRules.partition { it.target.part != null }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(13.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(HIGHLIGHT).border(1.dp, C.highlightEdge, shape).clickable(role = Role.Button, onClick = onToggle).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingHead(GOALS, if (open) tr("접기", "Hide") else tr("수정", "Edit"), size = 15)
        if (goals.isEmpty()) Text(tr("주 횟수를 정하지 않았어요", "No weekly goals set"), fontSize = 12.sp, color = C.sub)
        goals.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { g ->
                    Column(Modifier.weight(1f)) {
                        Text(r.label(g.target), fontSize = 12.sp, color = C.sub, maxLines = 1)
                        Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${g.min}", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = C.ok)
                            Text(tr("회 / 주", "per week"), fontSize = 11.sp, color = C.sub)
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        parts.forEach { p -> Text(tr("${Summaries.partOf(r, p.target)}는 주 ${p.min}회", "${Summaries.partOf(r, p.target)}: ${p.min}× per week"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.ok) }
    }
    if (open) Editor(editor)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun SettingHead(title: String, action: String?, icon: Int? = null, size: Int = 14) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(title, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, modifier = Modifier.weight(1f))
    if (action != null && icon == null) Text(action, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.ok)
}

/** 제목 + 짧은 요약. 누르면 고치는 칸이 아래에 펼쳐짐 (한 번에 하나만). icon 이 있으면 글자 대신 아이콘 */
@Composable
private fun Setting(
    title: String, opened: String, onToggle: (String) -> Unit, action: String = tr("수정", "Edit"), icon: Int? = null,
    summary: @Composable ColumnScope.() -> Unit, editor: @Composable ColumnScope.() -> Unit,
) = Column {
    val open = opened == title
    // 시안 「set」: 위아래 13, 아래 줄
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onToggle(title) }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SettingHead(title, if (open) tr("접기", "Hide") else action, if (open) null else icon)
            summary()
        }
        if (icon != null && !open) Glyph(icon, label = if (icon == R.drawable.ic_plus) tr("추가", "Add") else tr("수정", "Edit"))
    }
    if (open) {
        Editor(editor)
        Spacer(Modifier.height(13.dp))
    }
    HorizontalDivider(color = C.line)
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
    HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 14.dp), color = C.line)
    Toggle(tr("공휴일은 주말 시간으로", "Weekend times on Korean holidays"), rules.holidayAsWeekend) { onChange(rules.copy(holidayAsWeekend = it)) }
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

