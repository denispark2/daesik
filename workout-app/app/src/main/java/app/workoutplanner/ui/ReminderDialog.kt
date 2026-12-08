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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.reminder.Reminders
import java.time.LocalDateTime

/**
 * 오늘 화면의 종: 운동 전 알림 켜고 끄기 + 몇 분 전 (기본 30분). 고르면 바로 저장하고 알림을 다시 걺.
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
        model.setReminder(model.rules.reminderMinutesBefore) // 정확한 알람을 켰으면 그걸로 다시 걺
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = C.card,
        title = { Text("운동 전 알림", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("운동 시작 전에 알려주기", fontSize = 14.sp, color = C.ink, modifier = Modifier.weight(1f))
                    OnOff(before > 0, "운동 시작 전에 알려주기") { model.setReminder(if (it) 30 else 0) }
                }
                if (before > 0) {
                    EvenChips((listOf(10, 30, 60) + before).distinct().sorted(), { it == before }, { "${it}분 전" }) { model.setReminder(it) }
                    val next = model.plan?.sessions.orEmpty().firstOrNull { !it.done && it.start.minusMinutes(before.toLong()) > now }
                    if (allowed) Hint(
                        next?.let { s ->
                            val at = s.start.minusMinutes(before.toLong())
                            "다음 알림: ${dayLabel(at.toLocalDate())}요일 ${at.format(HM)} (${s.start.format(HM)} ${nameOf(s)})"
                        } ?: "이번 주에 남은 알림이 없어요",
                    )
                    if (!allowed) {
                        Why("폰에서 이 앱의 알림이 꺼져 있어서 지금은 안 와요.")
                        Pill("폰 설정에서 알림 켜기", { settings.launch(appNotifications(ctx)) })
                    } else {
                        if (!exact) {
                            Why("폰의 '알람 및 리마인더'가 꺼져 있어서 알림이 제시간보다 늦을 수 있어요.")
                            Pill("정확한 시각에 받기", { settings.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))) })
                        }
                        Pill(if (tested) "10초쯤 뒤에 와요" else "시험 알림 받아 보기", { Reminders.test(ctx); tested = true }, ghost = true)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("닫기") } },
    )
}

private fun appNotifications(ctx: Context) =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
