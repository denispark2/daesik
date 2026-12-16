package app.workoutplanner.planner

/** 운동 찾기·규칙 대상 맞추기·이름 (계획기·확인표·앱 화면이 같이 씀). */

/** id 로 운동 찾기. 목록에 없으면 이름 = id, 60분짜리 실내 운동으로 봄. */
fun Rules.def(id: String): ActivityDef = activities.firstOrNull { it.id == id } ?: ActivityDef(id, id)

fun Rules.groupOf(id: String): String = def(id).groupName

/** 이 운동(+부위)이 규칙 대상에 들어가는지. target.part 가 없으면 부위 상관없음. */
fun Rules.matches(t: Target, activity: String, part: String?): Boolean =
    (t.activity == null || t.activity == activity) &&
        (t.group == null || t.group == groupOf(activity)) &&
        (t.part == null || t.part == part)

fun Rules.matches(t: Target, s: PlannedSession) = matches(t, s.activity, s.part)

/** 사람이 읽는 이름: "헬스 하체", "수영", "하체". */
fun Rules.label(t: Target): String =
    listOfNotNull(t.activity?.let { def(it).name } ?: t.group, t.part).joinToString(tr(" ", " · ")) { shownName(it) }.ifEmpty { tr("운동", "Workout") }

val Rules.countRules: List<CountRule> get() = constraints.filterIsInstance<CountRule>()
val Rules.gapRules: List<GapRule> get() = constraints.filterIsInstance<GapRule>()
val Rules.excludeRules: List<ExcludeRule> get() = constraints.filterIsInstance<ExcludeRule>()
/** 쉬기 「모든 운동 → 모든 운동, 다음 날까지」 = 격일 */
internal val ExcludeRule.everyOtherDay: Boolean get() = first == ANY_WORKOUT && then == ANY_WORKOUT && days > 0

val Rules.alternateRules: List<AlternateRule> get() = constraints.filterIsInstance<AlternateRule>()

/** 주 최소 횟수가 있는 규칙 (진행 링·축하·최소 횟수 확인용). */
val Rules.minimumRules: List<CountRule> get() = countRules.filter { it.min > 0 }

/** 묶음 이름 목록 (운동 목록 순서). */
val Rules.groups: List<String> get() = activities.map { it.groupName }.distinct()

/** 워치 기록 종류(Health Connect 운동 종류 이름) → 운동 id. 여러 운동이 같은 종류면 목록에서 앞에 있는 것. */
fun Rules.activityForHealthType(type: String): String? = activities.firstOrNull { type in it.healthTypes }?.id

/**
 * 삼성헬스 기록 → 운동 id. 기록 제목이 운동 이름과 같으면 그 운동 (직접 추가한 운동), 아니면 종류로.
 * 종류로도 못 찾은 근력·기타 운동(삼성헬스 "기구 운동" 등. Health Connect 로 어떤 종류로 오는지 정해져 있지 않음)은
 * 근력 운동을 받는 운동(헬스)으로. 걷기 등은 null.
 */
fun Rules.activityForRecord(type: String?, title: String?): String? =
    title?.trim()?.takeIf { it.isNotEmpty() }?.let { t -> activities.firstOrNull { it.name.equals(t, ignoreCase = true) || shownName(it.name).equals(t, ignoreCase = true) }?.id }
        ?: type?.let(::activityForHealthType)
        ?: strengthFallback(type, title)

private val STRENGTH_LIKE = setOf("STRENGTH_TRAINING", "WEIGHTLIFTING", "CALISTHENICS", "HIGH_INTENSITY_INTERVAL_TRAINING", "OTHER_WORKOUT")
private val STRENGTH_WORDS = listOf("기구", "웨이트", "근력", "헬스", "덤벨", "바벨", "weight", "strength", "machine", "gym", "dumbbell", "barbell")

private fun Rules.strengthFallback(type: String?, title: String?): String? {
    val t = title.orEmpty().lowercase()
    if (type !in STRENGTH_LIKE && STRENGTH_WORDS.none { it in t }) return null
    return activities.firstOrNull { "STRENGTH_TRAINING" in it.healthTypes || "WEIGHTLIFTING" in it.healthTypes }?.id
}

/** 이보다 짧게는 안 넣음. 사용자가 더 짧게 정한 운동(예: 20분)은 그 시간 */
fun Rules.shortest(activity: String): Int = minOf(session.minMinutes, def(activity).minutes)

/** 짠 칸 만들기 (이름은 목록에서 복사). */
fun Rules.session(activity: String, start: java.time.LocalDateTime, minutes: Int, part: String? = null, fixed: Boolean = false, done: Boolean = false, note: String? = null) =
    PlannedSession(activity, start, minutes, part = part, fixed = fixed, done = done, note = note, name = def(activity).name)

// ---------- 편집 (첫 실행 질문·'내 규칙' 화면) ----------

/** 같은 id 가 있으면 바꾸고, 없으면 끝에 추가. */
fun Rules.upsertActivity(a: ActivityDef): Rules =
    if (activities.any { it.id == a.id }) copy(activities = activities.map { if (it.id == a.id) a else it })
    else copy(activities = activities + a)

/**
 * 운동 삭제 + 그 운동을 가리키는 것도 같이 정리: 그 운동 규칙·우선순위·채우는 순서·고정 일정.
 * 묶음 규칙(예: 수영 주 2회)은 묶음에 다른 운동이 남아 있으면 그대로 둠.
 */
fun Rules.removeActivity(id: String): Rules {
    val left = copy(activities = activities.filter { it.id != id })
    val groupsLeft = left.groups.toSet()
    fun alive(t: Target) = (t.activity == null || t.activity != id) && (t.group == null || t.group in groupsLeft)
    return left.copy(
        constraints = constraints.map { if (it is OrderRule) OrderRule(it.steps.filter(::alive)) else it }
            .filter { c -> c.targets.all(::alive) && (c !is OrderRule || c.steps.size > 1) },
        priority = priority.filter(::alive),
        fill = fill.copy(extraOrder = fill.extraOrder.filter { it != id }),
        fixed = fixed.filter { it.activity != id },
    )
}

/** 묶음(또는 운동+부위)의 주 최소 횟수 바꾸기. 0 이고 상한도 없으면 규칙을 뺌. */
fun Rules.withMinimum(t: Target, n: Int): Rules {
    val existing = countRules.firstOrNull { it.target == t }
    val others = constraints.filter { it !== existing }
    return when {
        existing != null && n <= 0 && existing.max == null -> copy(constraints = others)
        existing != null -> copy(constraints = constraints.map { if (it === existing) existing.copy(min = n) else it })
        n > 0 -> copy(constraints = constraints + CountRule(t, n))
        else -> this
    }
}

/**
 * 주 최소 횟수를 정했는데 우선순위에 칸이 없는 운동을 우선순위 맨 뒤에 넣음 (12/16 사용자 결정: 횟수를 정한 운동은 모두 그 횟수부터 채움).
 * 칸이 없으면 빈 날 채우기로만 들어가서, 다른 운동이 날을 다 쓰면 모자랐음 (헬스 4·러닝 2·수영 2 → 수영 1회).
 * 묶음 횟수는 그 묶음에서 계획할 수 있는 운동 하나로: 빈 시간 채우는 순서에 있는 것 먼저, 그다음 운동 목록 순서.
 * skip = 계획에 안 넣는 운동 (고정 일정 전용·기록만). 부위 횟수는 withPartCount 가 칸을 같이 넣음
 */
fun Rules.withRequired(skip: Set<String> = emptySet()): Rules {
    val able = (fill.extraOrder + activities.map { it.id }).distinct().filter { id -> id !in skip && activities.any { it.id == id } }
    var slots = priority
    minimumRules.map { it.target }.filter { it.part == null && it != ANY_WORKOUT }.forEach { t ->
        val covered = slots.any { s -> s.part == null && (s.activity?.let { matches(t, it, null) } ?: (s.group != null && s.group == t.group)) }
        if (!covered) able.firstOrNull { matches(t, it, null) }?.let { slots = slots + Target(activity = it) }
    }
    return if (slots == priority) this else copy(priority = slots)
}

/** 규칙 한 줄 설명 (화면용). */
fun Rules.describe(c: Constraint): String = when (c) {
    is CountRule -> Reasons.countRule(this, c)
    is GapRule -> Reasons.gapRule(this, c)
    is ExcludeRule -> Reasons.excludeRule(this, c)
    is AlternateRule -> Reasons.alternateRule(this, c)
    is OrderRule -> Reasons.orderRule(this, c)
}

private fun norm(t: String) = t.lowercase().filter { it.isLetterOrDigit() }

/** 삼성헬스 기록의 운동 이름들(제목·세부 종목) → 부위. 운동의 partHints 로 찾음. 못 찾으면 null */
fun Rules.partForRecord(activity: String?, names: List<String>): String? {
    val a = activities.firstOrNull { it.id == activity } ?: return null
    val got = names.map(::norm).filter { it.isNotEmpty() }
    return a.partHints.entries.firstOrNull { (_, hints) -> hints.any { h -> norm(h).let { n -> n.isNotEmpty() && got.any { n in it } } } }?.key
}

/**
 * 부위 번갈아 하기 규칙대로 안 한 칸의 부위를 정함. 한 칸(기록)은 그대로 두고 그 부위 다음부터.
 * 다른 부위(예: 하체)로 정해진 칸은 건드리지 않음. recent = 이번 주 전 기록. 돌려줄 때는 sessions 순서 그대로.
 */
fun Rules.alternate(sessions: List<PlannedSession>, recent: List<PlannedSession> = emptyList()): List<PlannedSession> {
    var out = sessions
    for (ar in alternateRules) {
        if (ar.parts.isEmpty()) continue
        val firstNew = out.filter { !it.done }.minOfOrNull { it.start }
        val past = (recent + out.filter { it.done }).filter { it.activity == ar.activity && it.part in ar.parts && (firstNew == null || it.start < firstNew) }
        var last = past.maxByOrNull { it.start }?.part
        val order = out.withIndex().sortedBy { it.value.start }
        val fixed = out.toMutableList()
        for ((i, s) in order) {
            if (s.activity != ar.activity) continue
            if (s.done) { if (s.part in ar.parts && (firstNew == null || s.start >= firstNew)) last = s.part; continue }
            if (s.part != null && s.part !in ar.parts) continue
            val next = last?.let { ar.parts[(ar.parts.indexOf(it) + 1) % ar.parts.size] } ?: s.part ?: ar.parts.first()
            fixed[i] = s.copy(part = next)
            last = next
        }
        out = fixed
    }
    return out
}
