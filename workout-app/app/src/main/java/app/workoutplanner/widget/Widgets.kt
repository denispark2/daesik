package app.workoutplanner.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import app.workoutplanner.data.PlanOps
import app.workoutplanner.data.Store
import app.workoutplanner.planner.WidgetInfo
import app.workoutplanner.reminder.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 홈 화면 위젯 (12/16). 무엇을 보여줄지는 WidgetInfo(계획 모듈), 모양은 WidgetViews.
 * 새로 그리는 때: 계획·기록·시작 표시를 저장할 때(Store), 오늘 운동이 끝날 때와 자정(알람), 앱을 닫을 때, 폰이 부를 때(3시간마다·재부팅·업데이트).
 */
object Widgets {
    /** 위젯 버튼 → 앱을 열면서 시작 / 기록 확인 (Reminders.EXTRA_KEY = 칸 열쇠) */
    const val ACTION_START = "app.workoutplanner.WIDGET_START"
    const val ACTION_CHECK = "app.workoutplanner.WIDGET_CHECK"

    /** 동시에 여러 곳에서 불러도 마지막에 그린 것이 마지막 저장값이 되게 */
    private val lock = Mutex()

    private fun ids(ctx: Context, cls: Class<*>) = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, cls))

    /** 놓인 위젯을 모두 다시 그림. 위젯이 없으면 아무것도 안 함. 여기서 실패해도 저장은 그대로 */
    suspend fun refresh(ctx: Context): Unit = lock.withLock {
        try {
            val small = ids(ctx, SmallWidget::class.java)
            val wide = ids(ctx, WideWidget::class.java)
            if (small.isEmpty() && wide.isEmpty()) return@withLock
            val s = Store(ctx).read()
            val info = WidgetInfo.of(s.rules, s.plan, s.checked, s.started?.key, s.started?.time, s.pending?.proposed?.weekStart, LocalDateTime.now(), PlanOps::key)
            val m = AppWidgetManager.getInstance(ctx)
            small.forEach { m.updateAppWidget(it, WidgetViews.build(ctx, info, wide = false, m.getAppWidgetOptions(it))) }
            wide.forEach { m.updateAppWidget(it, WidgetViews.build(ctx, info, wide = true, m.getAppWidgetOptions(it))) }
            scheduleNext(ctx, info.nextChange)
        } catch (e: RuntimeException) {
            Log.w("Widgets", "refresh failed", e)
        }
    }

    fun refreshLater(ctx: Context, done: () -> Unit = {}) {
        val app = ctx.applicationContext
        CoroutineScope(Dispatchers.IO).launch { try { refresh(app) } finally { done() } }
    }

    /** 폰을 깨우지 않는 알람. 정확한 알람이 꺼져 있으면 10분쯤 늦을 수 있음 */
    private fun scheduleNext(ctx: Context, at: LocalDateTime) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, WidgetAlarm::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val ms = at.plusSeconds(1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (Reminders.canBeExact(ctx)) am.setExact(AlarmManager.RTC, ms, pi) else am.setWindow(AlarmManager.RTC, ms, 10 * 60_000L, pi)
    }
}

/** 놓았을 때·크기를 바꿨을 때·폰이 부를 때 다시 그림 */
abstract class PlanWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = redraw(context)
    private fun redraw(ctx: Context) {
        val p: PendingResult? = goAsync()
        Widgets.refreshLater(ctx) { p?.finish() }
    }
}

/** 2×2: 다음 운동 + 이번 주 횟수 */
class SmallWidget : PlanWidget()

/** 4×2: 다음 운동 + [운동 시작] + 이번 주 목표 */
class WideWidget : PlanWidget()

class WidgetAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val p: PendingResult? = goAsync()
        Widgets.refreshLater(context) { p?.finish() }
    }
}
