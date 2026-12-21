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
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.RecordMatcher
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.def
import app.workoutplanner.planner.listSep
import app.workoutplanner.planner.tr
import app.workoutplanner.weather.WeatherCheckReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 알람 세 종류: ① 운동 30분 전 알림 ② 계획 끝 + 지연 시간 뒤 삼성헬스 기록 확인 (맞추기는 칸마다 조용히, 묻는 알림은 그날 마지막 운동 뒤 하루 한 번, 12/21) ③ 실외 운동 3시간·1시간 전 날씨 확인 (12/14).
 * 정확 알람 권한이 없으면 대략 시각(몇 분 오차)으로.
 */
object Reminders {
    const val CHANNEL = "workout"
    const val EXTRA_KEY = "key"
    const val ACTION_REPLAN = "app.workoutplanner.REPLAN"
    /** 알림을 누르면 '플랜' 탭 (다시 짠 계획 고르기) */
    const val ACTION_SHOW_REPLAN = "app.workoutplanner.SHOW_REPLAN"
    /** 앱을 열어 실제 시각·시간 직접 입력 */
    const val ACTION_MANUAL = "app.workoutplanner.MANUAL"
    private const val ACTION_SKIP = "app.workoutplanner.SKIP"
    private const val EXTRA_TITLE = "title"
    private const val EXTRA_TEXT = "text"
    private const val EXTRA_START = "start"
    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    /** 실외 운동 몇 시간 전에 날씨를 다시 볼지 (12/14 사용자 결정) */
    private val WEATHER_CHECK_HOURS = listOf(3L, 1L)

    /** 운동 확인 알림 번호: 하루에 하나. key = "날짜T시각|운동" 또는 날짜 */
    fun askId(key: String) = key.substringBefore('T').hashCode()

    /** 운동 확인 알림이 물은 칸들 */
    fun keys(extra: String) = extra.split('\n')

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("운동 알림", "Workout reminders"), NotificationManager.IMPORTANCE_HIGH))
    }

    private fun code(s: PlannedSession, kind: Int) =
        (((s.start.toEpochSecond(ZoneOffset.UTC) / 60) % 50_000_000).toInt()) * 4 + kind

    private fun millis(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun set(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (canBeExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** 이전 알람 지우고 계획의 남은 칸마다 다시 걸기. restDay(쉬기로 한 날) 칸은 하나도 안 걺. 건 번호 목록을 돌려줌. */
    fun schedule(ctx: Context, sessions: List<PlannedSession>, rules: Rules, old: Set<Int>, restDay: LocalDate?): Set<Int> {
        val am = ctx.getSystemService(AlarmManager::class.java)
        old.forEach { c ->
            listOf(ReminderReceiver::class.java, CheckReceiver::class.java, WeatherCheckReceiver::class.java).forEach { cls ->
                PendingIntent.getBroadcast(ctx, c, Intent(ctx, cls), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
                    ?.let { am.cancel(it) }
            }
        }
        val now = System.currentTimeMillis()
        val codes = mutableSetOf<Int>()
        val active = sessions.filter { it.date != restDay }
        for (s in active.filter { !it.done }) {
            if (rules.reminderMinutesBefore > 0) {
                val at = millis(s.start.minusMinutes(rules.reminderMinutesBefore.toLong()))
                if (at > now) {
                    val i = Intent(ctx, ReminderReceiver::class.java)
                        .putExtra(EXTRA_START, millis(s.start))
                        .putExtra(EXTRA_TITLE, tr("${s.start.format(HM)} ${Reasons.what(s)} — ${rules.reminderMinutesBefore}분 전", "${Reasons.what(s)} in ${rules.reminderMinutesBefore} min"))
                        .putExtra(EXTRA_TEXT, tr("${s.start.format(HM)}–${s.end.format(HM)} · ${s.minutes}분. 출발 준비하세요", "${s.start.format(HM)}–${s.end.format(HM)} · ${s.minutes} min. Time to get ready"))
                    val c = code(s, 0)
                    set(ctx, at, PendingIntent.getBroadcast(ctx, c, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                    codes += c
                }
            }
            if (rules.def(s.activity).outdoor && rules.weather.used) WEATHER_CHECK_HOURS.forEachIndexed { k, h ->
                val at = millis(s.start.minusHours(h))
                if (at > now) {
                    val c = code(s, 2 + k)
                    set(ctx, at, PendingIntent.getBroadcast(ctx, c, Intent(ctx, WeatherCheckReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                    codes += c
                }
            }
        }
        for (s in RecordMatcher.toCheck(active)) {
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
        val i = Intent(ctx, ReminderReceiver::class.java).putExtra(EXTRA_TITLE, tr("테스트 알림", "Test reminder")).putExtra(EXTRA_TEXT, tr("운동 전에 이렇게 와요", "Your workout reminders will look like this"))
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

    /** "18:00 헬스 기록이 삼성헬스에 없어요…" [직접 입력] [다시 짜기] [넘기기] */
    fun ask(ctx: Context, key: String, question: String) {
        val id = askId(key)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        fun open(a: String) = PendingIntent.getActivity(
            ctx, id, Intent(ctx, MainActivity::class.java).setAction(a).putExtra(EXTRA_KEY, key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), flags,
        )
        val skip = PendingIntent.getBroadcast(ctx, id, Intent(ctx, ActionReceiver::class.java).setAction(ACTION_SKIP).putExtra(EXTRA_KEY, key), flags)
        val n = builder(ctx, tr("운동 확인", "Did you work out?"), question)
            .addAction(0, tr("직접 입력", "Log manually"), open(ACTION_MANUAL))
            .addAction(0, tr("다시 짜기", "Replan"), open(ACTION_REPLAN))
            .addAction(0, tr("넘기기", "Skip"), skip)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    internal fun onAlarm(ctx: Context, intent: Intent) {
        // 알람이 늦게 와서 이미 시작 시각이 지났으면 'n분 전'은 틀린 말 → 안 띄움
        if (System.currentTimeMillis() >= intent.getLongExtra(EXTRA_START, Long.MAX_VALUE)) return
        show(ctx, intent.getStringExtra(EXTRA_TITLE) ?: tr("운동 알림", "Workout reminders"), intent.getStringExtra(EXTRA_TEXT) ?: "", intent.hashCode())
    }

    internal fun onAction(ctx: Context, intent: Intent, done: () -> Unit) {
        val key = intent.getStringExtra(EXTRA_KEY) ?: return done()
        NotificationManagerCompat.from(ctx).cancel(askId(key))
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.action == ACTION_SKIP) PlanOps.lock.withLock { keys(key).forEach { PlanOps.skip(ctx, it) } }
            } finally {
                done()
            }
        }
    }

    /** 계획 끝 + 지연 뒤: 삼성헬스 기록과 맞춰 보고, 했으면 조용히 '함'. 그날 마지막 운동까지 지났는데 안 한 칸이 있으면 한 번에 물어봄 (하루 한 번). */
    internal fun onCheck(ctx: Context, intent: Intent, done: () -> Unit) {
        val key = intent.getStringExtra(EXTRA_KEY) ?: return done()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                PlanOps.lock.withLock {
                    val synced = PlanOps.sync(ctx)
                    val snap = Store(ctx).read()
                    val list = snap.plan?.sessions.orEmpty()
                    val day = LocalDate.parse(key.substringBefore('T'))
                    if (day == snap.restDay || day == snap.askedDay || !canNotify(ctx)) return@withLock
                    val rules = snap.rules ?: DefaultRules.rules
                    // '운동 중'이면 아직 안 끝난 것 → 묻지 않음
                    val missing = RecordMatcher.toAsk(list, day, LocalDateTime.now(), rules) { PlanOps.key(it) in snap.checked }
                        .filter { PlanOps.key(it) != snap.started?.key }
                    if (missing.isEmpty()) return@withLock
                    Store(ctx).writeAskedDay(day)
                    ask(
                        ctx, missing.joinToString("\n") { PlanOps.key(it) },
                        if (synced != null) RecordMatcher.question(missing, list, rules)
                        else tr("${missing.joinToString(listSep) { "${it.start.format(HM)} ${Reasons.what(it)}" }} 했어요? 삼성헬스 기록을 읽을 수 없어서 직접 입력해 주세요.", "${missing.joinToString(listSep) { "${Reasons.what(it)} (${it.start.format(HM)})" }}: can't read Samsung Health. If you did it, log it manually."),
                    )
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

/** 정확한 알람 권한을 켰을 때 오는 알림 (AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED, 안드로이드 12+) */
private const val EXACT_ALLOWED = "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

/** 폰 재부팅하면 알람이 지워짐 → 저장된 계획으로 다시 걸기. 폰 설정에서 정확한 알람을 켰을 때도 정시로 다시 걺 (12/15). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED && intent.action != EXACT_ALLOWED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = Store(context)
                val snap = store.read()
                val plan = snap.plan ?: return@launch
                store.writeAlarms(Reminders.schedule(context, plan.sessions, snap.rules ?: DefaultRules.rules, snap.alarms, snap.restDay))
                app.workoutplanner.weather.WeatherAlarm.schedule(context)
            } finally {
                pending.finish()
            }
        }
    }
}
