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
import app.workoutplanner.planner.Area
import app.workoutplanner.planner.CountRule
import app.workoutplanner.planner.CrowdWindow
import app.workoutplanner.planner.DayLimits
import app.workoutplanner.planner.DayWindows
import app.workoutplanner.planner.Place
import app.workoutplanner.planner.RecordCheckRules
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Severity
import app.workoutplanner.planner.Target
import app.workoutplanner.planner.TempRule
import app.workoutplanner.planner.TimeChoices
import app.workoutplanner.planner.TimeWindow
import app.workoutplanner.planner.WeatherRules
import app.workoutplanner.planner.countRules
import app.workoutplanner.planner.groups
import app.workoutplanner.planner.label
import app.workoutplanner.planner.withMinimum
import java.time.DayOfWeek
import java.time.LocalTime

/** 붐비는 시간 칩 → 시간대 */
private enum class Crowd(val label: String, val weekend: Boolean, val from: Int, val to: Int) {
    WD_MORNING("평일 아침 6~9시", false, 6, 9),
    WD_LUNCH("평일 점심 12~13시", false, 12, 13),
    WD_EVENING("평일 저녁 18~21시", false, 18, 21),
    WE_MORNING("주말 오전 9~12시", true, 9, 12),
    WE_AFTERNOON("주말 오후 13~18시", true, 13, 18),
}

/** 묶음별 장소 답 */
private class PlaceAnswer(area: Area, travel: Int) {
    var area by mutableStateOf(area)
    var travel by mutableIntStateOf(travel)
    var crowded by mutableStateOf(setOf<Crowd>())
}

/** 첫 실행 질문 답 (기본값 미리 골라 둠 — 나중에 '내 설정'에서 수정). */
private class Answers {
    /**
     * 운동 목록 + 기본 규칙·순서 (질문하면서 바로 고침).
     * 수영 강습은 기본에서 뺌: 고정 일정 질문을 없애서(12/04) 질문만으로는 강습 시간을 못 넣음 → '내 설정'에서 추가
     */
    var draft by mutableStateOf(
        listOf("GYM", "RUN", "FREE_SWIM").fold(Rules(availability = emptyList(), activities = emptyList())) { r, id ->
            Catalog.add(r, Catalog.presets.first { it.id == id })
        },
    )
    var workStart by mutableIntStateOf(9)
    var workEnd by mutableIntStateOf(18)
    var commute by mutableIntStateOf(30)
    /** 평일 시간을 직접 고치기 전에는 퇴근 시각을 따라감 */
    private var weekdayPicked by mutableStateOf<List<TimeWindow>?>(null)
    var weekday: List<TimeWindow>
        get() = weekdayPicked ?: listOf(TimeChoices.evening(workEnd))
        set(v) { weekdayPicked = v }
    var weekend by mutableStateOf(listOf(TimeChoices.weekend))
    /** 시간 답이 이상하면 이유 (다음으로 못 넘어감) */
    val timeProblem get() = when {
        weekday.isEmpty() && weekend.isEmpty() -> "운동할 시간을 하나 이상 넣어 주세요"
        TimeChoices.overlaps(weekday) -> "평일 시간이 서로 겹쳐요"
        TimeChoices.overlaps(weekend) -> "주말 시간이 서로 겹쳐요"
        else -> null
    }
    /** 묶음 이름 → 장소 답 (헬스는 회사 근처, 나머지는 집 근처가 기본) */
    private val places = mutableMapOf<String, PlaceAnswer>()
    fun place(group: String) = places.getOrPut(group) { PlaceAnswer(if (group == "헬스") Area.WORK else Area.HOME, 10) }
    var dayMax by mutableIntStateOf(2)
    var gap by mutableIntStateOf(120)
    var weekdayDoubles by mutableIntStateOf(2)
    var rain by mutableStateOf(Severity.FORBID)
    var coldAt by mutableStateOf(0.0)
    var cold by mutableStateOf(Severity.AVOID)
    var heatAt by mutableStateOf(33.0)
    var heat by mutableStateOf(Severity.AVOID)
    var dust by mutableStateOf(Severity.AVOID)
    var remindBefore by mutableIntStateOf(30)
    var checkDelay by mutableIntStateOf(60)

    fun toRules(): Rules {
        fun t(h: Int, m: Int = 0) = LocalTime.of(h.coerceIn(0, 23), m)
        val weekdays = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        val wd = weekday.map { it.copy(origin = TimeChoices.weekdayOrigin(it, workStart, workEnd, commute)) }
        val we = weekend.map { it.copy(origin = Area.HOME) }
        // 장소는 묶음마다 하나 (예: 수영 강습·자유수영 → 같은 수영장)
        val groups = draft.groups
        val placeId = groups.withIndex().associate { (i, g) -> g to "place_${i + 1}" }
        val places = groups.map { g ->
            val a = place(g)
            Place(placeId.getValue(g), g, a.area, a.travel, a.crowded.map { cr ->
                CrowdWindow(if (cr.weekend) listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) else weekdays, t(cr.from), t(cr.to))
            })
        }
        return draft.copy(
            availability = listOfNotNull(
                DayWindows(weekdays, wd).takeIf { wd.isNotEmpty() },
                DayWindows(listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), we).takeIf { we.isNotEmpty() },
            ),
            day = DayLimits(maxSessions = dayMax, minGapMinutes = gap, weekdayDoubleMaxPerWeek = weekdayDoubles),
            activities = draft.activities.map { it.copy(place = placeId[it.groupName]) },
            weather = WeatherRules(rain, TempRule(coldAt, cold), TempRule(heatAt, heat), dust),
            places = places,
            commuteMinutes = commute,
            reminderMinutesBefore = remindBefore,
            recordCheck = RecordCheckRules(delayMinutes = checkDelay),
        )
    }
}

/** 첫 실행 질문 화면: 순서대로, 칩·버튼만. 끝나면 규칙 저장 + 첫 주 계획. */
@Composable
fun Onboarding(onDone: (Rules) -> Unit) {
    val a = remember { Answers() }
    var step by rememberSaveable { mutableIntStateOf(0) }
    val steps: List<Pair<String, @Composable () -> Unit>> = listOf(
        "어떤 운동을 하나요?" to { StepActivities(a) },
        "주에 몇 번 이상 할까요?" to { StepCounts(a) },
        "평일 근무 시간은요?" to { StepWork(a) },
        "언제 운동할 수 있나요?" to { StepTimes(a) },
        "운동은 어디서 하나요?" to { StepPlaces(a) },
        "하루에 몇 개까지, 얼마나 쉬고?" to { StepDay(a) },
        // 운동 규칙·고정 일정·넣는 순서는 질문에서 뺌 (12/04 사용자 결정): 기본값으로 두고 '내 설정'에서 고침
        "날씨 기준 (야외 운동)" to { StepWeather(a) },
        "알림" to { StepAlarm(a) },
    )
    val stage = stageOf(step)
    BackHandler(step > 0) { step-- }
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
                val last = step == steps.lastIndex
                Pill(if (last) "계획 만들기" else "다음", { if (last) onDone(a.toRules()) else step++ }, modifier = Modifier.weight(1f), enabled = problem == null)
            }
        }
    }
}

/** 큰 흐름: 운동 선택(1~2) → 가능한 시간(3~5) → 세부 조건(6~8) → 계획 확인 */
private fun stageOf(step: Int) = when { step <= 1 -> 0; step <= 4 -> 1; else -> 2 }
private const val STEP_TIMES = 3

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
    // 고른 운동만 보여줌 (12/04 사용자 결정). 다른 운동은 「+ 운동 추가」에서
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
private fun StepWork(a: Answers) {
    Ask("출근")
    Chips(listOf(7, 8, 9, 10), a.workStart, { "${it}시" }) { a.workStart = it }
    Ask("퇴근")
    Chips(listOf(17, 18, 19, 20), a.workEnd, { "${it}시" }) { a.workEnd = it }
    Ask("집 ↔ 회사 (편도)")
    Chips(listOf(10, 20, 30, 45, 60), a.commute, { "${it}분" }) { a.commute = it }
}

@Composable
private fun StepTimes(a: Answers) {
    Times("평일", a.weekday, TimeChoices.weekdayIdeas(a.workStart, a.workEnd, a.commute)) { a.weekday = it }
    HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 18.dp), color = C.line)
    Times("주말", a.weekend, TimeChoices.weekendIdeas) { a.weekend = it }
}

/** 시간대마다 [시작] – [끝] 한 줄. 「빼기」는 맨 아래 줄부터 뺌 (다 빼면 그날은 운동 안 함) */
@Composable
private fun Times(title: String, list: List<TimeWindow>, ideas: List<TimeWindow>, onChange: (List<TimeWindow>) -> Unit) {
    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.ink)
    if (list.isEmpty()) Text("운동 안 해요", fontSize = 14.sp, color = C.sub, modifier = Modifier.padding(top = 10.dp))
    list.forEachIndexed { i, w ->
        fun set(n: TimeWindow) = onChange(list.mapIndexed { j, o -> if (j == i) n else o })
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TimePick("$title 시작", w.start, TimeChoices.starts, Modifier.weight(1f)) { set(TimeChoices.withStart(w, it)) }
            Text("–", fontSize = 16.sp, color = C.ink)
            TimePick("$title 끝", w.end, TimeChoices.ends(w.start), Modifier.weight(1f)) { set(w.copy(end = it)) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        TimeChoices.next(list, ideas)?.let { n -> TimeAction("+  시간 추가", "$title 시간 추가", C.ok) { onChange(list + n) } }
        Spacer(Modifier.weight(1f))
        if (list.isNotEmpty()) TimeAction("빼기", "$title 마지막 시간 빼기", C.sub) { onChange(list.dropLast(1)) }
    }
}

@Composable
private fun TimeAction(text: String, label: String, color: Color, onClick: () -> Unit) = Text(
    text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = color,
    modifier = Modifier.clip(ITEM_SHAPE).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).padding(10.dp),
)

/** 누르면 시각 목록이 열리는 칸. 목록은 지금 시각이 보이게 열림 */
@Composable
private fun TimePick(label: String, now: LocalTime, options: List<LocalTime>, modifier: Modifier, onPick: (LocalTime) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().clip(ITEM_SHAPE).background(C.soft).border(1.dp, C.edge, ITEM_SHAPE)
                .clickable(role = Role.DropdownList, onClickLabel = "$label 시각 고르기") { open = true }.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$now", fontSize = 16.sp, color = C.ink, maxLines = 1, modifier = Modifier.weight(1f).semantics { contentDescription = "$label $now" })
            Glyph(R.drawable.ic_chevron_16, C.ink, Modifier.rotate(90f))
        }
        if (open) {
            val row = with(LocalDensity.current) { 48.dp.roundToPx() } // 목록 한 줄 높이
            val scroll = rememberScrollState(((options.indexOf(now) - 2) * row).coerceAtLeast(0))
            DropdownMenu(true, { open = false }, Modifier.heightIn(max = 320.dp), scrollState = scroll, shape = ITEM_SHAPE, containerColor = C.card, border = BorderStroke(1.dp, C.edge)) {
                options.forEach { t ->
                    DropdownMenuItem({ Text("$t", fontSize = 15.sp, color = if (t == now) C.ok else C.ink, fontWeight = if (t == now) FontWeight.Bold else FontWeight.Normal) }, { open = false; onPick(t) })
                }
            }
        }
    }
}

@Composable
private fun StepPlaces(a: Answers) {
    a.draft.groups.forEach { g ->
        val p = a.place(g)
        Ask(g)
        Chips(Area.entries.toList(), p.area, { it.label }) { p.area = it }
        Chips(listOf(0, 10, 20, 30, 45, 60), p.travel, { if (it == 0) "바로 앞" else "${it}분" }) { p.travel = it }
        Hint("붐벼서 피하고 싶은 시간 (안 고르면 상관없음)")
        MultiChips(Crowd.entries.toList(), p.crowded, { it.label }) { p.crowded = it }
    }
    Why("예: 퇴근 18시 + 회사 근처 10분 → 18:10부터. 집 근처면 퇴근길 ${a.commute}분을 더해요. 장소가 다른 두 운동 사이에도 이동 시간을 더해요.")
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

@Composable
private fun StepWeather(a: Answers) {
    val outdoor = a.draft.activities.filter { it.outdoor }
    if (outdoor.isEmpty()) {
        Hint("야외 운동이 없어서 날씨는 상관없어요 (운동을 야외로 바꾸면 '내 설정'에서 정해요)")
        return
    }
    Hint("적용: ${outdoor.joinToString("·") { it.name }}")
    Ask("비·눈")
    Chips(Severity.entries.toList(), a.rain, { it.label }) { a.rain = it }
    Ask("추위")
    Chips(listOf(0.0, 5.0, 10.0), a.coldAt, { if (it == 0.0) "영하" else "${it.toInt()}℃ 미만" }) { a.coldAt = it }
    Chips(Severity.entries.toList(), a.cold, { it.label }) { a.cold = it }
    Ask("폭염")
    Chips(listOf(30.0, 33.0, 35.0), a.heatAt, { "${it.toInt()}℃ 이상" }) { a.heatAt = it }
    Chips(Severity.entries.toList(), a.heat, { it.label }) { a.heat = it }
    Ask("미세먼지 나쁨 이상")
    Chips(Severity.entries.toList(), a.dust, { it.label }) { a.dust = it }
    Why("가능하면 피함 = 다른 시간이 있으면 피하고, 없으면 가장 덜 나쁜 시간에 넣고 이유를 알려줘요.")
}

@Composable
private fun StepAlarm(a: Answers) {
    Ask("운동 전 알림")
    Chips(listOf(10, 30, 60, 0), a.remindBefore, { if (it == 0) "안 받음" else "${it}분 전" }) { a.remindBefore = it }
    Ask("운동 끝나고 워치 기록 확인")
    Chips(listOf(30, 60), a.checkDelay, { if (it == 60) "1시간 뒤" else "${it}분 뒤" }) { a.checkDelay = it }
    Hint("기록이 없으면 \"계획을 다시 짤까요?\" 하고 물어봐요")
}
