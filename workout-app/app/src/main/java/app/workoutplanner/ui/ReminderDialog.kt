package app.workoutplanner.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.tr
import app.workoutplanner.reminder.Reminders
import java.time.LocalDateTime

/**
 * 오늘 화면의 종: 운동 30분 전 알림 켜고 끄기 (시간은 고정, 12/08 사용자 결정). 바로 저장하고 알림을 다시 걺.
 * 폰에서 알림이나 정확한 알람이 꺼져 있으면 여기서 폰 설정으로 보냄 — 안 켜면 안 오거나 늦게 옴.
 */
@Composable
internal fun ReminderDialog(model: WorkoutModel, now: LocalDateTime, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val before = model.rules.reminderMinutesBefore
    var allowed by remember { mutableStateOf(Reminders.canNotify(ctx)) }
    var exact by remember { mutableStateOf(Reminders.canBeExact(ctx)) }
    var tested by remember { mutableStateOf(false) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allowed = Reminders.canNotify(ctx)
        exact = Reminders.canBeExact(ctx)
        model.setReminder(model.rules.reminderMinutesBefore > 0) // 정확한 알람을 켰으면 그걸로 다시 걺
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = C.card,
        title = { DialogTitle(tr("운동 전 알림", "Workout reminders")) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("운동 시작 30분 전에 알려주기", "Remind me 30 min before"), fontSize = 14.sp, color = C.ink, modifier = Modifier.weight(1f))
                    OnOff(before > 0, tr("운동 시작 30분 전에 알려주기", "Remind me 30 min before")) { model.setReminder(it) }
                }
                if (before > 0) {
                    val next = model.plan?.sessions.orEmpty().firstOrNull { !it.done && it.date != model.restDay && it.start.minusMinutes(before.toLong()) > now }
                    if (allowed) Hint(
                        next?.let { s ->
                            val at = s.start.minusMinutes(before.toLong())
                            tr("다음 알림: ${dayLabel(at.toLocalDate())}요일 ${at.format(HM)} (${s.start.format(HM)} ${nameOf(s)})", "Next reminder: ${dayLabel(at.toLocalDate())} ${at.format(HM)} (${nameOf(s)} at ${s.start.format(HM)})")
                        } ?: tr("이번 주에 남은 알림이 없어요", "No more reminders this week"),
                    )
                    if (!allowed) {
                        Why(tr("폰에서 이 앱의 알림이 꺼져 있어서 지금은 안 와요.", "Notifications are turned off for this app, so you won't get reminders."))
                        Pill(tr("폰 설정에서 알림 켜기", "Open notification settings"), { settings.launch(appNotifications(ctx)) })
                    } else {
                        if (!exact) {
                            Why(tr("폰의 '알람 및 리마인더'가 꺼져 있어서 알림이 제시간보다 늦을 수 있어요.", "Reminders may be late because 'Alarms & reminders' is turned off."))
                            Pill(tr("정확한 시각에 받기", "Allow on-time reminders"), { settings.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))) })
                        }
                        Pill(if (tested) tr("10초쯤 뒤에 와요", "Arriving in about 10 seconds") else tr("시험 알림 받아 보기", "Send test reminder"), { Reminders.test(ctx); tested = true }, ghost = true)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(tr("닫기", "Close")) } },
    )
}

private fun appNotifications(ctx: Context) =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
