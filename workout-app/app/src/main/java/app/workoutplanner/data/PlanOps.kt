package app.workoutplanner.data

import android.content.Context
import app.workoutplanner.planner.Activity
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.reminder.Reminders

/** 화면 밖(알림 버튼·자동 확인)에서 저장된 계획을 고칠 때 쓰는 작업. 앱을 열면 WorkoutModel.reload() 로 다시 읽음. */
object PlanOps {
    fun key(s: PlannedSession) = "${s.start}|${s.activity.name}"

    /** 그 칸을 '함'으로. actual 이 있으면 다른 종목으로 바꿔서 한 것. */
    suspend fun markDone(ctx: Context, key: String, actual: Activity? = null) {
        val store = Store(ctx)
        val snap = store.read()
        val plan = snap.plan ?: return
        val sessions = plan.sessions.map {
            if (key(it) == key) it.copy(done = true, activity = actual ?: it.activity, leg = if (actual == null) it.leg else false) else it
        }
        val next = plan.copy(sessions = sessions)
        store.writePlan(next)
        store.addChecked(key)
        val rules = snap.rules ?: DefaultRules.rules
        store.writeAlarms(Reminders.schedule(ctx, next.sessions, rules, snap.alarms))
    }

    suspend fun skip(ctx: Context, key: String) = Store(ctx).addChecked(key)
}
