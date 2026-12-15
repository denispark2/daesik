package app.workoutplanner.planner

import kotlinx.serialization.builtins.ListSerializer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** 기록 내보내기·가져오기 파일 */
class BackupTest {
    private val week = LocalDate.of(2027, 3, 1)
    private val rules = Rules(
        availability = listOf(DayWindows(DayOfWeek.entries.toList(), listOf(TimeWindow(LocalTime.of(18, 0), LocalTime.of(22, 0))))),
        activities = listOf(ActivityDef("GYM", "헬스", healthTypes = listOf("STRENGTH_TRAINING"), parts = listOf("하체")), ActivityDef("RUN", "러닝", outdoor = true)),
        constraints = listOf(CountRule(Target(group = "헬스"), 2)),
    )
    private val sessions = ListSerializer(PlannedSession.serializer())
    private val plan = planWeek(PlanRequest(rules, week))
    private val done = listOf(rules.session("GYM", week.minusDays(3).atTime(18, 0), 60, part = "하체").copy(done = true))
    private val backup = Backup(
        exportedAt = "2027-03-01T10:00", rules = PlanJson.toJson(rules), plan = PlanJson.toJson(plan),
        history = PlanJson.json.encodeToString(sessions, done), checked = setOf("a"), upgrades = setOf("1210"), adviceSeen = setOf("sleep:x"),
    )

    @Test
    fun `내보낸 파일을 다시 읽으면 규칙·계획·기록이 그대로`() {
        val b = assertNotNull(Backup.read(backup.toJson()))
        assertEquals(backup, b)
        assertEquals(rules, PlanJson.rules(b.rules))
        assertEquals(plan, PlanJson.plan(b.plan!!))
        assertEquals(done, PlanJson.json.decodeFromString(sessions, b.history!!))
    }

    @Test
    fun `메모장이 앞에 붙인 BOM 은 무시`() {
        assertEquals(backup, Backup.read("﻿" + backup.toJson()))
    }

    @Test
    fun `다른 파일이나 깨진 파일은 안 읽음`() {
        assertNull(Backup.read(""))
        assertNull(Backup.read("사진 아님"))
        assertNull(Backup.read("{}"))
        assertNull(Backup.read(backup.copy(app = "other").toJson()))
        assertNull(Backup.read(backup.copy(version = Backup.VERSION + 1).toJson()))
        assertNull(Backup.read(backup.copy(rules = "{").toJson()))
        assertNull(Backup.read(backup.copy(plan = "{").toJson()))
        assertNull(Backup.read(backup.copy(history = "[{}]").toJson()))
        assertNull(Backup.read(backup.toJson().dropLast(20)))
    }
}
