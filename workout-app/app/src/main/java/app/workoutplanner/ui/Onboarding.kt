package app.workoutplanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    var beforeWork by mutableStateOf(false)
    var lunch by mutableStateOf(false)
    var afterWork by mutableStateOf(true)
    var eveningUntil by mutableIntStateOf(21)
    var weekend by mutableStateOf(true)
    var weekendFrom by mutableIntStateOf(9)
    var weekendTo by mutableIntStateOf(19)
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
        val wd = buildList {
            if (afterWork) add(TimeWindow(t(workEnd), t(eveningUntil), Area.WORK))
            if (beforeWork) {
                // 출근 전: 06시 ~ (출근 - 출퇴근 시간). 운동 장소 → 회사 시간은 따로 안 뺌 (12/02 사용자 결정)
                val end = t(workStart).minusMinutes(commute.toLong())
                if (end > t(6, 30)) add(TimeWindow(t(6), end, Area.HOME))
            }
            if (lunch) add(TimeWindow(t(12), t(13), Area.WORK))
        }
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
                DayWindows(listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), listOf(TimeWindow(t(weekendFrom), t(weekendTo), Area.HOME)))
                    .takeIf { weekend },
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
    Column(Modifier.fillMaxSize().background(C.bg)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Title(steps[step].first, "기본값이 골라져 있어요. 계획을 본 뒤에도 바꿀 수 있어요")
            Flow(step)
            Card { steps[step].second() }
        }
        // 운동·시간만 정하면 나머지는 기본값으로 바로 계획을 볼 수 있음 (12/08)
        if (step in TIME_LAST - 1 until steps.lastIndex) Column(Modifier.padding(horizontal = 12.dp)) {
            Pill("나머지는 기본값으로 계획 보기", { onDone(a.toRules()) }, ghost = true)
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (step > 0) Column(Modifier.weight(1f)) { Pill("이전", { step-- }, ghost = true) }
            Column(Modifier.weight(1f)) {
                when {
                    step == 0 && a.draft.activities.isEmpty() -> Pill("운동을 하나 이상 골라 주세요", {}, ghost = true)
                    step < steps.lastIndex -> Pill("다음", { step++ })
                    else -> Pill("계획 만들기", { onDone(a.toRules()) })
                }
            }
        }
    }
}

/** 큰 흐름: 운동 선택(1~2) → 가능한 시간(3~5) → 세부 조건(6~8) → 계획 확인 */
private const val EXERCISE_LAST = 1
private const val TIME_LAST = 4

@Composable
private fun Flow(step: Int) {
    val now = when { step <= EXERCISE_LAST -> 0; step <= TIME_LAST -> 1; else -> 2 }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("운동 선택", "가능한 시간", "세부 조건", "계획 확인").forEachIndexed { i, name ->
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(ITEM_SHAPE).background(if (i <= now) C.ok else C.line))
                Text(name, fontSize = 11.5.sp, color = if (i == now) C.ink else C.sub,
                    fontWeight = if (i == now) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(top = 5.dp))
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
    Ask("평일 (여러 개 고르기)")
    Toggle("출근 전", a.beforeWork) { a.beforeWork = it }
    Toggle("점심", a.lunch) { a.lunch = it }
    Toggle("퇴근 후", a.afterWork) { a.afterWork = it }
    if (a.afterWork) {
        Ask("퇴근 후 몇 시까지")
        Chips(listOf(20, 21, 22), a.eveningUntil, { "${it}시" }) { a.eveningUntil = it }
    }
    Ask("주말")
    Toggle("주말에도 운동", a.weekend) { a.weekend = it }
    if (a.weekend) {
        Chips(listOf(7, 8, 9, 10), a.weekendFrom, { "${it}시부터" }) { a.weekendFrom = it }
        Chips(listOf(18, 19, 20, 21), a.weekendTo, { "${it}시까지" }) { a.weekendTo = it }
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
