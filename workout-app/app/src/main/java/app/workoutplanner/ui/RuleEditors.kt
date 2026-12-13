package app.workoutplanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import app.workoutplanner.data.Catalog
import app.workoutplanner.data.HealthTypes
import app.workoutplanner.planner.ActivityDef
import app.workoutplanner.planner.AlternateRule
import app.workoutplanner.planner.Constraint
import app.workoutplanner.planner.CountRule
import app.workoutplanner.planner.ExcludeRule
import app.workoutplanner.planner.FixedSession
import app.workoutplanner.planner.GapRule
import app.workoutplanner.planner.OffDay
import app.workoutplanner.planner.groups
import app.workoutplanner.planner.isKorean
import app.workoutplanner.planner.offWhat
import app.workoutplanner.planner.offWhen
import app.workoutplanner.planner.Rules
import app.workoutplanner.planner.Target
import app.workoutplanner.planner.dayName
import app.workoutplanner.planner.def
import app.workoutplanner.planner.describe
import app.workoutplanner.planner.label
import app.workoutplanner.planner.listSep
import app.workoutplanner.planner.plural
import app.workoutplanner.planner.removeActivity
import app.workoutplanner.planner.shownName
import app.workoutplanner.planner.storedName
import app.workoutplanner.planner.targetChoices
import app.workoutplanner.planner.fixedTooClose
import app.workoutplanner.planner.tr
import app.workoutplanner.planner.upsertActivity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/*
 * 운동·규칙 편집 부품. 첫 실행 질문(Onboarding)과 '내 설정' 화면이 같이 씀.
 * 모두 Rules 를 받아 바뀐 Rules 를 돌려줌 (저장은 부르는 쪽).
 */

// ---------- 운동 목록 ----------

/** 운동 한 줄 설명 (짧게): "실외 · 60분 · 하체 따로 셈" */
internal fun summary(a: ActivityDef): String = listOfNotNull(
    if (a.outdoor) tr("실외", "Outdoor") else tr("실내", "Indoor"),
    tr("${a.minutes}분", "${a.minutes} min"),
    a.parts.takeIf { it.isNotEmpty() }?.joinToString(listSep) { shownName(it) }?.let { tr("$it 따로 셈", "$it tracked separately") },
).joinToString(" · ")

/**
 * 운동 목록: 고른 운동만 보여줌 (12/04 사용자 결정 "고른 것만 보이기"). 앱이 미리 골라 두지 않음 (12/08).
 * 눌러서 수정·삭제. 「목록에서 고르기」 = 아직 안 고른 예시 운동, 「직접 추가」 = 이름·실내/실외·시간 직접 입력.
 * 삭제하면 그 운동 규칙·순서·고정 일정도 같이 지움.
 */
@Composable
internal fun ActivityListEditor(
    rules: Rules,
    onChange: (Rules) -> Unit,
    /** 새 운동 넣기 (기본 규칙·순서도 같이). 수정은 그대로 바꿈 */
    add: (Rules, ActivityDef) -> Rules = { r, a -> Catalog.add(r, a, resetOrders = false) },
    remove: (Rules, String) -> Rules = { r, id -> r.removeActivity(id) },
    /** 「+ 운동 추가」에 보여줄 예시 운동 */
    presets: List<ActivityDef> = Catalog.presets,
) {
    var editing by remember { mutableStateOf<ActivityDef?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    if (rules.activities.isEmpty()) Hint(tr("아직 고른 운동이 없어요. 내가 하는 운동만 넣어 주세요", "No workouts yet"))
    rules.activities.forEachIndexed { i, a ->
        if (i > 0) HorizontalDivider(color = C.line)
        Row(Modifier.fillMaxWidth().clickable { editing = a; isNew = false }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ExerciseName(a.name, null, color(a.id, a.name))
                Text(summary(a), fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(start = 16.dp))
            }
            Text(tr("수정", "Edit"), fontSize = 12.sp, color = C.sub)
        }
    }
    val taken = rules.activities.map { it.id }.toSet()
    val choices = presets.filter { it.id !in taken }
    if (choices.isNotEmpty()) Pill(tr("목록에서 고르기", "Choose from list"), { picking = true }, ghost = true)
    Pill(tr("+ 직접 추가", "+ Add custom workout"), { editing = ActivityDef(Catalog.newId(taken), ""); isNew = true }, ghost = true)
    if (picking) AddActivityDialog(choices, onSave = { picked -> onChange(picked.fold(rules, add)); picking = false }, onClose = { picking = false })
    editing?.let { a ->
        ActivityDialog(
            initial = a, rules = rules, isNew = isNew,
            onSave = { onChange(if (isNew) add(rules, it) else rules.upsertActivity(it)); editing = null },
            onDelete = { onChange(remove(rules, a.id)); editing = null },
            onClose = { editing = null },
        )
    }
}

/** 글자를 입력하는 창: 키보드가 떠도 버튼이 가려지지 않게 (Modifier.imePadding 과 같이 씀) */
private val KeyboardDialog = DialogProperties(decorFitsSystemWindows = false)

/** 목록에서 고르기: 아직 안 고른 예시 운동 (여러 개) */
@Composable
private fun AddActivityDialog(presets: List<ActivityDef>, onSave: (List<ActivityDef>) -> Unit, onClose: () -> Unit) {
    var picked by remember { mutableStateOf(setOf<ActivityDef>()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { DialogTitle(tr("내가 하는 운동", "My workouts")) },
        text = { MultiChips(presets, picked, { shownName(it.name) }) { picked = it } },
        confirmButton = { TextButton({ onSave(presets.filter { it in picked }) }, enabled = picked.isNotEmpty()) { Text(tr("추가", "Add")) } },
        dismissButton = { TextButton(onClose) { Text(tr("닫기", "Close")) } },
    )
}

/**
 * 운동 추가·수정 창. 이름·실내/실외·1회 시간은 직접 정함 (새 운동은 앱이 미리 골라 두지 않음).
 * 직접 추가한 운동은 삼성헬스에서 어떤 종류로 기록되는지도 여기서 고름 (예시 운동은 이미 정해져 있어 「자세히」에).
 */
@Composable
internal fun ActivityDialog(
    initial: ActivityDef, rules: Rules, isNew: Boolean,
    onSave: (ActivityDef) -> Unit, onDelete: () -> Unit, onClose: () -> Unit,
) {
    var name by remember { mutableStateOf(shownName(initial.name)) }
    var group by remember { mutableStateOf(shownName(initial.group.orEmpty())) }
    var outdoor by remember { mutableStateOf(if (isNew) null else initial.outdoor) }
    var minutes by remember { mutableStateOf(if (isNew) 0 else initial.minutes) }
    val custom = Catalog.presets.none { it.id == initial.id }
    var parts by remember { mutableStateOf(initial.parts.joinToString(", ") { shownName(it) }) }
    var types by remember { mutableStateOf(initial.healthTypes.toSet()) }
    var more by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.imePadding(),
        properties = KeyboardDialog,
        title = { DialogTitle(if (isNew) tr("운동 직접 추가", "Add custom workout") else tr("운동 수정", "Edit workout")) },
        text = {
            Column {
                Column(Modifier.weight(1f, fill = false).heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(name, { name = it }, label = { Text(tr("운동 이름", "Workout name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Ask(tr("실내 / 실외", "Location"))
                    Chips(listOf<Boolean?>(false, true), outdoor, { if (it == true) tr("실외 (날씨 확인)", "Outdoor (uses forecast)") else tr("실내", "Indoor") }) { outdoor = it }
                    Ask(tr("1회 소요 시간", "Duration"))
                    DurationWheels(minutes, SESSION_MINUTES) { minutes = it }
                    Spacer(Modifier.height(8.dp))
                    val healthPicker = @Composable {
                        Ask(tr("삼성헬스 운동 종류", "Samsung Health workout type"))
                        Hint(tr("고른 종류로 기록되면 이 운동을 한 걸로 자동 연동해요. 모르면 '기타 운동'. 안 고르면 기록 제목이 이름과 같을 때만 연동돼요", "Selected types sync as this workout. Not sure? Choose 'Other workout'. If none are selected, only workouts with the same name will sync"))
                        MultiChips(HealthTypes.labels.map { it.first }, types, { HealthTypes.label(it) }) { types = it }
                    }
                    if (custom) healthPicker()
                    Toggle(if (custom) tr("자세히 (묶음·부위)", "More options (group, body parts)") else tr("자세히 (묶음·부위·삼성헬스 종류)", "More options (group, body parts, sync type)"), more) { more = it }
                    if (more) {
                        OutlinedTextField(group, { group = it }, label = { Text(tr("묶음 (비우면 이름과 같음, 예: 수영)", "Group (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        val groups = rules.activities.filter { it.id != initial.id }.map { shownName(it.group ?: it.name) }.distinct()
                        if (groups.isNotEmpty()) {
                            Hint(tr("있는 묶음에 넣기 (주 횟수·삼성헬스 기록은 묶음으로 셈)", "Or choose existing group. Weekly goals count by group"))
                            Chips(groups.map(::shownName), group, { it }) { group = if (group == it) "" else it }
                        }
                        OutlinedTextField(parts, { parts = it }, label = { Text(tr("나눠서 셀 부위 (쉼표로, 예: 하체)", "Body parts to track (e.g. Legs, Arms)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (!custom) healthPicker()
                    }
                }
                err?.let { Text(it, color = C.miss, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton({
                val n = storedName(name.trim(), initial.name)
                val out = outdoor
                when {
                    n.isEmpty() -> err = tr("이름을 적어 주세요", "Enter name")
                    rules.activities.any { it.id != initial.id && it.name == n } -> err = tr("같은 이름의 운동이 있어요", "Workout name already exists")
                    out == null -> err = tr("실내인지 실외인지 골라 주세요", "Select indoor or outdoor")
                    minutes !in SESSION_MINUTES -> err = tr("1회 소요 시간을 맞춰 주세요", "Set duration")
                    else -> onSave(
                        initial.copy(
                            name = n,
                            group = storedName(group.trim(), initial.group).takeIf { it.isNotEmpty() && it != n },
                            outdoor = out,
                            minutes = minutes,
                            parts = parts.split(",").map { storedName(it.trim()) }.filter { it.isNotEmpty() }.distinct(),
                            healthTypes = HealthTypes.labels.map { it.first }.filter { it in types },
                        ),
                    )
                }
            }) { Text(tr("저장", "Save")) }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onDelete) { Text(tr("삭제", "Delete"), color = C.miss) }
                TextButton(onClose) { Text(tr("닫기", "Close")) }
            }
        },
    )
}

// ---------- 운동 규칙 (주 최소/최대, 사이 간격, 같이 못 하는 운동) ----------

/** 규칙 목록: 눌러서 수정, 삭제, 추가. show = 여기서 보여줄 규칙만 (주 최소 횟수는 '운동 목표' 칸에서 고침) */
@Composable
internal fun ConstraintListEditor(rules: Rules, show: (Constraint) -> Boolean = { true }, onChange: (Rules) -> Unit) {
    var editing by remember { mutableStateOf<Pair<Int, Constraint?>?>(null) } // (위치, 규칙) 위치 -1 = 새로
    val shown = rules.constraints.withIndex().filter { show(it.value) }
    if (shown.isEmpty()) Hint(tr("조건이 없어요", "No rules yet"))
    shown.forEachIndexed { n, (i, c) ->
        if (n > 0) HorizontalDivider(color = C.line)
        // 번갈아 하기는 주 운동 설정으로만 생김 → 수정 창 없이 삭제만
        val alt = c is AlternateRule
        Row(Modifier.fillMaxWidth().clickable { if (alt) onChange(rules.copy(constraints = rules.constraints.filterIndexed { j, _ -> j != i })) else editing = i to c }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(rules.describe(c), fontSize = 13.5.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Text(if (alt) tr("삭제", "Delete") else tr("수정", "Edit"), fontSize = 12.sp, color = C.sub)
        }
    }
    Pill(tr("+ 조건 추가", "+ Add rule"), { editing = -1 to null }, ghost = true)
    editing?.let { (i, c) ->
        ConstraintDialog(
            initial = c, rules = rules,
            onSave = { n ->
                onChange(rules.copy(constraints = if (i < 0) rules.constraints + n else rules.constraints.mapIndexed { j, o -> if (j == i) n else o }))
                editing = null
            },
            onDelete = if (i < 0) null else ({ onChange(rules.copy(constraints = rules.constraints.filterIndexed { j, _ -> j != i })); editing = null }),
            onClose = { editing = null },
        )
    }
}

private enum class Kind(private val ko: String, private val en: String) {
    COUNT("주 몇 회", "Times per week"), GAP("사이 간격", "Time between"), EXCLUDE("같이 못 하는 운동", "Rest after");

    val label: String get() = tr(ko, en)
}

/** 규칙 추가·수정 창. 운동은 운동 목록(묶음·운동·부위)에서 고름. */
@Composable
internal fun ConstraintDialog(
    initial: Constraint?, rules: Rules,
    onSave: (Constraint) -> Unit, onDelete: (() -> Unit)?, onClose: () -> Unit,
) {
    val choices = rules.targetChoices()
    val first0 = choices.firstOrNull() ?: Target()
    var kind by remember { mutableStateOf(when (initial) { is GapRule -> Kind.GAP; is ExcludeRule -> Kind.EXCLUDE; else -> Kind.COUNT }) }
    var a by remember { mutableStateOf(initial?.targets?.firstOrNull() ?: first0) }
    var b by remember { mutableStateOf((initial as? ExcludeRule)?.then ?: choices.getOrElse(1) { first0 }) }
    var min by remember { mutableStateOf((initial as? CountRule)?.min ?: 2) }
    var max by remember { mutableStateOf((initial as? CountRule)?.max) }
    var hours by remember { mutableStateOf((initial as? GapRule)?.hours ?: 24) }
    var days by remember { mutableStateOf((initial as? ExcludeRule)?.days ?: 1) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { DialogTitle(if (initial == null) tr("조건 추가", "Add rule") else tr("조건 수정", "Edit rule")) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                if (choices.isEmpty()) {
                    Hint(tr("먼저 운동을 추가해 주세요", "Add workouts first"))
                    return@Column
                }
                Chips(Kind.entries.toList(), kind, { it.label }) { kind = it }
                Ask(if (kind == Kind.EXCLUDE) tr("이 운동 한 날", "After this workout") else tr("운동", "Workout"))
                Chips(choices, a, { rules.label(it) }) { a = it }
                when (kind) {
                    Kind.COUNT -> {
                        Ask(tr("주 최소", "Weekly minimum"))
                        Chips((0..7).toList(), min, { tr("${it}회", "$it×") }) { min = it }
                        Ask(tr("주 최대", "Weekly maximum"))
                        Chips(listOf<Int?>(null) + (1..7), max, { it?.let { n -> tr("${n}회", "$n×") } ?: tr("상한 없음", "No limit") }) { max = it }
                    }
                    Kind.GAP -> {
                        Ask(tr("앞 운동 끝 ~ 다음 운동 시작 최소", "Minimum time between workouts"))
                        NumberWheel(tr("사이 간격", "Time between"), hours, 1..168, tr("시간", " h")) { hours = it }
                    }
                    Kind.EXCLUDE -> {
                        Ask(tr("언제까지", "Rest period"))
                        Chips((0..3).toList(), days, { if (it == 0) tr("그날만", "Same day only") else tr("다음 ${it}일까지", "+ next ${plural(it, "day")}") }) { days = it }
                        Ask(tr("이 운동 안 함", "Don't schedule"))
                        Chips(choices, b, { rules.label(it) }) { b = it }
                    }
                }
                Why(previewText(rules, kind, a, b, min, max, hours, days))
            }
        },
        confirmButton = {
            TextButton({
                if (choices.isEmpty()) return@TextButton onClose()
                onSave(
                    when (kind) {
                        Kind.COUNT -> CountRule(a, min, max?.coerceAtLeast(min))
                        Kind.GAP -> GapRule(a, hours)
                        Kind.EXCLUDE -> ExcludeRule(a, b, days)
                    },
                )
            }) { Text(tr("저장", "Save")) }
        },
        dismissButton = {
            Row {
                onDelete?.let { TextButton(it) { Text(tr("삭제", "Delete"), color = C.miss) } }
                TextButton(onClose) { Text(tr("닫기", "Close")) }
            }
        },
    )
}

private fun previewText(r: Rules, kind: Kind, a: Target, b: Target, min: Int, max: Int?, hours: Int, days: Int) = r.describe(
    when (kind) {
        Kind.COUNT -> CountRule(a, min, max?.coerceAtLeast(min))
        Kind.GAP -> GapRule(a, hours)
        Kind.EXCLUDE -> ExcludeRule(a, b, days)
    },
)

// ---------- 순서 (최소 횟수 넣는 순서, 빈 시간 채우는 순서) ----------

/** 순서 목록: ↑ ↓ 로 옮기고 ✕ 로 빼고, 아래 칩으로 추가. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> OrderEditor(items: List<T>, all: List<T>, label: (T) -> String, onChange: (List<T>) -> Unit) {
    if (items.isEmpty()) Hint(tr("비어 있어요", "Nothing here yet"))
    items.forEachIndexed { i, t ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}. ${label(t)}", fontSize = 13.5.sp, modifier = Modifier.weight(1f))
            Small("↑") { if (i > 0) onChange(items.toMutableList().apply { add(i - 1, removeAt(i)) }) }
            Small("↓") { if (i < items.lastIndex) onChange(items.toMutableList().apply { add(i + 1, removeAt(i)) }) }
            Small("✕") { onChange(items.filterIndexed { j, _ -> j != i }) }
        }
    }
    val rest = all.filter { it !in items }
    if (rest.isNotEmpty()) {
        Hint(tr("추가", "Add"))
        FlowRow { rest.forEach { t -> ChipBox("+ ${label(t)}", false) { onChange(items + t) } } }
    }
}

@Composable
private fun Small(t: String, onClick: () -> Unit) = Text(
    t, fontSize = 14.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(99.dp)).background(C.soft).clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 4.dp),
)

/** 최소 횟수 넣는 순서에 쓸 수 있는 칸: 운동마다 하나 + 부위마다 하나. */
internal fun priorityChoices(r: Rules): List<Target> =
    r.activities.flatMap { a -> listOf(Target(activity = a.id)) + a.parts.map { Target(activity = a.id, part = it) } }

@Composable
internal fun PriorityEditor(rules: Rules, onChange: (Rules) -> Unit) {
    Hint(tr("최소 횟수를 채울 때 위에서부터 넣고, 다 못 넣으면 아래에서부터 하나씩 빼요. 꼭 하고 싶은 운동을 위에 두세요. 목록에 없는 운동은 빈 시간 채우기로만 들어가요", "Keep must-do workouts on top. If your week is too full, those lower down are dropped first. Unlisted workouts are only added as extras"))
    OrderEditor(rules.priority, priorityChoices(rules), { rules.label(it) }) { onChange(rules.copy(priority = it)) }
}

@Composable
internal fun FillOrderEditor(rules: Rules, onChange: (Rules) -> Unit) {
    Hint(tr("최소 횟수를 채운 뒤 운동 없는 날(빈 시간)을 이 순서로 채워요", "Once weekly minimums are met, free days are filled in this order"))
    OrderEditor(rules.fill.extraOrder, rules.activities.map { it.id }, { shownName(rules.def(it).name) }) {
        onChange(rules.copy(fill = rules.fill.copy(extraOrder = it)))
    }
}

// ---------- 고정 일정 ----------

@Composable
internal fun FixedListEditor(rules: Rules, onChange: (Rules) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    if (rules.fixed.isEmpty()) Hint(tr("고정 일정이 없어요 (예: 수영 강습)", "No fixed workouts yet (e.g. swim lessons)"))
    rules.fixed.forEachIndexed { i, f ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${dayName(f.day)} ${f.start} ${shownName(f.label)} " + tr("(${f.minutes}분)", "(${f.minutes} min)"), fontSize = 13.5.sp, modifier = Modifier.weight(1f))
            Small("✕") { onChange(rules.copy(fixed = rules.fixed.filterIndexed { j, _ -> j != i })) }
        }
    }
    Pill(tr("+ 고정 일정 추가", "+ Add fixed workout"), { adding = true }, ghost = true)
    if (adding) FixedDialog(rules, onSave = { onChange(rules.copy(fixed = rules.fixed + it)); adding = false }, onClose = { adding = false })
}

/** 고정 일정 추가: 운동, 요일(여러 개), 시작, 길이. 모든 규칙보다 먼저 넣음. */
@Composable
internal fun FixedDialog(rules: Rules, onSave: (List<FixedSession>) -> Unit, onClose: () -> Unit) {
    val acts = rules.activities
    var act by remember { mutableStateOf(acts.firstOrNull { it.id in Catalog.fixedOnly } ?: acts.firstOrNull()) }
    var days by remember { mutableStateOf(setOf<DayOfWeek>()) }
    var start by remember { mutableStateOf(LocalTime.of(20, 0)) }
    var minutes by remember { mutableStateOf(act?.minutes ?: 60) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { DialogTitle(tr("고정 일정 추가", "Add fixed workout")) },
        text = { Column {
            Column(Modifier.weight(1f, fill = false).heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                if (act == null) {
                    Hint(tr("먼저 운동을 추가해 주세요", "Add workouts first"))
                    return@Column
                }
                Ask(tr("운동", "Workout"))
                Chips(acts, act!!, { shownName(it.name) }) { act = it; minutes = it.minutes }
                Ask(tr("요일", "Days"))
                MultiChips(DayOfWeek.entries.toList(), days, { dayName(it) }) { days = it }
                Ask(tr("시작", "Start"))
                TimeWheels(start) { start = it }
                Ask(tr("길이 (준비 포함)", "Duration (including prep)"))
                key(act) { DurationWheels(minutes, SESSION_MINUTES) { minutes = it } }
                Hint(tr("고정 일정은 운동 가능 시간 밖이어도, 다른 조건보다 먼저 넣어요 (휴관·예외 일정이면 빼요)", "Fixed workouts are scheduled first, even outside your available times. They're skipped during closures and blocked times"))
            }
            err?.let { Text(it, color = C.miss, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
        } },
        confirmButton = {
            TextButton({
                val a = act ?: return@TextButton onClose()
                val add = days.sorted().map { FixedSession(a.id, it, start, minutes, a.name) }
                // 같은 요일 다른 고정 일정과도 '운동 사이' 간격을 지켜야 추가 (12/13 사용자 결정)
                val clash = add.firstNotNullOfOrNull { f -> fixedTooClose(rules, f)?.let { f to it } }
                if (clash != null) {
                    val (f, o) = clash
                    val gap = rules.day.minGapMinutes
                    val g = if (gap % 60 == 0) tr("${gap / 60}시간", "${gap / 60} h") else tr("${gap}분", "$gap min")
                    err = tr("${dayName(f.day)} ${o.start} ${withWa(shownName(o.label))} 운동 사이 간격($g 이상)을 지켜야 해요", "Keep at least $g from ${dayName(f.day)} ${o.start} ${shownName(o.label)}")
                    return@TextButton
                }
                onSave(add)
            }, enabled = act == null || minutes in SESSION_MINUTES) { Text(tr("추가", "Add")) }
        },
        dismissButton = { TextButton(onClose) { Text(tr("닫기", "Close")) } },
    )
}

/** 못 하는 날 목록: 한 줄씩 + ✕, 아래 추가 버튼 (12/13) */
@Composable
internal fun OffDayListEditor(rules: Rules, onChange: (Rules) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    if (rules.offDays.isEmpty()) Hint(tr("못 하는 날이 없어요 (예: 헬스장 휴무, 출장)", "No unavailable days yet (e.g. gym closed, trips)"))
    rules.offDays.forEachIndexed { i, o ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${rules.offWhat(o)} · ${offWhen(o)}", fontSize = 13.5.sp, modifier = Modifier.weight(1f))
            Small("✕") { onChange(rules.copy(offDays = rules.offDays.filterIndexed { j, _ -> j != i })) }
        }
    }
    Pill(tr("+ 못 하는 날 추가", "+ Add unavailable day"), { adding = true }, ghost = true)
    if (adding) OffDayDialog(rules, onSave = { onChange(rules.copy(offDays = rules.offDays + it)); adding = false }, onClose = { adding = false })
}

/** 못 하는 날 추가: 무엇(모든 운동·운동 하나) + 언제(반복: 요일·몇째 주 / 날짜: 시작~끝). */
@Composable
internal fun OffDayDialog(rules: Rules, onSave: (OffDay) -> Unit, onClose: () -> Unit) {
    val today = remember { LocalDate.now() }
    val whats: List<String?> = listOf<String?>(null) + rules.groups
    var what by remember { mutableStateOf(whats.firstOrNull { it == "헬스" } ?: whats.getOrNull(1)) }
    var byDate by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf(today.dayOfWeek) }
    var nth by remember { mutableStateOf(setOf<Int>()) }
    val dates = remember { (0L..180L).map { today.plusDays(it) } }
    var from by remember { mutableStateOf(today) }
    var to by remember { mutableStateOf(today) }
    val off = if (byDate) OffDay(what?.let { Target(group = it) }, from = from, to = maxOf(from, to))
    else OffDay(what?.let { Target(group = it) }, day, nth.sorted())
    AlertDialog(
        onDismissRequest = onClose,
        title = { DialogTitle(tr("못 하는 날 추가", "Add unavailable day")) },
        text = { Column { Column(Modifier.weight(1f, fill = false).heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
            Ask(tr("무엇을", "What"))
            Chips(whats, what, { it?.let(::shownName) ?: tr("모든 운동", "All workouts") }) { what = it }
            Ask(tr("언제", "When"))
            Chips(listOf(false, true), byDate, { if (it) tr("날짜로", "Dates") else tr("매주·매월 반복", "Repeats") }) { byDate = it }
            if (!byDate) {
                Ask(tr("요일", "Day"))
                Chips(DayOfWeek.entries.toList(), day, { dayName(it) }) { day = it }
                Ask(tr("몇째 주 (안 고르면 매주)", "Which week of the month (none = every week)"))
                MultiChips((1..5).toList(), nth, { NTH[it - 1] }) { nth = it }
            } else {
                Row(Modifier.padding(top = 8.dp)) {
                    Wheel(tr("시작", "From"), dates, from, { tr("${it.monthValue}/${it.dayOfMonth} ${dayName(it.dayOfWeek)}", "${dayName(it.dayOfWeek)} ${it.monthValue}/${it.dayOfMonth}") }, Modifier.weight(1f)) { from = it; if (to < it) to = it }
                    key(from) { Wheel(tr("끝", "To"), dates.filter { it >= from }, maxOf(from, to), { tr("${it.monthValue}/${it.dayOfMonth} ${dayName(it.dayOfWeek)}", "${dayName(it.dayOfWeek)} ${it.monthValue}/${it.dayOfMonth}") }, Modifier.weight(1f)) { to = it } }
                }
            }
            Hint(tr("이날엔 계획에 안 넣어요. 실제로 한 운동은 그대로 기록돼요", "Nothing is planned on these days. Workouts you actually do still count"))
        }
            Text("${rules.offWhat(off)} · ${offWhen(off)}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.ok, modifier = Modifier.padding(top = 12.dp))
        } },
        confirmButton = { TextButton({ onSave(off) }) { Text(tr("추가", "Add")) } },
        dismissButton = { TextButton(onClose) { Text(tr("닫기", "Close")) } },
    )
}

private val NTH get() = if (isKorean) listOf("첫째", "둘째", "셋째", "넷째", "다섯째") else listOf("1st", "2nd", "3rd", "4th", "5th")

// ---------- 작은 부품 ----------

@Composable
internal fun Ask(text: String) =
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))

@Composable
internal fun Hint(text: String) = Text(text, fontSize = 12.sp, color = C.sub, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))

/** 고르는 버튼: 안 고름 = 흰 바탕에 테두리, 고름 = 초록 */
@Composable
internal fun ChipBox(label: String, on: Boolean, modifier: Modifier = Modifier.padding(end = 6.dp, bottom = 6.dp), onClick: () -> Unit) = Text(
    label, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 1,
    color = if (on) Color.White else C.sub,
    modifier = modifier.clip(ITEM_SHAPE).background(if (on) C.ok else C.card).border(1.dp, if (on) C.ok else C.edge, ITEM_SHAPE)
        .selectable(on, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) =
    FlowRow { options.forEach { o -> ChipBox(label(o), o == selected) { onPick(o) } } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> MultiChips(options: List<T>, selected: Set<T>, label: (T) -> String, onChange: (Set<T>) -> Unit) =
    FlowRow { options.forEach { o -> ChipBox(label(o), o in selected) { onChange(if (o in selected) selected - o else selected + o) } } }

@Composable
internal fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth()) { ChipBox((if (on) "✓ " else "") + label, on) { onChange(!on) } }
