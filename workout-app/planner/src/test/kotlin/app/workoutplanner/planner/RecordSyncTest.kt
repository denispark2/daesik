package app.workoutplanner.planner

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 삼성헬스 기록 연동: 추가·시간 수정·삭제가 모두 앱 기록에 그대로 */
class RecordSyncTest {
    private val week = LocalDate.of(2027, 3, 1) // 월요일
    private val rules = Rules(
        availability = listOf(DayWindows(java.time.DayOfWeek.entries.toList(), listOf(TimeWindow(LocalTime.of(18, 0), LocalTime.of(22, 0))))),
        activities = listOf(
            ActivityDef("GYM", "헬스", healthTypes = listOf("STRENGTH_TRAINING"), parts = listOf("하체")),
            ActivityDef("RUN", "러닝", outdoor = true, healthTypes = listOf("RUNNING")),
            ActivityDef("custom_1", "줄넘기", minutes = 20),
        ),
        constraints = listOf(CountRule(Target(group = "헬스"), 1), CountRule(Target(group = "러닝"), 1)),
    )
    private fun at(day: Long, h: Int, m: Int = 0): LocalDateTime = week.plusDays(day).atTime(h, m)
    private fun rec(id: String, a: String?, from: LocalDateTime, min: Long) = WorkoutRecord(id, a, from, from.plusMinutes(min))
    private val leg = rules.session("GYM", at(0, 18), 60, part = "하체")
    private val run = rules.session("RUN", at(1, 18), 60)
    private val plan = listOf(leg, run)
    private fun sync(s: List<PlannedSession>, vararg r: WorkoutRecord) = RecordMatcher.sync(s, r.toList(), week, rules)

    @Test
    fun `워치 운동 종류를 기록에 남김, 나눠 한 기록은 가장 오래 한 종류`() {
        // 계획 칸에 맞춘 기록
        val gym = sync(plan, WorkoutRecord("a", "GYM", at(0, 18), at(0, 18, 40), "WEIGHTLIFTING"), WorkoutRecord("b", "GYM", at(0, 18, 45), at(0, 18, 55), "STRENGTH_TRAINING"))
        assertEquals("WEIGHTLIFTING", gym.single { it.done }.record?.type)
        // 계획에 없던 운동
        val extra = sync(plan, WorkoutRecord("c", "RUN", at(3, 7), at(3, 7, 30), "RUNNING_TREADMILL")).single { it.done }
        assertNull(extra.record?.slot)
        assertEquals("RUNNING_TREADMILL", extra.record?.type)
        // 종류 없는 예전 기록은 null
        assertNull(sync(plan, rec("d", "GYM", at(0, 18), 50)).single { it.done }.record?.type)
    }

    @Test
    fun `같은 날 같은 운동이면 시각이 달라도 완료, 실제 시작과 시간으로 기록`() {
        val out = sync(plan, rec("a", "GYM", at(0, 20, 12), 47))
        val s = out.single { it.done }
        assertEquals(at(0, 20, 12), s.start)
        assertEquals(47, s.shownMinutes)
        assertEquals("하체", s.part)
        assertTrue(s.fromHealth && s.record?.slot == leg)
        assertEquals(47 + rules.recordPaddingMinutes, s.minutes)
        assertTrue(run in out)
    }

    @Test
    fun `여러 번 맞춰도 같고, 삼성헬스에서 고치면 따라 바뀜`() {
        val once = sync(plan, rec("a", "GYM", at(0, 18, 5), 50))
        assertEquals(once, sync(once, rec("a", "GYM", at(0, 18, 5), 50)))
        assertEquals(30, sync(once, rec("a", "GYM", at(0, 18, 5), 30)).single { it.done }.shownMinutes)
    }

    @Test
    fun `삼성헬스에서 지우면 계획 칸으로 돌아가고, 계획에 없던 운동은 없어짐`() {
        val a = rec("a", "GYM", at(0, 18, 5), 50)
        val extra = rec("b", "RUN", at(3, 7), 30)
        val both = sync(plan, a, extra)
        assertEquals(3, both.size)
        assertNull(both.single { it.date == week.plusDays(3) }.record?.slot)
        assertEquals(plan, sync(both))
        assertEquals(listOf("GYM"), sync(both, a).filter { it.done }.map { it.activity })
    }

    @Test
    fun `직접 입력한 기록은 삼성헬스 기록이 없어도 남고, 같은 시간 기록이 오면 한 번만 셈`() {
        val manual = plan.map { if (it == run) RecordMatcher.done(run, at(1, 18, 10), 40, rules) else it }
        assertEquals(manual, sync(manual))
        val linked = sync(manual, rec("r", "RUN", at(1, 18, 14), 36))
        assertEquals(1, linked.count { it.done })
        assertEquals(36, linked.single { it.done }.shownMinutes)
        assertEquals(plan, sync(linked)) // 나중에 삼성헬스에서 지우면 취소
        assertEquals(run, RecordMatcher.undone(manual.single { it.done }))
        // 시간만 고쳐도 원래 칸을 기억
        assertEquals(run, RecordMatcher.undone(RecordMatcher.done(manual.single { it.done }, at(1, 19), 20, rules)))
    }

    @Test
    fun `헬스 종목을 나눠 기록해도 한 번, 시간은 더함, 걷기는 무시`() {
        val out = sync(plan, rec("a", "GYM", at(0, 18), 15), rec("b", "GYM", at(0, 18, 20), 20), rec("c", "GYM", at(0, 18, 30), 5), rec("w", null, at(0, 12), 30))
        val s = out.single { it.done }
        assertEquals(35, s.shownMinutes)
        assertEquals(listOf("a", "b", "c"), s.record?.healthIds)
        assertEquals(2, out.size)
    }

    @Test
    fun `다시 짜도 기록 번호를 잃지 않아서 나중에 지운 것도 반영됨`() {
        val s = sync(plan, rec("a", "GYM", at(0, 18, 5), 50)).single { it.done }
        val p = planWeek(PlanRequest(rules, week, done = listOf(DoneRecord(s.activity, s.start, 50, s.part, s.record)), replanFrom = at(2, 0)))
        assertEquals(s, p.sessions.single { it.done })
        val saved = PlanJson.plan(PlanJson.toJson(p))
        assertEquals(p, saved)
        assertTrue(sync(saved.sessions).none { it.done })
        val cleared = withSessions(rules, saved, sync(saved.sessions).filter { it.activity == "RUN" })
        assertTrue(cleared.checks.first { it.rule.startsWith("헬스") }.status != CheckStatus.OK)
    }

    @Test
    fun `운동을 목록에서 빼도 이미 연동한 기록은 남고, 삼성헬스에서 지우면 없어짐`() {
        val both = sync(plan, rec("b", "RUN", at(3, 7), 30))
        val less = rules.removeActivity("RUN")
        val kept = RecordMatcher.sync(both, listOf(rec("b", null, at(3, 7), 30)), week, less)
        assertEquals("러닝", kept.single { it.done }.name)
        assertTrue(RecordMatcher.sync(kept, emptyList(), week, less).none { it.done })
    }

    @Test
    fun `직접 추가한 운동은 기록 제목이 이름과 같으면 그 운동`() {
        assertEquals("custom_1", rules.activityForRecord("OTHER_WORKOUT", " 줄넘기 "))
        assertEquals("RUN", rules.activityForRecord("RUNNING", "저녁 달리기"))
        assertNull(rules.activityForRecord(null, null))
    }

    @Test
    fun `종류로 못 찾은 기구 운동·기타 운동 기록은 헬스로, 걷기는 무시`() {
        assertEquals("GYM", rules.activityForRecord("OTHER_WORKOUT", null))
        assertEquals("GYM", rules.activityForRecord("WEIGHTLIFTING", null))
        assertEquals("GYM", rules.activityForRecord("TYPE_999", "기구 운동"))
        assertEquals("GYM", rules.activityForRecord(null, "Weight machine"))
        assertEquals("RUN", rules.activityForRecord("RUNNING", null))
        assertEquals("custom_1", rules.activityForRecord("OTHER_WORKOUT", "줄넘기"))
        assertNull(rules.activityForRecord("WALKING", null))
        assertNull(rules.activityForRecord("TYPE_999", null))
    }

    @Test
    fun `계획은 러닝인데 기구 운동을 했으면 헬스가 계획에 없던 운동으로 들어오고 러닝은 안 한 채로`() {
        val gym = WorkoutRecord("g", rules.activityForRecord("OTHER_WORKOUT", null), at(1, 19), at(1, 20), "OTHER_WORKOUT")
        val out = sync(plan, gym)
        assertTrue(out.any { it.done && it.activity == "GYM" && it.start == at(1, 19) })
        assertTrue(out.any { !it.done && it.activity == "RUN" })
    }

    @Test
    fun `계획 대신 그날 다른 운동을 하면 시간이 지난 계획 칸을 대신 함 (그날 횟수 인정)`() {
        val r = rec("s", "custom_1", at(0, 7), 20)
        val out = RecordMatcher.sync(plan, listOf(r), week, rules, now = at(0, 20))
        assertTrue(out.none { it.activity == "GYM" })
        val s = out.single { it.done }
        assertEquals("custom_1", s.activity)
        assertEquals("줄넘기", s.name)
        assertEquals(leg, s.insteadOf)
        assertEquals(null, s.part)
        // 다른 날 칸(화 러닝)은 그대로
        assertTrue(run in out)
        // 다시 맞춰도 같음, 기록을 지우면 계획 칸으로 돌아옴
        assertEquals(out, RecordMatcher.sync(out, listOf(r), week, rules, now = at(0, 21)))
        assertEquals(plan, RecordMatcher.sync(out, emptyList(), week, rules, now = at(0, 21)))
    }

    @Test
    fun `계획 시간이 아직 안 지났거나 같은 운동 기록이 있으면 대신하지 않음`() {
        val r = rec("s", "custom_1", at(0, 7), 20)
        val early = RecordMatcher.sync(plan, listOf(r), week, rules, now = at(0, 12))
        assertTrue(leg in early && early.single { it.done }.insteadOf == null)
        assertTrue(sync(plan, r).single { it.done }.insteadOf == null)
        // 같은 날 헬스 기록도 있으면 헬스가 계획 칸, 줄넘기는 계획에 없던 운동
        val both = RecordMatcher.sync(plan, listOf(r, rec("g", "GYM", at(0, 20), 50)), week, rules, now = at(0, 22))
        assertEquals(listOf("custom_1", "GYM"), both.filter { it.done }.map { it.activity })
        assertTrue(both.all { it.insteadOf == null })
    }

    @Test
    fun `실제 기록은 운동 사이 간격이 짧아도 모두 한 것으로 세고 '못 지킴'이 아님`() {
        // 헬스 17:00~18:00, 러닝 18:20 (20분 뒤), 헬스 19:00 (같은 묶음이라도 30분 넘게 떨어지면 따로)
        val s = sync(plan, rec("a", "GYM", at(0, 17), 60), rec("b", "RUN", at(0, 18, 20), 30), rec("c", "GYM", at(0, 19), 40))
        assertEquals(3, s.count { it.done }, s.toString())
        val p = planWeek(PlanRequest(rules, week, done = s.filter { it.done }.map { DoneRecord(it.activity, it.start, it.shownMinutes, it.part, it.record) }, replanFrom = at(1, 0)))
        assertEquals(3, p.sessions.count { it.done })
        val gap = p.checks.first { it.rule.startsWith("운동 사이") }
        assertTrue(gap.status != CheckStatus.VIOLATED, gap.toString())
        val max = p.checks.first { it.rule.startsWith("하루 최대") }
        assertTrue(max.status != CheckStatus.VIOLATED, "하루 3개 기록도 그대로: $max")
    }
}
