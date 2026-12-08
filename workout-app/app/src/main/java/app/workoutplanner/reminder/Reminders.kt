package app.workoutplanner.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.workoutplanner.MainActivity
import app.workoutplanner.data.DefaultRules
import app.workoutplanner.data.PlanOps
import app.workoutplanner.data.Store
import app.workoutplanner.health.HealthRecords
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.RecordMatcher
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Verdict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 알람 두 종류: ① 운동 N분 전 알림 ② 계획 끝 + 지연 시간 뒤 워치 기록 확인.
 * 정확 알람 권한이 없으면 대략 시각(몇 분 오차)으로.
 */
object Reminders {
    const val CHANNEL = "workout"
    const val EXTRA_KEY = "key"
    const val EXTRA_ACTUAL = "actual"
    const val ACTION_REPLAN = "app.workoutplanner.REPLAN"
    /** 알림을 누르면 '플랜' 탭 (다시 짠 계획 고르기) */
    const val ACTION_SHOW_REPLAN = "app.workoutplanner.SHOW_REPLAN"
    private const val ACTION_DONE = "app.workoutplanner.DONE"
    private const val ACTION_SKIP = "app.workoutplanner.SKIP"
    private const val EXTRA_TITLE = "title"
    private const val EXTRA_TEXT = "text"
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "운동 알림", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun code(s: PlannedSession, kind: Int) =
        (((s.start.toEpochSecond(ZoneOffset.UTC) / 60) % 50_000_000).toInt()) * 2 + kind

    private fun millis(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun set(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (canBeExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** 이전 알람 지우고 계획의 남은 칸마다 다시 걸기. 건 번호 목록을 돌려줌. */
    fun schedule(ctx: Context, sessions: List<PlannedSession>, rules: Rules, old: Set<Int>): Set<Int> {
        val am = ctx.getSystemService(AlarmManager::class.java)
        old.forEach { c ->
            listOf(ReminderReceiver::class.java, CheckReceiver::class.java).forEach { cls ->
                PendingIntent.getBroadcast(ctx, c, Intent(ctx, cls), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
                    ?.let { am.cancel(it) }
            }
        }
        val now = System.currentTimeMillis()
        val codes = mutableSetOf<Int>()
        for (s in sessions.filter { !it.done }) {
            if (rules.reminderMinutesBefore > 0) {
                val at = millis(s.start.minusMinutes(rules.reminderMinutesBefore.toLong()))
                if (at > now) {
                    val i = Intent(ctx, ReminderReceiver::class.java)
                        .putExtra(EXTRA_TITLE, "${s.start.format(HM)} ${Reasons.what(s)} — ${rules.reminderMinutesBefore}분 전")
                        .putExtra(EXTRA_TEXT, "준비 포함 ${s.minutes}분 (기록 ${s.minutes - rules.recordPaddingMinutes}분까지). 출발 준비하세요")
                    val c = code(s, 0)
                    set(ctx, at, PendingIntent.getBroadcast(ctx, c, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                    codes += c
                }
            }
            val due = millis(RecordMatcher.dueAt(s, rules))
            if (due > now) {
                val i = Intent(ctx, CheckReceiver::class.java).putExtra(EXTRA_KEY, PlanOps.key(s))
                val c = code(s, 1)
                set(ctx, due, PendingIntent.getBroadcast(ctx, c, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                codes += c
            }
        }
        return codes
    }

    /** 확인용: 10초 뒤 알림 */
    fun test(ctx: Context) {
        val i = Intent(ctx, ReminderReceiver::class.java).putExtra(EXTRA_TITLE, "테스트 알림").putExtra(EXTRA_TEXT, "운동 전에 이렇게 와요")
        val pi = PendingIntent.getBroadcast(ctx, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        ctx.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 10_000, pi)
    }

    /** 폰에서 이 앱 알림이 켜져 있는지 (권한 + '운동 알림' 채널) */
    fun canNotify(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val channel = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled() && channel?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** 정한 시각에 딱 맞춰 울릴 수 있는지. 안드로이드 14부터는 폰 설정에서 따로 켜야 함 */
    fun canBeExact(ctx: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun builder(ctx: Context, title: String, text: String, action: String? = null): NotificationCompat.Builder {
        ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, if (action == null) 0 else 3, Intent(ctx, MainActivity::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
    }

    fun show(ctx: Context, title: String, text: String, id: Int, action: String? = null) {
        if (!canNotify(ctx)) return
        NotificationManagerCompat.from(ctx).notify(id, builder(ctx, title, text, action).build())
    }

    /** "18:00 헬스 기록이 없어요. 계획을 다시 짤까요?" [다시 짜기] [했어요 (워치 안 참)] [이번 건 넘기기] */
    fun ask(ctx: Context, key: String, question: String, actual: String?) {
        if (!canNotify(ctx)) return
        val id = key.hashCode()
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val replan = PendingIntent.getActivity(
            ctx, id, Intent(ctx, MainActivity::class.java).setAction(ACTION_REPLAN).putExtra(EXTRA_KEY, key).putExtra(EXTRA_ACTUAL, actual)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), flags,
        )
        fun action(a: String) = PendingIntent.getBroadcast(ctx, id, Intent(ctx, ActionReceiver::class.java).setAction(a).putExtra(EXTRA_KEY, key), flags)
        val n = builder(ctx, "운동 확인", question)
            .addAction(0, "다시 짜기", replan)
            .addAction(0, "했어요 (워치 안 참)", action(ACTION_DONE))
            .addAction(0, "이번 건 넘기기", action(ACTION_SKIP))
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    internal fun onAlarm(ctx: Context, intent: Intent) {
        show(ctx, intent.getStringExtra(EXTRA_TITLE) ?: "운동 알림", intent.getStringExtra(EXTRA_TEXT) ?: "", intent.hashCode())
    }

    internal fun onAction(ctx: Context, intent: Intent, done: () -> Unit) {
        val key = intent.getStringExtra(EXTRA_KEY) ?: return done()
        NotificationManagerCompat.from(ctx).cancel(key.hashCode())
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_DONE -> PlanOps.markDone(ctx, key)
                    ACTION_SKIP -> PlanOps.skip(ctx, key)
                }
            } finally {
                done()
            }
        }
    }

    /** 계획 끝 + 지연 뒤: 워치 기록과 맞춰 보고, 했으면 조용히 '함', 아니면 물어봄. */
    internal fun onCheck(ctx: Context, intent: Intent, done: () -> Unit) {
        val key = intent.getStringExtra(EXTRA_KEY) ?: return done()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snap = Store(ctx).read()
                val s = snap.plan?.sessions?.firstOrNull { PlanOps.key(it) == key } ?: return@launch
                if (s.done || key in snap.checked) return@launch
                val rules = snap.rules ?: DefaultRules.rules
                val records = runCatching { HealthRecords.read(ctx, s.start.minusHours(2), s.end.plusHours(2), rules) }.getOrNull()
                if (records == null) {
                    // 권한 없음·Health Connect 없음 → 기록을 볼 수 없으니 직접 물음
                    ask(ctx, key, "${s.start.format(HM)} ${Reasons.what(s)} 했어요? (워치 기록을 확인할 수 없어요)", null)
                    return@launch
                }
                val v = RecordMatcher.check(listOf(s), records, LocalDateTime.now(), rules).firstOrNull() ?: return@launch
                when (v.verdict) {
                    Verdict.DONE -> PlanOps.markDone(ctx, key, fromWatch = true)
                    else -> ask(ctx, key, v.question ?: return@launch, v.record?.activity)
                }
            } finally {
                done()
            }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Reminders.onAlarm(context, intent)
}

class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val p = goAsync()
        Reminders.onCheck(context, intent) { p.finish() }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val p = goAsync()
        Reminders.onAction(context, intent) { p.finish() }
    }
}

/** 폰 재부팅하면 알람이 지워짐 → 저장된 계획으로 다시 걸기. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = Store(context)
                val snap = store.read()
                val plan = snap.plan ?: return@launch
                store.writeAlarms(Reminders.schedule(context, plan.sessions, snap.rules ?: DefaultRules.rules, emptySet()))
                app.workoutplanner.weather.WeatherAlarm.schedule(context)
            } finally {
                pending.finish()
            }
        }
    }
}
