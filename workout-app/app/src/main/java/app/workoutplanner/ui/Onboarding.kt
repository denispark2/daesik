package app.workoutplanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.planner.Activity
import app.workoutplanner.planner.ActivityRule
import app.workoutplanner.planner.Area
import app.workoutplanner.planner.Category
import app.workoutplanner.planner.CrowdWindow
import app.workoutplanner.planner.DayLimits
import app.workoutplanner.planner.DayWindows
import app.workoutplanner.planner.FillRules
import app.workoutplanner.planner.FixedSession
import app.workoutplanner.planner.LegRules
import app.workoutplanner.planner.Minimum
import app.workoutplanner.planner.Place
import app.workoutplanner.planner.RecordCheckRules
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Severity
import app.workoutplanner.planner.TempRule
import app.workoutplanner.planner.TimeWindow
import app.workoutplanner.planner.WeatherRules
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

/** 운동별 장소 답 */
private class PlaceAnswer(area: Area, travel: Int) {
    var area by mutableStateOf(area)
    var travel by mutableIntStateOf(travel)
    var crowded by mutableStateOf(setOf<Crowd>())
}

/** 첫 실행 질문 답 (기본값 미리 골라 둠 — 나중에 '내 규칙'에서 수정). */
private class Answers {
    var mins by mutableStateOf(mapOf(Category.GYM to 4, Category.RUN to 2, Category.SWIM to 2))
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
    val places = mapOf(
        Category.GYM to PlaceAnswer(Area.WORK, 10),
        Category.RUN to PlaceAnswer(Area.HOME, 10),
        Category.SWIM to PlaceAnswer(Area.HOME, 10),
    )
    var dayMax by mutableIntStateOf(2)
    var gap by mutableIntStateOf(120)
    var weekdayDoubles by mutableIntStateOf(2)
    var legs by mutableIntStateOf(2)
    var noRunAfterLeg by mutableStateOf(true)
    var legGap24 by mutableStateOf(true)
    var lessonDays by mutableStateOf(setOf<DayOfWeek>())
    var lessonHour by mutableIntStateOf(20)
    var lessonMinutes by mutableIntStateOf(60)
    var rain by mutableStateOf(Severity.FORBID)
    var coldAt by mutableStateOf(0.0)
    var cold by mutableStateOf(Severity.AVOID)
    var heatAt by mutableStateOf(33.0)
    var heat by mutableStateOf(Severity.AVOID)
    var dust by mutableStateOf(Severity.AVOID)
    var remindBefore by mutableIntStateOf(30)
    var checkDelay by mutableIntStateOf(60)

    fun active(c: Category) = (mins[c] ?: 0) > 0

    fun toRules(): Rules {
        fun t(h: Int, m: Int = 0) = LocalTime.of(h.coerceIn(0, 23), m)
        val weekdays = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        val wd = buildList {
            if (afterWork) add(TimeWindow(t(workEnd), t(eveningUntil), Area.WORK))
            if (beforeWork) {
                // 출근 전: 06시 ~ (출근 - 출퇴근 시간)
                val end = t(workStart).minusMinutes(commute.toLong())
                if (end > t(6, 30)) add(TimeWindow(t(6), end, Area.HOME))
            }
            if (lunch) add(TimeWindow(t(12), t(13), Area.WORK))
        }
        val placeIds = mapOf(Category.GYM to "gym", Category.RUN to "run", Category.SWIM to "pool")
        val names = mapOf(Category.GYM to "헬스장", Category.RUN to "러닝 코스", Category.SWIM to "수영장")
        val places = places.filterKeys { active(it) }.map { (c, a) ->
            Place(placeIds.getValue(c), names.getValue(c), a.area, a.travel, a.crowded.map { cr ->
                CrowdWindow(if (cr.weekend) listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) else weekdays, t(cr.from), t(cr.to))
            })
        }
        return Rules(
            availability = listOfNotNull(
                DayWindows(weekdays, wd).takeIf { wd.isNotEmpty() },
                DayWindows(listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), listOf(TimeWindow(t(weekendFrom), t(weekendTo), Area.HOME)))
                    .takeIf { weekend },
            ),
            day = DayLimits(maxSessions = dayMax, minGapMinutes = gap, weekdayDoubleMaxPerWeek = weekdayDoubles),
            activities = listOf(
                ActivityRule(Activity.GYM, 80, place = "gym"),
                ActivityRule(Activity.RUN, 60, outdoor = true, place = "run"),
                ActivityRule(Activity.FREE_SWIM, 60, place = "pool"),
                ActivityRule(Activity.SWIM_LESSON, lessonMinutes, place = "pool"),
            ),
            minimums = mins.filter { it.value > 0 }.map { Minimum(it.key, it.value) },
            weather = WeatherRules(rain, TempRule(coldAt, cold), TempRule(heatAt, heat), dust),
            legs = LegRules(
                minPerWeek = if (active(Category.GYM)) legs else 0,
                maxPerWeek = if (active(Category.GYM)) legs else 0,
                noRunOnLegDayAndNextDay = noRunAfterLeg,
                minHoursBetween = if (legGap24) 24 else 0,
            ),
            fixed = if (!active(Category.SWIM)) emptyList()
            else lessonDays.sorted().map { FixedSession(Activity.SWIM_LESSON, it, t(lessonHour), lessonMinutes, "수영 강습") },
            fill = FillRules(
                extraOrder = listOf(Activity.FREE_SWIM to Category.SWIM, Activity.GYM to Category.GYM, Activity.RUN to Category.RUN)
                    .filter { active(it.second) }.map { it.first },
                extraUpToPerDay = 1,
            ),
            places = places,
            commuteMinutes = commute,
            reminderMinutesBefore = remindBefore,
            recordCheck = RecordCheckRules(delayMinutes = checkDelay),
        )
    }
}

private val DAY_LABEL = listOf("월", "화", "수", "목", "금", "토", "일")

/** 첫 실행 질문 화면: 순서대로, 칩·버튼만. 끝나면 규칙 저장 + 첫 주 계획. */
@Composable
fun Onboarding(onDone: (Rules) -> Unit) {
    val a = remember { Answers() }
    var step by rememberSaveable { mutableIntStateOf(0) }
    val steps: List<Pair<String, @Composable () -> Unit>> = listOf(
        "어떤 운동을 주에 몇 번 이상 할까요?" to { StepSports(a) },
        "평일 근무 시간은요?" to { StepWork(a) },
        "언제 운동할 수 있나요?" to { StepTimes(a) },
        "운동은 어디서 하나요?" to { StepPlaces(a) },
        "하루에 몇 개까지, 얼마나 쉬고?" to { StepDay(a) },
        "하체 운동 규칙" to { StepLegs(a) },
        "고정 일정 (수영 강습)" to { StepLesson(a) },
        "날씨 기준 (러닝)" to { StepWeather(a) },
        "알림" to { StepAlarm(a) },
    )
    Column(Modifier.fillMaxSize().background(C.bg)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Title(steps[step].first, "${step + 1} / ${steps.size} · 기본값이 골라져 있어요. 나중에 '내 규칙'에서 바꿀 수 있어요")
            Card { steps[step].second() }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (step > 0) Column(Modifier.weight(1f)) { Pill("이전", { step-- }, ghost = true) }
            Column(Modifier.weight(1f)) {
                if (step < steps.lastIndex) Pill("다음", { step++ }) else Pill("계획 만들기", { onDone(a.toRules()) })
            }
        }
    }
}

// ---------- 질문들 ----------

@Composable
private fun StepSports(a: Answers) {
    listOf(Category.GYM, Category.RUN, Category.SWIM).forEach { c ->
        Ask("${c.label} (주 최소, 0 = 안 함)")
        Chips((0..6).toList(), a.mins[c] ?: 0, { if (it == 0) "안 함" else "${it}회" }) { a.mins = a.mins + (c to it) }
    }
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
    a.places.filterKeys { a.active(it) }.forEach { (c, p) ->
        Ask(c.label)
        Chips(Area.entries.toList(), p.area, { it.label }) { p.area = it }
        Chips(listOf(10, 20, 30, 45, 60), p.travel, { "${it}분" }) { p.travel = it }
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
private fun StepLegs(a: Answers) {
    if (!a.active(Category.GYM)) {
        Hint("헬스를 안 해서 넘어가요")
        return
    }
    Ask("하체 주 몇 번 (최대도 같음)")
    Chips((0..3).toList(), a.legs, { "${it}번" }) { a.legs = it }
    Toggle("하체 한 날·다음 날 러닝 안 함", a.noRunAfterLeg) { a.noRunAfterLeg = it }
    Toggle("하체 사이 24시간 이상", a.legGap24) { a.legGap24 = it }
}

@Composable
private fun StepLesson(a: Answers) {
    if (!a.active(Category.SWIM)) {
        Hint("수영을 안 해서 넘어가요")
        return
    }
    Ask("강습 요일 (없으면 안 고름)")
    MultiChips(DayOfWeek.entries.toList(), a.lessonDays, { DAY_LABEL[it.value - 1] }) { a.lessonDays = it }
    if (a.lessonDays.isNotEmpty()) {
        Ask("시작")
        Chips(listOf(6, 7, 19, 20, 21), a.lessonHour, { "${it}시" }) { a.lessonHour = it }
        Ask("길이 (준비 포함)")
        Chips(listOf(50, 60, 90), a.lessonMinutes, { "${it}분" }) { a.lessonMinutes = it }
        Hint("강습은 모든 규칙보다 먼저 넣어요")
    }
}

@Composable
private fun StepWeather(a: Answers) {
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

// ---------- 작은 부품 ----------

@Composable
private fun Ask(text: String) =
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))

@Composable
private fun Hint(text: String) = Text(text, fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))

@Composable
private fun ChipBox(label: String, on: Boolean, onClick: () -> Unit) = Text(
    label, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
    color = if (on) Color.White else C.ink,
    modifier = Modifier.padding(end = 6.dp, bottom = 6.dp).clip(RoundedCornerShape(99.dp))
        .background(if (on) C.ok else C.soft).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) =
    FlowRow { options.forEach { o -> ChipBox(label(o), o == selected) { onPick(o) } } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> MultiChips(options: List<T>, selected: Set<T>, label: (T) -> String, onChange: (Set<T>) -> Unit) =
    FlowRow { options.forEach { o -> ChipBox(label(o), o in selected) { onChange(if (o in selected) selected - o else selected + o) } } }

@Composable
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth()) { ChipBox((if (on) "✓ " else "") + label, on) { onChange(!on) } }

