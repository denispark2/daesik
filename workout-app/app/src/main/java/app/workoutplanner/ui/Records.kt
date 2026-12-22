package app.workoutplanner.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import app.workoutplanner.R
import app.workoutplanner.data.ManualEntry
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.health.HealthRecords
import app.workoutplanner.health.HealthRecords.Link
import app.workoutplanner.planner.ActivityDef
import app.workoutplanner.planner.PlannedSession
import app.workoutplanner.planner.plannedParts
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.tr
import java.time.LocalDate
import java.time.LocalDateTime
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
                Text(tr("삼성헬스", "Samsung Health"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = C.ink)
                Text(model.syncedAt?.let { tr("${it.format(HM)}에 맞췄어요", "Synced at ${it.format(HM)}") } ?: "Health Connect", fontSize = 11.sp, color = C.sub, modifier = Modifier.padding(top = 2.dp))
            }
            val on = link == Link.ON || link == Link.PARTIAL
            Chip(
                when (link) {
                    null -> tr("확인 중", "Checking")
                    Link.NO_APP -> tr("앱 설치 필요", "App required")
                    Link.OFF -> tr("연결 안 됨", "Not connected")
                    Link.PARTIAL, Link.ON -> tr("연결됨", "Connected")
                },
                if (on) C.ok else C.warn, if (on) C.tint else C.warnSoft,
            )
        }
        when (link) {
            Link.OFF -> Pill(tr("삼성헬스 기록 연결하기", "Connect Samsung Health"), { ask.launch(HealthRecords.permissions(ctx)) }, modifier = Modifier)
            Link.PARTIAL -> {
                Text(tr("지금은 앱을 열 때만 기록을 가져와요. 운동이 끝나면 자동으로 확인하려면 '백그라운드 액세스'도 허용해 주세요.", "Workouts currently sync only when you open the app. Allow background access to sync automatically after workouts."), fontSize = 12.sp, color = C.sub)
                Pill(tr("자동 확인 허용하기", "Allow background sync"), { ask.launch(HealthRecords.permissions(ctx)) }, ghost = true, modifier = Modifier)
            }
            else -> Unit
        }
        // 잠 기록 (12/14): 운동 기록은 연결됐는데 잠은 아직 → 잠이 부족한 날 쉬기 권유를 하려면 필요
        if ((link == Link.ON || link == Link.PARTIAL) && model.sleepAllowed == false) {
            Text(tr("잠 기록도 허용하면 어젯밤 잠이 평소보다 적은 날 오늘 쉴지 물어봐요.", "Allow sleep data and we'll suggest resting on days after short sleep."), fontSize = 12.sp, color = C.sub)
            Pill(tr("잠 기록 허용하기", "Allow sleep data"), { ask.launch(HealthRecords.permissions(ctx)) }, ghost = true, modifier = Modifier)
        }
        Text(tr("삼성헬스 앱의 설정 → 헬스 커넥트에서 '운동'도 켜져 있어야 기록이 넘어와요.", "Make sure Exercise is turned on in Samsung Health → Settings → Health Connect."), fontSize = 12.sp, color = C.sub)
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
    val week = model.plan?.weekStart ?: now.toLocalDate()
    // 아직 시작 전인 칸이면 방금 끝낸 것으로 채워 둠. 월요일 0시 직후처럼 지난주로 넘어가면 이번 주가 시작된 0시부터
    val justNow = s == null || !(s.done || s.end <= now)
    val first = if (justNow) maxOf(now.minusMinutes((s?.minutes ?: 60).toLong()), week.atStartOfDay()) else s!!.start
    // 자정 직후에는 시작이 어젯밤 → 날짜도 어제로 두고, 어제·오늘 중에 고르게 함 (12/22)
    val overnight = s != null && first.toLocalDate() < now.toLocalDate() && justNow
    var date by remember { mutableStateOf(first.toLocalDate()) }
    var time by remember { mutableStateOf(first.toLocalTime()) }
    var minutes by remember { mutableStateOf(if (justNow) ChronoUnit.MINUTES.between(first, now).toInt().coerceAtLeast(1) else s!!.shownMinutes) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { model.manual = null },
        containerColor = C.card,
        title = { DialogTitle(if (s == null) tr("운동 직접 기록", "Log workout") else tr("${nameOf(s)} 직접 입력", "Log ${nameOf(s)}")) },
        text = {
            Column {
                DialogScroll {
                    if (s == null) {
                        Ask(tr("운동", "Workout"))
                        Chips(acts, act, { shownName(it?.name.orEmpty()) }) { act = it; part = null; err = null }
                        act?.parts?.takeIf { it.isNotEmpty() }?.let { p -> Chips(listOf<String?>(null) + p, part, { it?.let(::shownName) ?: tr("부위 없음", "No body part") }) { part = it } }
                        // 고른 운동의 기록 사진 미리보기 (시안 manual-image-preview)
                        act?.let { a ->
                            val img = ExerciseImages.of(model.rules, a)
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WorkoutThumb(img)
                                Text(if (img == null) tr("기본 이미지", "Default image") else tr("${shownName(a.name)} 이미지", "${shownName(a.name)} image"), fontSize = 12.sp, color = C.sub)
                            }
                        }
                    }
                    if (s == null || overnight) {
                        Ask(tr("날짜", "Date"))
                        val from = if (s == null) week else first.toLocalDate()
                        Chips((0..ChronoUnit.DAYS.between(from, now.toLocalDate())).map { from.plusDays(it) }, date, { tr("${dayLabel(it)} ${it.dayOfMonth}일", "${dayLabel(it)} ${it.dayOfMonth}") }) { date = it; err = null }
                    }
                    Ask(tr("시작 시각", "Start time"))
                    TimeWheels(time, step = 1) { time = it; err = null }
                    Ask(tr("운동한 시간", "Duration"))
                    DurationWheels(minutes, 1..MAX_MINUTES, step = 1) { minutes = it; err = null }
                    Hint(tr("나중에 같은 시간의 삼성헬스 기록이 들어오면 그 기록으로 바뀌고, 한 번만 세요", "If the same workout syncs from Samsung Health later, it will replace this entry"))
                }
                err?.let { Text(it, color = C.miss, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton({
                val start = date.atTime(time)
                val a = s?.activity ?: act?.id
                when {
                    a == null -> err = if (acts.isEmpty()) tr("먼저 '내 설정'에서 운동을 추가해 주세요", "Add workouts in Settings first") else tr("어떤 운동인지 골라 주세요", "Select workout")
                    minutes !in 1..MAX_MINUTES -> err = tr("운동한 시간을 맞춰 주세요", "Set duration")
                    start.plusMinutes(minutes.toLong()) > LocalDateTime.now().plusMinutes(1) -> err = tr("아직 안 끝난 시각이에요. 시작 시각이나 시간을 확인해 주세요", "End time is in the future. Check start time or duration")
                    // 실제로 한 운동이라 다른 운동과 간격이 짧아도 그대로 저장 (12/13 사용자 결정: 간격은 계획 짤 때만)
                    else -> model.saveManual(s, a, part, start, minutes)
                }
            }) { Text(tr("저장", "Save")) }
        },
        dismissButton = { TextButton({ model.manual = null }) { Text(tr("닫기", "Close")) } },
    )
}

/** 운동 한 번 최대 (분) */
internal const val MAX_MINUTES = 600
/** 계획에 넣는 운동 한 번 (분) */
internal val SESSION_MINUTES = 10..MAX_MINUTES
/** 운동 사이 간격 최대 (분) */
internal const val MAX_GAP = 720

/** 한 운동 아래: 어디서 온 기록인지 + 부위 바꾸기 + 고치기·취소 (직접 입력한 것만) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DoneActions(model: WorkoutModel, s: PlannedSession, modifier: Modifier = Modifier) {
    var sure by remember(s) { mutableStateOf(false) }
    var picking by remember(s) { mutableStateOf(false) }
    // 부위를 나눠 계획하는 운동만, 최근 1주 기록까지 (그보다 앞은 계획에 거의 안 쓰임)
    val parts = if (s.date < LocalDate.now().minusDays(7)) emptyList() else model.rules.plannedParts(s.activity)
    if (picking) PartDialog(s, parts, { picking = false }) { picking = false; model.pickPart(s, it) }
    if (s.fromHealth) {
        Column(modifier) {
            Text(tr("삼성헬스 기록 · 삼성헬스에서 지우면 같이 취소돼요", "From Samsung Health · Delete it there to remove it here"), fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = 8.dp, bottom = if (parts.isEmpty()) 8.dp else 0.dp))
            if (parts.isNotEmpty()) LinkText(tr("부위 바꾸기", "Change body part"), 12) { picking = true }
        }
        return
    }
    // 좁은 화면·큰 글씨면 다음 줄로
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(tr("직접 입력", "Logged manually"), fontSize = 12.sp, color = C.sub)
        if (s.date >= (model.plan?.weekStart ?: s.date)) LinkText(tr("기록 수정", "Edit"), 12) { model.manual = ManualEntry(s) }
        if (parts.isNotEmpty()) LinkText(tr("부위 바꾸기", "Body part"), 12) { picking = true }
        LinkText(tr("완료 취소", "Delete"), 12, C.miss) { sure = true }
    }
    if (sure) AlertDialog(
        onDismissRequest = { sure = false },
        containerColor = C.card,
        title = { DialogTitle(tr("완료를 취소할까요?", "Delete this entry?")) },
        text = {
            val keeps = s.record == null || s.record?.slot != null
            Text(tr("${nameOf(s)} ${s.shownMinutes}분 기록을 지워요.", "${nameOf(s)}, ${s.shownMinutes} min, will be deleted.") + if (keeps) tr(" 계획은 다시 안 한 운동으로 돌아가요.", " The workout will go back to your plan as not done.") else "", fontSize = 14.sp)
        },
        confirmButton = { TextButton({ sure = false; model.undo(s) }) { Text(tr("완료 취소", "Delete"), color = C.miss) } },
        dismissButton = { TextButton({ sure = false }) { Text(tr("닫기", "Close")) } },
    )
}

/** 실제로 한 부위 고르기: 누르면 바로 고쳐짐 */
@Composable
private fun PartDialog(s: PlannedSession, parts: List<String>, onClose: () -> Unit, onPick: (String) -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    containerColor = C.card,
    title = { DialogTitle(tr("어느 부위를 했어요?", "Which body part did you train?")) },
    text = {
        Column {
            Chips(parts, s.part, { shownName(it.orEmpty()) }) { p -> p?.let(onPick) }
            Hint(tr("못 한 부위부터 남은 계획을 다시 짜요", "We'll replan the rest, starting with the part you skipped"))
        }
    },
    confirmButton = {},
    dismissButton = { TextButton(onClose) { Text(tr("닫기", "Close")) } },
)

/** 받침에 맞춰 '과/와' ("강습과", "헬스와") */
internal fun withWa(word: String): String {
    val c = word.lastOrNull() ?: return word
    val batchim = c in '가'..'힣' && (c - '가') % 28 != 0
    return word + if (batchim) "과" else "와"
}
