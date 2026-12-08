package app.workoutplanner.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.health.connect.client.PermissionController
import app.workoutplanner.R
import app.workoutplanner.data.ManualEntry
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.health.HealthRecords
import app.workoutplanner.health.HealthRecords.Link
import app.workoutplanner.planner.ActivityDef
import app.workoutplanner.planner.PlannedSession
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 삼성헬스 연결 상태 + 허용하기 버튼 (첫 질문·기록 탭 같이 씀) */
@Composable
internal fun HealthLink(model: WorkoutModel) {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { model.syncNow() }
    val link = model.health
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(C.okSoft).padding(10.dp)) { Glyph(R.drawable.ic_sync) }
            Column(Modifier.weight(1f)) {
                Text("삼성헬스", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.ink)
                Text(model.syncedAt?.let { "${it.format(HM)}에 맞췄어요" } ?: "Health Connect", fontSize = 11.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp))
            }
            Text(
                when (link) {
                    null -> "확인 중"
                    Link.NO_APP -> "앱 설치 필요"
                    Link.OFF -> "연결 안 됨"
                    Link.PARTIAL, Link.ON -> "연결됨"
                },
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (link == Link.ON || link == Link.PARTIAL) C.ok else C.warn,
            )
        }
        when (link) {
            Link.OFF -> Pill("삼성헬스 기록 연결하기", { ask.launch(HealthRecords.permissions(ctx)) }, modifier = Modifier)
            Link.PARTIAL -> {
                Text("지금은 앱을 열 때만 기록을 가져와요. 운동이 끝나면 자동으로 확인하려면 '백그라운드 액세스'도 허용해 주세요.", fontSize = 12.sp, color = C.sub)
                Pill("자동 확인 허용하기", { ask.launch(HealthRecords.permissions(ctx)) }, ghost = true, modifier = Modifier)
            }
            else -> Unit
        }
        Text("삼성헬스 앱의 설정 → 헬스 커넥트에서 '운동'도 켜져 있어야 기록이 넘어와요.", fontSize = 12.sp, color = C.sub)
    }
}

/** 삼성헬스 기록이 없을 때: 실제로 한 시각과 시간을 직접 입력 (칸이 없으면 운동·날짜도 고름) */
@Composable
internal fun ManualDialog(model: WorkoutModel, entry: ManualEntry) {
    val s = entry.session
    val now = remember { LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES) }
    val acts = model.rules.activities
    var act by remember { mutableStateOf<ActivityDef?>(null) }
    var part by remember { mutableStateOf<String?>(null) }
    // 아직 시작 전인 칸이면 방금 끝낸 것으로 채워 둠
    val first = when {
        s == null -> now.minusMinutes(60)
        s.done || s.end <= now -> s.start
        else -> now.minusMinutes(s.minutes.toLong())
    }
    val week = model.plan?.weekStart ?: now.toLocalDate()
    var date by remember { mutableStateOf(s?.date ?: maxOf(first.toLocalDate(), week)) }
    var hour by remember { mutableStateOf("${first.hour}") }
    var minute by remember { mutableStateOf("%02d".format(first.minute)) }
    var minutes by remember { mutableStateOf("${s?.shownMinutes ?: 60}") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { model.manual = null },
        modifier = Modifier.imePadding(),
        properties = KeyboardDialog,
        containerColor = C.card,
        title = { Text(if (s == null) "운동 직접 기록" else "${nameOf(s)} 직접 입력", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Column(Modifier.weight(1f, fill = false).heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    if (s == null) {
                        Ask("운동")
                        Chips(acts, act, { it?.name.orEmpty() }) { act = it; part = null }
                        act?.parts?.takeIf { it.isNotEmpty() }?.let { p -> Chips(listOf<String?>(null) + p, part, { it ?: "부위 없음" }) { part = it } }
                        Ask("날짜")
                        Chips((0..ChronoUnit.DAYS.between(week, now.toLocalDate())).map { week.plusDays(it) }, date, { "${dayLabel(it)} ${it.dayOfMonth}일" }) { date = it }
                    }
                    Ask("시작 시각")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MinutesField(hour, "시 (0~23)", Modifier.weight(1f), 2) { hour = it }
                        MinutesField(minute, "분", Modifier.weight(1f), 2) { minute = it }
                    }
                    MinutesField(minutes, "운동한 시간 (분)") { minutes = it }
                    Hint("나중에 같은 시간의 삼성헬스 기록이 들어오면 그 기록으로 바뀌고, 한 번만 세요")
                }
                err?.let { Text(it, color = C.miss, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton({
                val h = hour.toIntOrNull()?.takeIf { it in 0..23 }
                val min = minute.toIntOrNull()?.takeIf { it in 0..59 }
                val start = if (h == null || min == null) null else date.atTime(LocalTime.of(h, min))
                val m = minutes.toIntOrNull() ?: 0
                val a = s?.activity ?: act?.id
                when {
                    a == null -> err = if (acts.isEmpty()) "먼저 '내 설정'에서 운동을 추가해 주세요" else "어떤 운동인지 골라 주세요"
                    start == null -> err = "시작 시각을 0~23시, 0~59분으로 적어 주세요"
                    m !in 1..MAX_MINUTES -> err = "운동한 시간은 1~${MAX_MINUTES}분으로 적어 주세요"
                    start.plusMinutes(m.toLong()) > LocalDateTime.now().plusMinutes(1) -> err = "아직 안 끝난 시각이에요. 시작 시각이나 시간을 확인해 주세요"
                    else -> model.saveManual(s, a, part, start, m)
                }
            }) { Text("저장") }
        },
        dismissButton = { TextButton({ model.manual = null }) { Text("닫기") } },
    )
}

internal const val MAX_MINUTES = 600

/** 글자를 입력하는 창: 키보드가 떠도 버튼이 가려지지 않게 (Modifier.imePadding 과 같이 씀) */
internal val KeyboardDialog = DialogProperties(decorFitsSystemWindows = false)

/** 분을 숫자로 직접 입력 */
@Composable
internal fun MinutesField(value: String, label: String, modifier: Modifier = Modifier.fillMaxWidth(), digits: Int = 3, onChange: (String) -> Unit) = OutlinedTextField(
    value, { t -> onChange(t.filter(Char::isDigit).take(digits)) }, label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = modifier.padding(top = 8.dp),
)

/** 한 운동 아래: 어디서 온 기록인지 + 고치기·취소 (직접 입력한 것만) */
@Composable
internal fun DoneActions(model: WorkoutModel, s: PlannedSession, modifier: Modifier = Modifier) {
    var sure by remember(s) { mutableStateOf(false) }
    if (s.fromHealth) {
        Text("삼성헬스 기록 · 삼성헬스에서 지우면 같이 취소돼요", fontSize = 12.sp, color = C.sub, modifier = modifier.padding(vertical = 8.dp))
        return
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("직접 입력", fontSize = 12.sp, color = C.sub)
        if (s.date >= (model.plan?.weekStart ?: s.date)) LinkText("기록 수정", 12) { model.manual = ManualEntry(s) }
        LinkText("완료 취소", 12, C.miss) { sure = true }
    }
    if (sure) AlertDialog(
        onDismissRequest = { sure = false },
        containerColor = C.card,
        title = { Text("완료를 취소할까요?", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            val keeps = s.record == null || s.record?.slot != null
            Text("${nameOf(s)} ${s.shownMinutes}분 기록을 지워요." + if (keeps) " 계획은 다시 안 한 운동으로 돌아가요." else "", fontSize = 14.sp)
        },
        confirmButton = { TextButton({ sure = false; model.undo(s) }) { Text("완료 취소", color = C.miss) } },
        dismissButton = { TextButton({ sure = false }) { Text("닫기") } },
    )
}
