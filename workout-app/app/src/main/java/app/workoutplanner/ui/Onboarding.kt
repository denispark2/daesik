package app.workoutplanner.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.data.Catalog
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.order
import app.workoutplanner.planner.withPartCount
import app.workoutplanner.planner.DayLimits
import app.workoutplanner.planner.DayWindows
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Severity
import app.workoutplanner.planner.Target
import app.workoutplanner.planner.TempChoices
import app.workoutplanner.planner.TimeChoices
import app.workoutplanner.planner.TimeWindow
import app.workoutplanner.planner.WeatherRules
import app.workoutplanner.planner.countRules
import app.workoutplanner.planner.groups
import app.workoutplanner.planner.label
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.FillRules
import app.workoutplanner.planner.isKorean
import app.workoutplanner.planner.minimumRules
import app.workoutplanner.planner.tr
import app.workoutplanner.planner.withMinimum
import java.time.DayOfWeek

private val WEEKEND = listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
private val WEEKDAYS = DayOfWeek.entries - WEEKEND.toSet()

/** 질문 답. old = 질문을 다시 하는 거면 지금 규칙 (그대로 채워 둠). 처음이면 운동은 비어 있고 (12/08: 앱이 운동을 정하지 않음) 나머지만 기본값 */
private class Answers(old: Rules?) {
    /** 운동 목록 + 규칙·순서 (질문하면서 바로 고침) */
    var draft by mutableStateOf(old ?: Rules(availability = emptyList(), activities = emptyList(), fill = FillRules.EXACT, holidayAsWeekend = isKorean))
    private fun times(old: Rules?, day: DayOfWeek, first: TimeWindow) = if (old == null) listOf(first) else old.availability.firstOrNull { day in it.days }?.windows.orEmpty()
    var weekday by mutableStateOf(times(old, DayOfWeek.MONDAY, TimeChoices.weekday))
    var weekend by mutableStateOf(times(old, DayOfWeek.SATURDAY, TimeChoices.weekend))
    /** 정한 횟수만큼만 넣는데 횟수가 하나도 없으면 계획이 비어 버림 */
    val countProblem get() = if (!draft.fill.used && draft.minimumRules.isEmpty() && draft.activities.any { it.id !in Catalog.recordOnly })
        tr("한 운동은 횟수를 정해 주세요", "Set how often for at least one workout") else null
    /** 시간 답이 이상하면 이유 (다음으로 못 넘어감) */
    val timeProblem get() = when {
        weekday.isEmpty() && weekend.isEmpty() -> tr("운동할 시간을 하나 이상 넣어 주세요", "Add at least one available time")
        TimeChoices.overlaps(weekday) -> tr("평일 시간이 서로 겹쳐요", "Your weekday times overlap")
        TimeChoices.overlaps(weekend) -> tr("주말 시간이 서로 겹쳐요", "Your weekend times overlap")
        else -> null
    }
    private val day = old?.day ?: DayLimits()
    var dayMax by mutableIntStateOf(day.maxSessions)
    var gap by mutableIntStateOf(day.minGapMinutes)
    /** 실외 운동 조건. 처음엔 아무것도 안 고름 (안 고르면 날씨를 안 봄) */
    var weather by mutableStateOf(old?.weather ?: WeatherRules.NONE)

    fun toRules(): Rules = draft.copy(
        availability = listOfNotNull(
            DayWindows(WEEKDAYS, weekday).takeIf { weekday.isNotEmpty() },
            DayWindows(WEEKEND, weekend).takeIf { weekend.isNotEmpty() },
        ),
        day = DayLimits(maxSessions = dayMax, minGapMinutes = gap),
        weather = weather,
    )
}

/** 첫 실행 질문 화면: 순서대로, 칩·버튼만. 끝나면 규칙 저장 + 첫 주 계획. */
@Composable
fun Onboarding(model: WorkoutModel, onDone: (Rules) -> Unit) {
    val again = model.hasRules
    val a = remember { Answers(if (again) model.rules else null) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    val steps: List<Pair<String, @Composable () -> Unit>> = listOfNotNull(
        tr("어떤 운동을 하나요?", "Choose your workouts") to { StepActivities(a, model) },
        tr("주에 몇 번 할까요?", "How often per week?") to { StepCounts(a) },
        tr("언제 운동할 수 있나요?", "When can you work out?") to { StepTimes(a) },
        tr("하루에 몇 개까지, 얼마나 쉬고?", "Daily limit and rest time") to { StepDay(a) },
        // 운동 규칙·고정 일정·넣는 순서는 질문에서 뺌 (12/04 사용자 결정): 기본값으로 두고 '내 설정'에서 고침
        if (a.draft.activities.any { it.outdoor }) tr("실외 운동 조건", "Outdoor conditions") to { OutdoorEditor(a.weather) { a.weather = it } } else null,
        tr("삼성헬스와 연결할게요", "Connect Samsung Health") to { StepHealth(model) },
    )
    val stage = stageOf(step)
    BackHandler(step > 0 || again) { if (step > 0) step-- else model.cancelOnboarding() }
    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(remember(step) { ScrollState(0) }).padding(horizontal = 24.dp)) {
            Text(steps[step].first, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.ink, modifier = Modifier.padding(top = 24.dp, bottom = 18.dp))
            Flow(stage)
            Spacer(Modifier.height(18.dp))
            Box(Modifier.border(1.dp, C.edge, CARD_SHAPE)) { Card { steps[step].second() } }
            Spacer(Modifier.height(18.dp))
        }
        // 아래 버튼: 기본값으로 바로 보기 / 이전 · 다음 (12/08 사용자가 준 그림)
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val problem = when {
                step == 0 && a.draft.activities.isEmpty() -> tr("운동을 하나 이상 골라 주세요", "Select at least one workout")
                step == STEP_COUNTS -> a.countProblem
                step == STEP_TIMES -> a.timeProblem
                else -> null
            }
            if (problem != null) Text(problem, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.miss)
            // 운동·시간만 정하면 나머지는 기본값으로 바로 계획을 볼 수 있음
            if (step in STEP_TIMES until steps.lastIndex && problem == null) Pill(tr("나머지는 기본값으로 계획 보기", "Skip and use defaults"), { onDone(a.toRules()) }, ghost = true, modifier = Modifier)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step > 0) Pill(tr("이전", "Back"), { step-- }, ghost = true, modifier = Modifier.weight(1f))
                else if (again) Pill(tr("그만두기", "Cancel"), { model.cancelOnboarding() }, ghost = true, modifier = Modifier.weight(1f))
                val last = step == steps.lastIndex
                Pill(if (last) tr("계획 만들기", "Create plan") else tr("다음", "Next"), { if (last) onDone(a.toRules()) else step++ }, modifier = Modifier.weight(1f), enabled = problem == null)
            }
        }
    }
}

/** 큰 흐름: 운동 선택(1~2) → 가능한 시간(3) → 세부 조건(4~) → 계획 확인 */
private fun stageOf(step: Int) = when { step <= 1 -> 0; step == STEP_TIMES -> 1; else -> 2 }
private const val STEP_COUNTS = 1
private const val STEP_TIMES = 2

@Composable
private fun Flow(now: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(tr("운동 선택", "Workouts"), tr("가능한 시간", "Times"), tr("세부 조건", "Details"), tr("계획 확인", "Plan")).forEachIndexed { i, name ->
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i <= now) C.ok else C.edge))
                Text(name, fontSize = 10.sp, color = if (i == now) C.ink else C.sub,
                    fontWeight = if (i == now) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

// ---------- 질문들 ----------

@Composable
private fun StepActivities(a: Answers, model: WorkoutModel) {
    ActivityListEditor(
        a.draft, { a.draft = it },
        add = { r, d -> Catalog.add(r, d) }, remove = { r, id -> Catalog.remove(r, id) },
        presets = Catalog.presets.filter { it.id !in Catalog.fixedOnly },
    )
    Hint(tr("눌러서 고치거나 빼요. 수영 강습처럼 정해진 시간에 하는 운동은 '내 설정' → 고정 일정에서 넣어요", "Tap to edit or remove. Add lessons and classes later in Settings → Fixed workouts"))
    if (!model.hasRules) ImportLink(model)
}

@Composable
private fun StepCounts(a: Answers) {
    val r = a.draft
    r.groups.forEach { g ->
        val t = Target(group = g)
        Ask(if (r.fill.used) tr("$g (주 최소)", "${shownName(g)} (weekly minimum)") else tr("$g (주 횟수)", "${shownName(g)} (per week)"))
        Chips((0..7).toList(), r.countRules.firstOrNull { it.target == t }?.min ?: 0, { if (it == 0) (if (r.fill.used) tr("정하지 않음", "Not set") else tr("안 넣기", "None")) else tr("${it}회", "$it×") }) {
            a.draft = a.draft.withMinimum(t, it)
        }
    }
    // 부위 (예: 헬스 하체): 최소 = 최대
    r.activities.forEach { act ->
        act.parts.map { Target(activity = act.id, part = it) }.filter { t -> t !in r.order?.steps.orEmpty() || r.countRules.any { it.target == t } }.forEach { t -> // 순서로만 도는 부위(가슴·팔·등)는 횟수 안 물음
            val now = r.countRules.firstOrNull { it.target == t }
            Ask(tr("${r.label(t)} 주 몇 번 (최대도 같음)", "${r.label(t)} (exact times per week)"))
            Chips((0..3).toList(), now?.min ?: 0, { tr("${it}번", "$it×") }) { n ->
                a.draft = a.draft.withPartCount(t, n)
            }
        }
    }
    Hint(tr("운동 순서와 쉬기는 나중에 '내 설정' → 운동 규칙에서 정해요", "Set workout order and rest later in Settings → Workout rules"))
}

@Composable
private fun StepTimes(a: Answers) {
    Times(tr("평일", "Weekdays"), a.weekday, TimeChoices.weekdayIdeas) { a.weekday = it }
    HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 18.dp), color = C.line)
    Times(if (a.draft.holidayAsWeekend) tr("주말·공휴일", "Weekends & holidays") else tr("주말", "Weekends"), a.weekend, TimeChoices.weekendIdeas) { a.weekend = it }
}

/** 시간대마다 [시작] – [끝] 한 줄. 「빼기」는 맨 아래 줄부터 뺌 (다 빼면 그날은 운동 안 함) */
@Composable
internal fun Times(title: String, list: List<TimeWindow>, ideas: List<TimeWindow>, onChange: (List<TimeWindow>) -> Unit) {
    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.ink)
    if (list.isEmpty()) Text(tr("운동 안 해요", "No workouts"), fontSize = 14.sp, color = C.sub, modifier = Modifier.padding(top = 10.dp))
    list.forEachIndexed { i, w ->
        fun set(n: TimeWindow) = onChange(list.mapIndexed { j, o -> if (j == i) n else o })
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TimeField(tr("$title 시작 시각", "$title: start time"), w.start, Modifier.weight(1f), TimeChoices.STEP, { TimeChoices.startProblem(it) }) { set(TimeChoices.withStart(w, it)) }
            Text("–", fontSize = 16.sp, color = C.ink)
            TimeField(tr("$title 끝 시각", "$title: end time"), w.end, Modifier.weight(1f), TimeChoices.STEP, { TimeChoices.endProblem(w.start, it) }) { set(w.copy(end = it)) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        TimeChoices.next(list, ideas)?.let { n -> RangeAction(tr("+  시간 추가", "+  Add time"), tr("$title 시간 추가", "$title: add time"), C.ok) { onChange(list + n) } }
        Spacer(Modifier.weight(1f))
        if (list.isNotEmpty()) RangeAction(tr("빼기", "Remove"), tr("$title 마지막 시간 빼기", "$title: remove last time"), C.sub) { onChange(list.dropLast(1)) }
    }
}

@Composable
private fun RangeAction(text: String, label: String, color: Color, onClick: () -> Unit) = Text(
    text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = color,
    modifier = Modifier.clip(ITEM_SHAPE).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).padding(10.dp),
)

@Composable
private fun StepDay(a: Answers) {
    Ask(tr("하루 최대", "Max per day"))
    Chips(listOf(1, 2, 3), a.dayMax, { tr("${it}개", "$it") }) { a.dayMax = it }
    Ask(tr("운동 사이 최소", "Minimum time between workouts"))
    DurationField(tr("운동 사이 최소", "Minimum time between workouts"), a.gap, 0..MAX_GAP) { a.gap = it }
}

/** 실외 운동 조건 (첫 질문·내 설정 같이 씀). 모든 실외 운동에 똑같이 적용. 다 안 골라도 됨 */
@Composable
internal fun OutdoorEditor(w: WeatherRules, onChange: (WeatherRules) -> Unit) {
    Hint(tr("실외 운동 전체에 적용돼요. 안 고른 조건은 신경 쓰지 않아요", "Applies to all outdoor workouts"))
    Ask(tr("비·눈", "Rain or snow"))
    Condition(w.precipitation) { onChange(w.copy(precipitation = it)) }
    Ask(tr("미세먼지 나쁨 이상", "Poor air quality"))
    Condition(w.dust) { onChange(w.copy(dust = it)) }
    Ask(tr("기온", "Temperature"))
    val t = w.temp
    if (t == null) RangeAction(tr("+  기온 범위 추가", "+  Add temperature range"), tr("기온 범위 추가", "Add temperature range"), C.ok) { onChange(w.copy(temp = TempChoices.first)) }
    else {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NumberField(tr("최저 기온", "Min temperature"), t.min, TempChoices.mins, "℃", Modifier.weight(1f)) { onChange(w.copy(temp = TempChoices.withMin(t, it))) }
            Text("–", fontSize = 16.sp, color = C.ink)
            NumberField(tr("최고 기온", "Max temperature"), t.max, TempChoices.maxes(t.min), "℃", Modifier.weight(1f)) { onChange(w.copy(temp = t.copy(max = it))) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("이 기온일 때만 넣어요", "Schedule only in this range"), fontSize = 12.sp, color = C.sub, modifier = Modifier.weight(1f))
            RangeAction(tr("빼기", "Remove"), tr("기온 범위 빼기", "Remove temperature range"), C.sub) { onChange(w.copy(temp = null)) }
        }
    }
    if (w.precipitation == Severity.AVOID || w.dust == Severity.AVOID) Why(tr("가능하면 피함 = 다른 시간이 있으면 피하고, 없으면 가장 덜 나쁜 시간에 넣고 이유를 알려줘요.", "Avoid if possible: we'll look for another time first. If there isn't one, we'll pick the best option and tell you why."))
}

/** 고른 것을 다시 누르면 안 고른 것(상관없음)으로 */
@Composable
private fun Condition(now: Severity, onChange: (Severity) -> Unit) =
    Chips(listOf(Severity.FORBID, Severity.AVOID), now, { it.label }) { onChange(if (it == now) Severity.IGNORE else it) }

@Composable
private fun StepHealth(model: WorkoutModel) {
    HealthLink(model)
    Why(tr("운동하면 삼성헬스 기록이 실제 시각과 시간 그대로 들어와요. 삼성헬스에서 지우면 여기서도 취소돼요. 기록이 없으면 직접 입력할 수 있어요.", "Workouts sync automatically from Samsung Health, including edits and deletions. You can also log workouts manually."))
    Hint(tr("운동 시작 30분 전에 알려드려요", "Get reminders 30 min before each workout"))
}
