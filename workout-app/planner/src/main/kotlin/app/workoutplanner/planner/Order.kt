package app.workoutplanner.planner

/** 운동 규칙 「순서」 하나와, 예전 규칙을 순서·쉬기 두 가지로 옮기기 (12/15 사용자 결정: 조건을 최대한 단순하게). */

/** 모든 운동을 가리키는 대상 (쉬기: 모든 운동 → 다음 날까지 = 격일) */
val ANY_WORKOUT = Target()

val Rules.order: OrderRule? get() = constraints.firstNotNullOfOrNull { it as? OrderRule }

/** 순서에 부위가 둘 이상 든 운동 → 그 부위들 (순서대로) */
internal val Rules.partCycles: Map<String, List<String>>
    get() = order?.steps.orEmpty().mapNotNull { s -> s.activity?.let { a -> s.part?.let { a to it } } }
        .groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }

/** 순서나 주 횟수로 나눠 계획하는 부위 (순서대로). 없으면 빈 목록 → 「부위 바꾸기」를 안 보임 */
fun Rules.plannedParts(activity: String): List<String> =
    (order?.steps.orEmpty() + countRules.map { it.target }).filter { it.activity == activity }.mapNotNull { it.part }.distinct()

/** 순서 바꾸기 (2개보다 적으면 지움). 순서에 새로 쓴 부위는 그 운동의 부위로도 넣음 */
fun Rules.withOrder(steps: List<Target>): Rules {
    val used = steps.mapNotNull { it.activity }.toSet()
    val others = constraints.filterNot { it is OrderRule || (it is AlternateRule && it.activity in used) }
    return copy(
        constraints = if (steps.size < 2) others else others + OrderRule(steps),
        activities = activities.map { a -> a.copy(parts = (a.parts + steps.filter { it.activity == a.id }.mapNotNull { it.part }).distinct()) },
    )
}

/** 부위 주 횟수 (딱 n회). 0 이면 정하지 않음. 순서 없이도 채워지게 우선순위에서 그 운동 바로 앞에 둠 */
fun Rules.withPartCount(t: Target, n: Int): Rules {
    val rest = copy(constraints = constraints.filterNot { it is CountRule && it.target == t }, priority = priority - t)
    if (n <= 0) return rest
    val i = rest.priority.indexOfFirst { it.activity == t.activity }
    return rest.copy(
        constraints = rest.constraints + CountRule(t, n, n),
        priority = rest.priority.toMutableList().apply { if (i < 0) add(t) else add(i, t) },
    )
}

/** 같은 뜻의 대상인지 (러닝 묶음과 러닝 운동처럼 적힌 모양만 다른 것도) */
fun Rules.sameTarget(a: Target, b: Target) = a == b || (a != ANY_WORKOUT && b != ANY_WORKOUT && label(a) == label(b))

/** 같은 운동 하루 한 번만은 앱 기본이라 따로 안 적어도 되는 쉬기인지 (수영 → 그날만 → 또 수영, 하체 → 그날만 → 등) */
fun Rules.builtIn(x: ExcludeRule): Boolean {
    fun group(t: Target) = t.group ?: t.activity?.let(::groupOf)
    return x.days == 0 && group(x.first) != null && group(x.first) == group(x.then)
}

/**
 * 예전 규칙을 새 모양으로: 부위 번갈아 하기 → 순서 (횟수를 정한 부위, 예: 하체도 뒤에 붙임),
 * 사이 간격 N시간 → 순서에 든 부위면 뺌(순서로 해결), 아니면 같은 운동 쉬기,
 * 앱 기본(같은 운동 하루 한 번만)과 같은 쉬기는 뺌. 이미 새 모양이면 그대로.
 */
fun Rules.simplified(): Rules {
    var r = this
    if (order == null) alternateRules.firstOrNull { it.parts.size > 1 }?.let { alt ->
        val counted = countRules.filter { it.min > 0 && it.target.activity == alt.activity }.mapNotNull { it.target.part }
        r = r.withOrder((alt.parts + counted).distinct().map { Target(activity = alt.activity, part = it) })
    }
    val inOrder = r.partCycles.flatMap { (a, parts) -> parts.map { Target(activity = a, part = it) } }
    val out = mutableListOf<Constraint>()
    r.constraints.forEach { c ->
        when {
            c !is GapRule -> out += c
            c.target in inOrder -> Unit
            r.excludeRules.none { it.first == c.target && it.then == c.target } -> out += ExcludeRule(c.target, c.target, ((c.hours + 12) / 24 - 1).coerceIn(0, 3))
        }
    }
    out.removeAll { it is ExcludeRule && r.builtIn(it) }
    return if (out == r.constraints) r else r.copy(constraints = out)
}
