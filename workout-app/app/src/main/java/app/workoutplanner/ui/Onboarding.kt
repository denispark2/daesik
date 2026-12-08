package app.workoutplanner.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.R
import app.workoutplanner.data.Catalog
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.CountRule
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
import app.workoutplanner.planner.withMinimum
import java.time.DayOfWeek

private val WEEKEND = listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
private val WEEKDAYS = DayOfWeek.entries - WEEKEND.toSet()

/** 질문 답. old = 질문을 다시 하는 거면 지금 규칙 (그대로 채워 둠). 처음이면 운동은 비어 있고 (12/08: 앱이 운동을 정하지 않음) 나머지만 기본값 */
private class Answers(old: Rules?) {
    /** 운동 목록 + 규칙·순서 (질문하면서 바로 고침) */
    var draft by mutableStateOf(old ?: Rules(availability = emptyList(), activities = emptyList()))
    private fun times(old: Rules?, day: DayOfWeek, first: TimeWindow) = if (old == null) listOf(first) else old.availability.firstOrNull { day in it.days }?.windows.orEmpty()
    var weekday by mutableStateOf(times(old, DayOfWeek.MONDAY, TimeChoices.weekday))
    var weekend by mutableStateOf(times(old, DayOfWeek.SATURDAY, TimeChoices.weekend))
    /** 시간 답이 이상하면 이유 (다음으로 못 넘어감) */
    val timeProblem get() = when {
        weekday.isEmpty() && weekend.isEmpty() -> "운동할 시간을 하나 이상 넣어 주세요"
        TimeChoices.overlaps(weekday) -> "평일 시간이 서로 겹쳐요"
        TimeChoices.overlaps(weekend) -> "주말 시간이 서로 겹쳐요"
        else -> null
    }
    private val day = old?.day ?: DayLimits()
    var dayMax by mutableIntStateOf(day.maxSessions)
    var gap by mutableIntStateOf(day.minGapMinutes)
    var weekdayDoubles by mutableIntStateOf(day.weekdayDoubleMaxPerWeek)
    /** 실외 운동 조건. 처음엔 아무것도 안 고름 (안 고르면 날씨를 안 봄) */
    var weather by mutableStateOf(old?.weather ?: WeatherRules.NONE)

    fun toRules(): Rules = draft.copy(
        availability = listOfNotNull(
            DayWindows(WEEKDAYS, weekday).takeIf { weekday.isNotEmpty() },
            DayWindows(WEEKEND, weekend).takeIf { weekend.isNotEmpty() },
        ),
        day = DayLimits(maxSessions = dayMax, minGapMinutes = gap, weekdayDoubleMaxPerWeek = weekdayDoubles),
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
        "어떤 운동을 하나요?" to { StepActivities(a) },
        "주에 몇 번 이상 할까요?" to { StepCounts(a) },
        "언제 운동할 수 있나요?" to { StepTimes(a) },
        "하루에 몇 개까지, 얼마나 쉬고?" to { StepDay(a) },
        // 운동 규칙·고정 일정·넣는 순서는 질문에서 뺌 (12/04 사용자 결정): 기본값으로 두고 '내 설정'에서 고침
        if (a.draft.activities.any { it.outdoor }) "실외 운동 조건" to { OutdoorEditor(a.weather) { a.weather = it } } else null,
        "삼성헬스와 연결할게요" to { StepHealth(model) },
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
                step == 0 && a.draft.activities.isEmpty() -> "운동을 하나 이상 골라 주세요"
                step == STEP_TIMES -> a.timeProblem
                else -> null
            }
            if (problem != null) Text(problem, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.miss)
            // 운동·시간만 정하면 나머지는 기본값으로 바로 계획을 볼 수 있음
            if (step in STEP_TIMES until steps.lastIndex && problem == null) Pill("나머지는 기본값으로 계획 보기", { onDone(a.toRules()) }, ghost = true, modifier = Modifier)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step > 0) Pill("이전", { step-- }, ghost = true, modifier = Modifier.weight(1f))
                else if (again) Pill("그만두기", { model.cancelOnboarding() }, ghost = true, modifier = Modifier.weight(1f))
                val last = step == steps.lastIndex
                Pill(if (last) "계획 만들기" else "다음", { if (last) onDone(a.toRules()) else step++ }, modifier = Modifier.weight(1f), enabled = problem == null)
            }
        }
    }
}

/** 큰 흐름: 운동 선택(1~2) → 가능한 시간(3) → 세부 조건(4~) → 계획 확인 */
private fun stageOf(step: Int) = when { step <= 1 -> 0; step == STEP_TIMES -> 1; else -> 2 }
private const val STEP_TIMES = 2

@Composable
private fun Flow(now: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("운동 선택", "가능한 시간", "세부 조건", "계획 확인").forEachIndexed { i, name ->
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
private fun StepActivities(a: Answers) {
    ActivityListEditor(
        a.draft, { a.draft = it },
        add = { r, d -> Catalog.add(r, d) }, remove = { r, id -> Catalog.remove(r, id) },
        presets = Catalog.presets.filter { it.id !in Catalog.fixedOnly },
    )
    Hint("눌러서 고치거나 빼요. 수영 강습처럼 정해진 시간에 하는 운동은 '내 설정' → 고정 일정에서 넣어요")
}

@Composable
private fun StepCounts(a: Answers) {
    val r = a.draft
    r.groups.forEach { g ->
        val t = Target(group = g)
        Ask("$g (주 최소, 0 = 정하지 않음)")
        Chips((0..7).toList(), r.countRules.firstOrNull { it.target == t }?.min ?: 0, { if (it == 0) "정하지 않음" else "${it}회" }) {
            a.draft = a.draft.withMinimum(t, it)
        }
    }
    // 부위 (예: 헬스 하체): 최소 = 최대
    r.activities.forEach { act ->
        act.parts.forEach { p ->
            val t = Target(activity = act.id, part = p)
            val now = r.countRules.firstOrNull { it.target == t }
            Ask("${r.label(t)} 주 몇 번 (최대도 같음)")
            Chips((0..3).toList(), now?.min ?: 0, { "${it}번" }) { n ->
                a.draft = a.draft.copy(constraints = a.draft.constraints.filter { it != now } + CountRule(t, n, n))
            }
        }
    }
    Hint("상한·사이 간격·같이 못 하는 운동·넣는 순서는 기본값으로 두고, 나중에 '내 설정'에서 고쳐요")
}

@Composable
private fun StepTimes(a: Answers) {
    Times("평일", a.weekday, TimeChoices.weekdayIdeas) { a.weekday = it }
    HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 18.dp), color = C.line)
    Times("주말", a.weekend, TimeChoices.weekendIdeas) { a.weekend = it }
}

/** 시간대마다 [시작] – [끝] 한 줄. 「빼기」는 맨 아래 줄부터 뺌 (다 빼면 그날은 운동 안 함) */
@Composable
internal fun Times(title: String, list: List<TimeWindow>, ideas: List<TimeWindow>, onChange: (List<TimeWindow>) -> Unit) {
    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.ink)
    if (list.isEmpty()) Text("운동 안 해요", fontSize = 14.sp, color = C.sub, modifier = Modifier.padding(top = 10.dp))
    list.forEachIndexed { i, w ->
        fun set(n: TimeWindow) = onChange(list.mapIndexed { j, o -> if (j == i) n else o })
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RangePick("$title 시작 시각", w.start, TimeChoices.starts, { "$it" }, Modifier.weight(1f)) { set(TimeChoices.withStart(w, it)) }
            Text("–", fontSize = 16.sp, color = C.ink)
            RangePick("$title 끝 시각", w.end, TimeChoices.ends(w.start), { "$it" }, Modifier.weight(1f)) { set(w.copy(end = it)) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        TimeChoices.next(list, ideas)?.let { n -> RangeAction("+  시간 추가", "$title 시간 추가", C.ok) { onChange(list + n) } }
        Spacer(Modifier.weight(1f))
        if (list.isNotEmpty()) RangeAction("빼기", "$title 마지막 시간 빼기", C.sub) { onChange(list.dropLast(1)) }
    }
}

@Composable
private fun RangeAction(text: String, label: String, color: Color, onClick: () -> Unit) = Text(
    text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = color,
    modifier = Modifier.clip(ITEM_SHAPE).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).padding(10.dp),
)

/** 누르면 목록이 열리는 칸 (시각·기온). 목록은 지금 값이 보이게 열림 */
@Composable
private fun <T> RangePick(label: String, now: T, options: List<T>, text: (T) -> String, modifier: Modifier, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().clip(ITEM_SHAPE).background(C.soft).border(1.dp, C.edge, ITEM_SHAPE)
                .clickable(role = Role.DropdownList, onClickLabel = "$label 고르기") { open = true }.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text(now), fontSize = 16.sp, color = C.ink, maxLines = 1, modifier = Modifier.weight(1f).semantics { contentDescription = "$label ${text(now)}" })
            Glyph(R.drawable.ic_chevron_16, C.ink, Modifier.rotate(90f))
        }
        if (open) {
            val row = with(LocalDensity.current) { 48.dp.roundToPx() } // 목록 한 줄 높이
            val scroll = rememberScrollState(((options.indexOf(now) - 2) * row).coerceAtLeast(0))
            DropdownMenu(true, { open = false }, Modifier.heightIn(max = 320.dp), scrollState = scroll, shape = ITEM_SHAPE, containerColor = C.card, border = BorderStroke(1.dp, C.edge)) {
                options.forEach { t ->
                    DropdownMenuItem({ Text(text(t), fontSize = 15.sp, color = if (t == now) C.ok else C.ink, fontWeight = if (t == now) FontWeight.Bold else FontWeight.Normal) }, { open = false; onPick(t) })
                }
            }
        }
    }
}

@Composable
private fun StepDay(a: Answers) {
    Ask("하루 최대")
    Chips(listOf(1, 2, 3), a.dayMax, { "${it}개" }) { a.dayMax = it }
    Ask("운동 사이 최소")
    Chips(listOf(60, 90, 120, 180), a.gap, { if (it % 60 == 0) "${it / 60}시간" else "${it / 60}시간 ${it % 60}분" }) { a.gap = it }
    Ask("평일에 하루 2개는 주 몇 번까지")
    Chips((0..5).toList(), a.weekdayDoubles, { "${it}번" }) { a.weekdayDoubles = it }
}

/** 실외 운동 조건 (첫 질문·내 설정 같이 씀). 모든 실외 운동에 똑같이 적용. 다 안 골라도 됨 */
@Composable
internal fun OutdoorEditor(w: WeatherRules, onChange: (WeatherRules) -> Unit) {
    Hint("실외 운동 전체에 적용돼요. 안 고른 조건은 신경 쓰지 않아요")
    Ask("비·눈")
    Condition(w.precipitation) { onChange(w.copy(precipitation = it)) }
    Ask("미세먼지 나쁨 이상")
    Condition(w.dust) { onChange(w.copy(dust = it)) }
    Ask("기온")
    val t = w.temp
    if (t == null) RangeAction("+  기온 범위 추가", "기온 범위 추가", C.ok) { onChange(w.copy(temp = TempChoices.first)) }
    else {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RangePick("최저 기온", t.min, TempChoices.mins, { "$it℃" }, Modifier.weight(1f)) { onChange(w.copy(temp = TempChoices.withMin(t, it))) }
            Text("–", fontSize = 16.sp, color = C.ink)
            RangePick("최고 기온", t.max, TempChoices.maxes(t.min), { "$it℃" }, Modifier.weight(1f)) { onChange(w.copy(temp = t.copy(max = it))) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("이 기온일 때만 넣어요", fontSize = 12.sp, color = C.sub, modifier = Modifier.weight(1f))
            RangeAction("빼기", "기온 범위 빼기", C.sub) { onChange(w.copy(temp = null)) }
        }
    }
    if (w.precipitation == Severity.AVOID || w.dust == Severity.AVOID) Why("가능하면 피함 = 다른 시간이 있으면 피하고, 없으면 가장 덜 나쁜 시간에 넣고 이유를 알려줘요.")
}

/** 고른 것을 다시 누르면 안 고른 것(상관없음)으로 */
@Composable
private fun Condition(now: Severity, onChange: (Severity) -> Unit) =
    Chips(listOf(Severity.FORBID, Severity.AVOID), now, { it.label }) { onChange(if (it == now) Severity.IGNORE else it) }

@Composable
private fun StepHealth(model: WorkoutModel) {
    HealthLink(model)
    Why("운동하면 삼성헬스 기록이 실제 시각과 시간 그대로 들어와요. 삼성헬스에서 지우면 여기서도 취소돼요. 기록이 없으면 직접 입력할 수 있어요.")
    Hint("운동 시작 30분 전에 알려드려요")
}
