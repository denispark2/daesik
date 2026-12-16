package app.workoutplanner.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 홈 화면 위젯: 시간·기록에 따라 무엇을 보여주고 버튼이 무엇을 하는지 */
class WidgetInfoTest {
    private val week = LocalDate.of(2027, 3, 1) // 월요일
    private val rules = Rules(
        availability = listOf(DayWindows(DayOfWeek.entries.toList(), listOf(TimeWindow(LocalTime.of(18, 0), LocalTime.of(22, 0))))),
        activities = listOf(ActivityDef("GYM", "헬스", parts = listOf("하체")), ActivityDef("RUN", "러닝", outdoor = true), ActivityDef("SWIM", "수영")),
        constraints = listOf(CountRule(Target(group = "헬스"), 2), CountRule(Target(group = "러닝"), 3), CountRule(Target(group = "수영"), 1), CountRule(Target(group = "헬스", part = "하체"), 1)),
    )
    private lateinit var before: Locale
    @BeforeTest fun korean() { before = Locale.getDefault(); Locale.setDefault(Locale.KOREA) }
    @AfterTest fun back() = Locale.setDefault(before)

    private fun s(a: String, day: Long, h: Int = 18, done: Boolean = false, part: String? = null) = rules.session(a, week.plusDays(day).atTime(h, 0), 60, part, done = done)
    private fun key(s: PlannedSession) = "${s.start}|${s.activity}"
    private fun at(day: Long, h: Int, m: Int = 0): LocalDateTime = week.plusDays(day).atTime(h, m)
    private fun info(
        now: LocalDateTime, vararg s: PlannedSession, checked: Set<String> = emptySet(), started: String? = null, startedAt: LocalDateTime? = null, pending: LocalDate? = null,
    ) = WidgetInfo.of(rules, WeekPlan(week, s.toList(), emptyList(), emptyList(), emptyList()), checked, started, startedAt, pending, now, ::key)

    @Test fun `오늘 남은 운동이 있으면 다음 운동과 시작`() {
        val run = s("RUN", 2)
        val i = info(at(2, 9), s("GYM", 0, done = true), run, s("SWIM", 2, 20))
        assertEquals(listOf("다음 운동", "러닝", "오늘 18:00 · 60분", "18:00–19:00 · 실외", "운동 시작"), listOf(i.label, i.title, i.detail, i.wideDetail, i.button))
        assertEquals(WidgetAction.START, i.action)
        assertEquals(run, i.session)
        assertEquals(at(2, 19), i.nextChange)
    }

    @Test fun `운동 중이면 시작한 시각, 다시 짠 계획보다 먼저`() {
        val gym = s("GYM", 2, part = "하체")
        val i = info(at(2, 18, 30), gym, started = key(gym), startedAt = at(2, 18, 2), pending = week)
        assertEquals(listOf("운동 중", "헬스 · 하체", "18:02에 시작", "18:02에 시작 · 실내"), listOf(i.label, i.title, i.detail, i.wideDetail))
        assertEquals(WidgetAction.OPEN, i.action)
        // 예전 저장값이라 시작 시각을 못 읽어도 보여줌
        assertEquals("18:00–19:00", info(at(2, 18, 30), gym, started = key(gym)).detail)
    }

    @Test fun `끝났는데 기록이 없으면 기록 확인, 안 함으로 정했으면 넘어감`() {
        val run = s("RUN", 2)
        val i = info(at(2, 19), run)
        assertEquals("기록이 아직 없어요" to WidgetAction.CHECK, i.label to i.action)
        assertEquals(run, i.session)
        assertEquals(at(3, 0), i.nextChange)
        val skipped = info(at(2, 19), run, s("GYM", 3), checked = setOf(key(run)))
        assertEquals("오늘은 여기까지", skipped.title)
        assertEquals("다음 목 18:00 헬스", skipped.detail)
    }

    @Test fun `앞 운동 기록이 없어도 남은 운동이 먼저`() = assertEquals("수영", info(at(2, 19, 30), s("RUN", 2), s("SWIM", 2, 20)).title)

    @Test fun `다 했거나 쉬는 날이면 다음 운동 안내`() {
        assertEquals("오늘 운동 완료!" to "다음 금 18:00 러닝", info(at(2, 20), s("GYM", 2, done = true), s("RUN", 4)).let { it.title to it.detail })
        val rest = info(at(2, 9), s("GYM", 1, done = true))
        assertEquals("오늘은 쉬는 날" to "이번 주 남은 운동이 없어요", rest.title to rest.detail)
        assertNull(rest.session)
    }

    @Test fun `다시 짠 계획은 이번 주 것만`() {
        assertEquals(WidgetAction.REPLAN, info(at(2, 9), s("RUN", 2), pending = week).action)
        assertEquals(WidgetAction.START, info(at(2, 9), s("RUN", 2), pending = week.minusWeeks(1)).action)
    }

    @Test fun `규칙이 없거나 지난주 계획이면 앱 열기`() {
        val old = WeekPlan(week, listOf(s("RUN", 2)), emptyList(), emptyList(), emptyList())
        assertEquals("계획 만들기", WidgetInfo.of(null, null, emptySet(), null, null, null, at(0, 9), ::key).title)
        val i = WidgetInfo.of(rules, old, emptySet(), null, null, null, at(7, 0), ::key)
        assertEquals("새 주 시작!", i.title)
        assertEquals(0, i.need)
    }

    @Test fun `목표는 부위 빼고, 넘친 횟수는 안 셈, 덜 채운 것부터`() {
        val i = info(at(5, 9), s("GYM", 0, done = true), s("GYM", 1, done = true), s("GYM", 3, done = true), s("RUN", 2, done = true))
        assertEquals(listOf("러닝" to 1, "수영" to 0, "헬스" to 3), i.goals.map { it.label to it.have })
        assertEquals(Triple(3, 6, 50), Triple(i.have, i.need, i.percent))
        assertEquals(4, i.done)
    }

    @Test fun `자정을 넘기는 운동은 자정에 다시 그림`() = assertEquals(at(3, 0), info(at(2, 22), s("RUN", 2, 23)).nextChange)

    @Test fun `영어 화면에 한국어가 안 섞임`() {
        Locale.setDefault(Locale.US)
        val gym = s("GYM", 2, part = "하체")
        val all = listOf(
            info(at(2, 9), gym), info(at(2, 18), gym, started = key(gym), startedAt = at(2, 18)), info(at(2, 20), gym), info(at(2, 9), gym, pending = week),
            info(at(1, 9), gym), info(at(2, 20), gym.copy(done = true)), info(at(9, 9), gym), info(at(2, 20), gym, checked = setOf(key(gym))),
            WidgetInfo.of(null, null, emptySet(), null, null, null, at(0, 9), ::key),
        )
        all.flatMap { i -> listOf(i.label, i.title, i.detail, i.wideDetail, i.button) + i.goals.map { it.label } }.forEach { t -> assertTrue(t.none { it in '가'..'힣' }, t) }
    }
}
