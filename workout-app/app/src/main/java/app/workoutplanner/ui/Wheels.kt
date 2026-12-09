package app.workoutplanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.sp
import app.workoutplanner.R
import app.workoutplanner.planner.tr
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/*
 * 시간은 모두 다이얼을 위아래로 돌려 맞춤 (12/09 사용자 결정: 시간은 고르는 버튼 말고 조정형).
 * 창 안에서는 다이얼이 바로 보이고(…Wheels), 화면의 좁은 칸은 누르면 다이얼 창이 뜸(…Field, 「확인」을 눌러야 바뀜).
 */

private val ROW = 44.dp

/** 다이얼을 끝까지 돌려도 뒤 화면이 같이 밀리지 않게 */
private val KeepScroll = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
}

/** 위아래로 돌리는 다이얼. 가운데 줄이 고른 값. now 는 처음 위치만 정함 (밖에서 값을 바꾸면 key 로 새로 만들기). rows = 보이는 줄 (홀수) */
@Composable
internal fun <T> Wheel(label: String, options: List<T>, now: T, text: (T) -> String, modifier: Modifier = Modifier, rows: Int = 5, onChange: (T) -> Unit) {
    val state = rememberLazyListState(options.indexOf(now).coerceAtLeast(0))
    val row = with(LocalDensity.current) { ROW.roundToPx() }
    val center by remember(options, row) {
        derivedStateOf { (state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > row / 2) 1 else 0).coerceIn(options.indices) }
    }
    val change by rememberUpdatedState(onChange)
    LaunchedEffect(options, row) { snapshotFlow { center }.collect { change(options[it]) } }
    val scope = rememberCoroutineScope()
    Box(
        modifier.height(ROW * rows).nestedScroll(KeepScroll).clearAndSetSemantics {
            contentDescription = label
            stateDescription = text(options[center])
            progressBarRangeInfo = ProgressBarRangeInfo(center.toFloat(), 0f..options.lastIndex.toFloat(), (options.size - 2).coerceAtLeast(0))
            setProgress { to -> scope.launch { state.scrollToItem(to.roundToInt().coerceIn(options.indices)) }; true }
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(ROW).clip(ITEM_SHAPE).background(C.okSoft))
        LazyColumn(Modifier.fillMaxWidth(), state, contentPadding = PaddingValues(vertical = ROW * (rows / 2)), flingBehavior = rememberSnapFlingBehavior(state)) {
            items(options.size) { i ->
                Box(
                    Modifier.fillMaxWidth().height(ROW).clickable(remember { MutableInteractionSource() }, null) { scope.launch { state.animateScrollToItem(i) } },
                    contentAlignment = Alignment.Center,
                ) {
                    val on = i == center
                    Text(text(options[i]), fontSize = if (on) 20.sp else 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) C.ok else C.sub, maxLines = 1)
                }
            }
        }
    }
}

/** 지금 값이 보이는 칸. 누르면 다이얼 창. problem = 이 값이 안 되는 이유 (있으면 확인이 안 눌림) */
@Composable
private fun <T> DialField(
    label: String, shown: String, first: T, modifier: Modifier, problem: (T) -> String?, onDone: (T) -> Unit,
    wheels: @Composable RowScope.(T, (T) -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier.clip(ITEM_SHAPE).background(C.soft).border(1.dp, C.edge, ITEM_SHAPE)
            .clickable(role = Role.Button, onClickLabel = tr("$label 맞추기", "Set $label")) { open = true }.padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(shown, fontSize = 16.sp, color = C.ink, maxLines = 1, modifier = Modifier.weight(1f).semantics { contentDescription = "$label $shown" })
        Glyph(R.drawable.ic_chevron_16, C.ink, Modifier.rotate(90f))
    }
    if (!open) return
    var value by remember { mutableStateOf(first) }
    val bad = problem(value)
    AlertDialog(
        onDismissRequest = { open = false },
        containerColor = C.card,
        title = { DialogTitle(label) },
        text = {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { wheels(value) { value = it } }
                // 이유가 떴다 사라져도 창 크기가 그대로이게 빈 줄도 둠
                Text(bad.orEmpty(), fontSize = 12.sp, color = C.miss, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton({ open = false; onDone(value) }, enabled = bad == null) { Text(tr("확인", "OK")) } },
        dismissButton = { TextButton({ open = false }) { Text(tr("닫기", "Close")) } },
    )
}

/** 0, step, 2×step … 에 지금 값도 넣음 (단위에 안 맞는 값도 그대로 보이게) */
private fun minuteOptions(step: Int, now: Int) = ((0..59 step step) + now).distinct().sorted()

@Composable
private fun RowScope.TimeDials(t: LocalTime, step: Int, rows: Int = 5, onChange: (LocalTime) -> Unit) {
    val hours = remember { (0..23).toList() }
    val minutes = remember { minuteOptions(step, t.minute) }
    Wheel(tr("시", "Hour"), hours, t.hour, { tr("${it}시", "%02d".format(it)) }, Modifier.weight(1f), rows) { onChange(t.withHour(it)) }
    Wheel(tr("분", "Minute"), minutes, t.minute, { "%02d".format(it) + tr("분", "") }, Modifier.weight(1f), rows) { onChange(t.withMinute(it)) }
}

@Composable
private fun RowScope.DurationDials(m: Int, range: IntRange, step: Int, rows: Int = 5, onChange: (Int) -> Unit) {
    val hours = remember { (0..maxOf(range.last, m) / 60).toList() }
    val minutes = remember { minuteOptions(step, m % 60) }
    Wheel(tr("시간", "Hours"), hours, m / 60, { tr("${it}시간", "$it h") }, Modifier.weight(1f), rows) { onChange(it * 60 + m % 60) }
    Wheel(tr("분", "Minute"), minutes, m % 60, { tr("${it}분", "$it min") }, Modifier.weight(1f), rows) { onChange(m / 60 * 60 + it) }
}

internal fun durationText(m: Int) = listOfNotNull(tr("${m / 60}시간", "${m / 60} h").takeIf { m >= 60 }, tr("${m % 60}분", "${m % 60} min").takeIf { m % 60 != 0 || m == 0 }).joinToString(" ")
private fun durationProblem(m: Int, range: IntRange) = if (m in range) null else tr("${durationText(range.first)}~${durationText(range.last)} 사이로 맞춰 주세요", "Must be between ${durationText(range.first)} and ${durationText(range.last)}")

// ---------- 창 안에 바로 보이는 다이얼 (3줄) ----------

/** 시각: [시] [분] */
@Composable
internal fun TimeWheels(now: LocalTime, step: Int = 5, onChange: (LocalTime) -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { TimeDials(now, step, 3, onChange) }

/** 걸리는 시간 (분): [시간] [분]. 범위 밖이면 이유를 보여줌 (저장을 막는 건 부르는 쪽) */
@Composable
internal fun DurationWheels(now: Int, range: IntRange, step: Int = 5, onChange: (Int) -> Unit) = Column {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { DurationDials(now, range, step, 3, onChange) }
    durationProblem(now, range)?.let { Text(it, fontSize = 12.sp, color = C.miss, modifier = Modifier.padding(top = 4.dp)) }
}

@Composable
internal fun NumberWheel(label: String, now: Int, range: IntRange, unit: String, modifier: Modifier = Modifier.fillMaxWidth(), rows: Int = 3, onChange: (Int) -> Unit) {
    val options = remember { (range + now).distinct().sorted() }
    Wheel(label, options, now, { "$it$unit" }, modifier, rows, onChange)
}

// ---------- 화면의 칸 (누르면 다이얼 창) ----------

@Composable
internal fun TimeField(label: String, now: LocalTime, modifier: Modifier, step: Int, problem: (LocalTime) -> String?, onChange: (LocalTime) -> Unit) =
    DialField(label, now.format(HM), now, modifier, problem, onChange) { t, set -> TimeDials(t, step, onChange = set) }

@Composable
internal fun DurationField(label: String, now: Int, range: IntRange, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (Int) -> Unit) =
    DialField(label, durationText(now), now, modifier, { durationProblem(it, range) }, onChange) { m, set -> DurationDials(m, range, 5, onChange = set) }

@Composable
internal fun NumberField(label: String, now: Int, range: IntRange, unit: String, modifier: Modifier, onChange: (Int) -> Unit) =
    DialField(label, "$now$unit", now, modifier, { null }, onChange) { n, set -> NumberWheel(label, n, range, unit, Modifier.weight(1f), 5, set) }
