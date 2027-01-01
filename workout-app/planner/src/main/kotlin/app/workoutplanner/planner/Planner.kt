package app.workoutplanner.planner

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** 주간 계획 짜기. AI 없이 규칙(제약 조건)만으로 배치. 운동 종류·규칙은 모두 Rules 데이터에서 옴. */
fun planWeek(request: PlanRequest): WeekPlan = Planner(request).plan()

/** 후보 칸. windowIndex = 그 요일 시간대 중 몇 번째(작을수록 먼저 씀). */
internal data class Slot(val session: PlannedSession, val windowIndex: Int)

/** 넣을 운동 하나 (+부위). */
private data class Item(val activity: String, val part: String? = null)

internal class Planner(private val req: PlanRequest) {
    private val r = req.rules
    private val logic = RuleLogic(r, req.weather)
    private val days: List<LocalDate> = (0L..6L).map { req.weekStart.plusDays(it) }
    /** 하루 2개를 되도록 피하는 날 (주말처럼 쓰는 공휴일은 뺌) */
    private val weekdays = days.filter(logic::weekday)
    private val done: List<PlannedSession> = req.done.map {
        val s = r.session(it.activity, it.start, it.recordedMinutes + r.recordPaddingMinutes, part = it.part, done = true)
        s.copy(record = it.record, name = it.name ?: s.name)
    }
    private val reasons = mutableListOf<String>()
    private val unmet = mutableListOf<UnmetRule>()
    private val skippedFixed = mutableListOf<Pair<PlannedSession, String>>()
    private var nodes = 0

    /** 평일 하루 2개를 지금 몇 번까지 봐줄지. 0번부터 짜 보고 횟수를 못 채울 때만 늘림 (12/15 사용자 결정: 주중 2회는 최대한 피함) */
    private var doubleLimit = r.day.weekdayDoubleMaxPerWeek

    /** 순서에 부위가 여럿 든 운동 (예: 헬스 → 가슴·팔, 등, 하체) */
    private val cycles = r.partCycles

    /** 부위를 모두 순서대로 정하는 중인지. 다른 조건 때문에 안 되면 false = 횟수를 정한 부위(하체)는 자리를 따로 찾고 나머지만 순서대로 */
    private var byOrder = cycles.isNotEmpty()

    private fun inWeek(d: LocalDate) = d in days
    private fun weekDone() = done.filter { inWeek(it.date) }

    fun plan(): WeekPlan {
        // ① 고정 일정 (강습 등)
        var placed = req.keep + placeFixed().filter { f -> req.keep.none { it.date == f.date && it.activity == f.activity && it.fixed } }

        // ② 최소 횟수 (우선순위 목록 순서대로)
        placed = placeMinimums(placed)

        // ③·④ 빈 시간 채우기 (채우는 순서 목록대로)
        placed = fillExtras(placed)
        placed = followOrder(placed)
        val orderKept = (byOrder || cycles.isEmpty()) && orderBreaks(placed).isEmpty()
        placed = withParts(placed)
        doubleLimit = r.day.weekdayDoubleMaxPerWeek // 못 넣은 이유는 원래 한도로 봄
        // 부위 번갈아 하기 (가슴·팔 → 등 …): 넣은 칸의 부위를 기록 다음 차례로
        // 지금 하는 중인 칸(keep)은 부위를 안 바꾸고, 그 다음 칸부터 이어서 번갈아
        val rest = placed.drop(req.keep.size)
        placed = req.keep + r.alternate(done + req.keep.map { it.copy(done = true) } + rest, req.recent).filter { !it.done }
        recordUnmet(placed)

        weatherReasons(placed)
        req.previous?.let { diffReasons(it, placed) }

        val all = (done.filter { inWeek(it.date) } + placed).sortedBy { it.start }
        val checks = Checker(req, logic, days, req.recent + done + placed, unmet, skippedFixed, orderKept).run()
        return WeekPlan(req.weekStart, all, checks, reasons.toList(), unmet.toList())
    }

    // ---------- ① 고정 일정 ----------

    private fun placeFixed(): List<PlannedSession> {
        val placed = mutableListOf<PlannedSession>()
        for (f in r.fixed) {
            val date = days.firstOrNull { it.dayOfWeek == f.day } ?: continue
            if (f.from != null && date < f.from) continue
            val s = r.session(f.activity, date.atTime(f.start), f.minutes, fixed = true, note = f.label)
            if (req.replanFrom != null && s.start < req.replanFrom) continue
            if (done.any { it.date == date && it.activity == f.activity }) continue
            val closure = logic.offDay(f.activity, date) ?: logic.facility(f.activity)?.let { logic.facilityClosure(it, date) }
            val blackout = logic.blackoutAt(s.start, s.end)
            val why = when {
                closure != null -> "$closure"
                blackout != null -> tr("예외 일정(${blackout.label})과 겹침", "overlaps blocked time (${blackout.label})")
                // 고정 일정은 모든 운동 규칙보다 우선 → 휴장·예외 일정만 아니면 넣음
                else -> null
            }
            if (why != null) {
                skippedFixed += s to why
                reasons += Reasons.fixedSkipped(s, why)
            } else {
                placed += s
            }
        }
        return placed
    }

    // ---------- ② 최소 횟수 ----------

    /** 우선순위 칸이 가리키는 운동. 운동 없이 묶음만 적었으면 그 묶음의 첫 운동. */
    private fun itemOf(t: Target): Item? {
        val a = t.activity ?: r.activities.firstOrNull { t.group == null || it.groupName == t.group }?.id ?: return null
        return Item(a, t.part)
    }

    /**
     * 우선순위 순서대로 모자란 만큼 넣을 운동 목록.
     * 칸마다 부위가 같은 최소 횟수 규칙 중 가장 많이 모자란 만큼 (예: 하체 칸 = 하체 규칙, 헬스 칸 = 헬스 규칙 - 앞에서 넣은 하체).
     * caps: 그 운동을 최대 몇 개까지 (못 넣어서 뺀 것)
     */
    private fun buildItems(have: List<PlannedSession>, caps: Map<Item, Int>): List<Item> {
        val items = mutableListOf<Item>()
        for (t in r.priority) {
            val item = itemOf(t) ?: continue
            if (item in items) continue
            val counted = have.map { it.activity to it.part } + items.map { it.activity to it.part }
            val need = r.minimumRules
                .filter { it.target.part == item.part && r.matches(it.target, item.activity, item.part) }
                .maxOfOrNull { rule -> rule.min - counted.count { (a, p) -> r.matches(rule.target, a, p) } } ?: 0
            repeat(minOf(need.coerceAtLeast(0), caps[item] ?: Int.MAX_VALUE)) { items += item }
        }
        return items
    }

    private fun placeMinimums(base: List<PlannedSession>): List<PlannedSession> {
        val have = weekDone() + base
        val caps = mutableMapOf<Item, Int>()

        // 후보 칸이 아예 없는 운동은 먼저 뺌 (못 채운 건 recordUnmet 이 이유를 남김)
        var items = buildItems(have, caps)
        while (true) {
            val blocked = items.distinct().filter { it !in caps && candidates(it.activity, it.part).all { s -> weatherBlocked(s) } }
            if (blocked.isEmpty()) break
            blocked.forEach { caps[it] = 0 }
            items = buildItems(have, caps)
        }

        // 피할 시간(날씨)은 다른 시간이 없을 때만, 적게 쓰는 안부터
        // 피할 시간을 다 써도(가장 느슨) 안 되면 더 줄여 봐야 안 됨 → 한 번만 찾고 넘어감 (12/04: 느림)
        fun trySearch(list: List<Item>): List<PlannedSession>? {
            val max = r.day.weekdayDoubleMaxPerWeek
            doubleLimit = max
            val modes = (if (cycles.isEmpty()) listOf(false) else listOf(true, false)).filter {
                byOrder = it
                searchWide(list, base, avoidBudget = list.size) != null
            }
            // 날씨를 덜 어기는 안이 먼저, 같으면 순서를 지키는 안, 그다음 평일 하루 2개가 적은 안
            for (avoid in 0..list.size) for (mode in modes) {
                byOrder = mode
                for (doubles in 0 until max) {
                    doubleLimit = doubles
                    search(list, base, avoid, onePerWindow = true)?.let { return it }
                }
                doubleLimit = max
                searchWide(list, base, avoid)?.let { return it }
            }
            return null
        }
        var result = trySearch(items)
        // 다 못 넣으면 우선순위 뒤쪽(기본 순서면 실내 운동)부터 하나씩 뺌 (12/04 사용자 결정 "실내부터 빼"). 부위 칸을 빼면 넓은 규칙(예: 헬스 횟수)은 일반 칸으로 채움
        while (result == null && items.isNotEmpty()) {
            val kind = items.last()
            caps[kind] = items.count { it == kind } - 1
            items = buildItems(have, caps)
            result = trySearch(items)
        }
        val out = result ?: base
        out.filter { !it.done && !it.fixed }.forEach { s ->
            val h = logic.hits(s.activity, s.start, s.end)
            if (h.avoidCount > 0) reasons += Reasons.avoided(s, h.avoid.map { it.first })
        }
        return out
    }

    /** 다른 운동과 상관없이 날씨 등 '절대 안 함' 조건만으로도 안 되는 칸인지 */
    private fun weatherBlocked(slot: Slot) = forbidden(slot) != null

    private fun forbidden(slot: Slot) = logic.hits(slot.session.activity, slot.session.start, slot.session.end).forbidden

    /** 사이 간격 규칙이 걸린 운동 (서로 멀리 떨어뜨림). */
    private fun spreadRules(item: Item) = r.gapRules.filter { r.matches(it.target, item.activity, item.part) }

    /** 시간대마다 한 칸씩만 먼저 보고(요일 조합을 빠짐없이 봄), 없으면 모든 시각을 봄 */
    private fun searchWide(items: List<Item>, base: List<PlannedSession>, avoidBudget: Int): List<PlannedSession>? =
        search(items, base, avoidBudget, onePerWindow = true) ?: search(items, base, avoidBudget, onePerWindow = false)

    /**
     * onePerWindow: 같은 날 같은 시간대에서는 지금 가장 좋은 칸 하나만 봄. 주말처럼 긴 시간대에서 시각만 바꿔 보다가
     * 칸 수 한도에 걸려 되는 계획을 놓치던 것 (12/15: 평일 2개 0번이면 러닝을 일요일로 옮기는 안을 못 찾음)
     */
    private fun search(wanted: List<Item>, base: List<PlannedSession>, avoidBudget: Int, onePerWindow: Boolean): List<PlannedSession>? {
        nodes = 0
        // 순서대로면 부위는 자리를 다 잡은 뒤 앞에서부터 정함
        val items = if (byOrder) wanted.map { if (it.part in cycles[it.activity].orEmpty()) it.copy(part = null) else it } else wanted
        val cache = items.distinct().associateWith { candidates(it.activity, it.part) }
        val slotDays = cache.values.flatten().map { it.session.date }.toSet()
        val freeDays = cache.entries.groupBy({ r.groupOf(it.key.activity) }, { it.value }).mapValues { (_, l) -> l.flatten().map { it.session.date }.toSet() }
        fun dfs(i: Int, placed: List<PlannedSession>): List<PlannedSession>? {
            if (i == items.size) return placed.takeIf { partsFit(it) }
            if (++nodes > NODE_LIMIT) return null
            // 남은 날에 들어갈 자리가 남은 운동 수보다 적으면 더 볼 필요 없음 (12/04: 주 중간에 짤 때 느림)
            if (items.size - i > capacity(slotDays, placed)) return null
            // 같은 운동은 하루 한 번 → 그 운동을 아직 안 한 날보다 많이 남았으면 안 됨
            val left = items.subList(i, items.size).groupingBy { r.groupOf(it.activity) }.eachCount()
            if (left.any { (g, n) -> n > freeDays.getValue(g).count { d -> (done + placed).none { it.date == d && r.groupOf(it.activity) == g } } }) return null
            val item = items[i]
            // 같은 운동은 시간순으로만 (중복 탐색 줄임). 사이 간격 규칙이 있는 운동은 서로 멀리 두려고 순서 제한 없음
            val prevSame = if (spreadRules(item).isNotEmpty()) null
            else (0 until i).lastOrNull { items[it] == item }?.let { placed[base.size + it] }
            val opts = cache.getValue(item)
                .filter { prevSame == null || it.session.start > prevSame.start }
                .filter { violation(it.session, placed, avoidBudget) == null }
                .sortedWith(preference(item, placed))
                .let { l -> if (onePerWindow) l.distinctBy { it.session.date to it.windowIndex } else l }
            for (o in opts) dfs(i + 1, placed + o.session)?.let { return it }
            return null
        }
        return dfs(0, base)
    }

    /**
     * 더 넣을 수 있는 운동 수의 상한 (하루 최대 개수·평일 2개 주 N회만 봄. 실제로는 이보다 적을 수 있음).
     * slotDays: 후보 칸이 하나라도 있는 날 (지난 날·휴장 날은 0)
     */
    private fun capacity(slotDays: Set<LocalDate>, placed: List<PlannedSession>): Int {
        val all = done + placed
        val max = r.day.maxSessions
        fun load(d: LocalDate) = all.count { it.date == d }
        var total = 0
        val extras = mutableListOf<Int>()
        var doublesUsed = 0
        for (d in days) {
            val l = load(d)
            if (d in weekdays && l >= 2) doublesUsed++
            if (d !in slotDays) continue
            val room = (max - l).coerceAtLeast(0)
            if (d !in weekdays) { total += room; continue }
            if (l >= 2) { total += room; continue }
            if (l == 0 && room > 0) total += 1
            extras += (max - maxOf(l, 1)).coerceAtLeast(0)
        }
        val left = (doubleLimit - doublesUsed).coerceAtLeast(0)
        return total + extras.sortedDescending().take(left).sum()
    }

    /** 먼저 쓸 시각이 있으면 시간대 순서는 안 보고 그 시각에 가까운 칸부터 (12/14). 없으면 시간대 순서 → 이른 칸 */
    private fun windowRank(s: Slot): Int = if (logic.preferredFor(s.session.date) != null) 0 else s.windowIndex

    private fun timeRank(s: Slot): Int {
        val t = s.session.start.toLocalTime().toSecondOfDay() / 60
        val p = logic.preferredFor(s.session.date)?.let { it.toSecondOfDay() / 60 } ?: return t
        // 같은 거리면 이른 칸
        return abs(t - p) * 2 + if (t > p) 1 else 0
    }

    /**
     * 같은 운동끼리 띄울 날수에서 모자란 만큼 (주 2회 = 3일: 월·목, 3~4회 = 2일: 월·수·금). 지난주 기록·고정 일정과도 띄움.
     * 고른 횟수만큼만 넣을 때만 봄 (12/15 사용자 결정). 빈 날을 채우는 예전 규칙은 어차피 매일 차서 그대로
     */
    private fun crowding(item: Item, placed: List<PlannedSession>): (Slot) -> Long {
        if (r.fill.used) return { 0L }
        val times = r.minimumRules.filter { r.matches(it.target, item.activity, item.part) }.maxOfOrNull { it.min } ?: return { 0L }
        val apart = Math.round(7.0 / times).coerceAtMost(3)
        val same = (req.recent + done + placed).filter { r.groupOf(it.activity) == r.groupOf(item.activity) }.map { it.date }
        return { s -> same.minOfOrNull { abs(ChronoUnit.DAYS.between(it, s.session.date)) }?.let { (apart - it).coerceAtLeast(0) } ?: 0L }
    }

    private fun preference(item: Item, placed: List<PlannedSession>): Comparator<Slot> {
        val all = done + placed
        fun load(s: Slot) = all.count { it.date == s.session.date }
        val crowded = crowding(item, placed)
        val byDefault = compareBy<Slot>({ load(it) }, { crowded(it) }, { it.session.date }, { windowRank(it) }, { timeRank(it) })
        // 피할 조건이 적은 칸 → 덜 나쁜 칸 먼저
        fun hits(s: Slot) = logic.hits(s.session.activity, s.session.start, s.session.end)
        val avoidFirst = compareBy<Slot>({ hits(it).avoidCount }, { hits(it).badness })
        val spread = spreadRules(item)
        return avoidFirst then when {
            // 실외 운동은 같은 날이면 더 따뜻한 때
            logic.isOutdoor(item.activity) -> compareBy<Slot>(
                { load(it) },
                { crowded(it) },
                { it.session.date },
                { -(logic.minTemp(it.session.start, it.session.end) ?: Double.NEGATIVE_INFINITY) },
                { windowRank(it) },
                { timeRank(it) },
            )
            spread.isNotEmpty() -> {
                val sameDays = all.filter { s -> spread.any { r.matches(it.target, s) } }.map { it.date }
                compareBy<Slot>(
                    { load(it) },
                    // 간격 규칙이 있는 운동 날은 서로 멀리
                    { s -> -(sameDays.minOfOrNull { abs(ChronoUnit.DAYS.between(it, s.session.date)) } ?: 0L) },
                    { it.session.date },
                    { windowRank(it) },
                    { timeRank(it) },
                )
            }
            else -> byDefault
        }
    }

    private fun recordUnmet(placed: List<PlannedSession>) {
        val have = weekDone() + placed
        for (c in r.minimumRules) {
            val count = have.count { r.matches(c.target, it) }
            if (count >= c.min) continue
            unmet += UnmetRule(Reasons.countRule(r, c), Reasons.unmetCount(r.label(c.target), c.min, count, diagnose(c.target, placed)))
        }
    }

    /** 규칙 대상의 대표 운동: 채우는 순서·우선순위·운동 목록 순으로 첫 번째. */
    private fun representative(t: Target): String? =
        (r.fill.extraOrder + r.priority.mapNotNull { it.activity } + r.activities.map { it.id })
            .firstOrNull { r.matches(t.copy(part = null), it, null) }

    private fun diagnose(t: Target, placed: List<PlannedSession>): String {
        val act = representative(t) ?: return tr("운동 목록에 없음", "not in your workout list")
        val offs = days.mapNotNull { logic.offDay(act, it) }
        if (offs.size == days.size) return offs.distinct().joinToString(", ")
        val fac = logic.facility(act)
        if (fac != null) {
            val closures = days.mapNotNull { logic.facilityClosure(fac, it) }
            if (closures.size == days.size) return "${closures.distinct().joinToString(", ")}"
        }
        val slots = candidates(act, t.part)
        if (slots.isEmpty()) return tr("운동 가능한 시간이 없음", "no available time")
        if (slots.all { forbidden(it) != null }) {
            val what = slots.mapNotNull { forbidden(it) }.distinct().joinToString(listSep)
            return tr("운동 가능한 시간이 모두 $what 예보 (실외 운동 조건이 우선)", "bad forecast at every available time: $what")
        }
        // 12/14: 일부만 비·눈 예보면 날씨를 피한 날이 왜 막혔는지도 같이 (예: 수영 강습 날만 맑은데 하루 최대 개수에 걸림)
        val wet = slots.mapNotNull { forbidden(it) }
        if (wet.isNotEmpty()) {
            val dry = slots.filter { forbidden(it) == null }
            val why = dry.mapNotNull { violation(it.session, placed, Int.MAX_VALUE) }.map(::ruleWord).distinct().joinToString(listSep)
                .ifEmpty { tr("다른 운동 조건", "other rules") }
            val dates = dry.map { it.session.date }.distinct()
            val shown = dates.take(3).joinToString(listSep) { Reasons.day(it) } + if (dates.size > 3) tr(" 등", " etc.") else ""
            return tr(
                "${wet.distinct().joinToString(listSep)} 예보를 피한 날($shown)은 $why 때문에 못 넣음",
                "days without ${wet.distinct().joinToString(listSep)} in the forecast ($shown) conflict with $why",
            )
        }
        return tr("하루 최대 개수·운동 사이 간격·운동 조건과 겹침", "conflicts with your daily limit, rest time or other rules")
    }

    /** violation() 이 돌려준 짧은 이름 → 화면 문장 */
    private fun ruleWord(v: String): String = when (v) {
        "하루 최대" -> tr("하루 최대 ${r.day.maxSessions}개", "the daily limit of ${r.day.maxSessions}")
        "간격" -> r.day.minGapMinutes.let { m -> if (m % 60 == 0) tr("운동 사이 ${m / 60}시간", "${m / 60}h between workouts") else tr("운동 사이 ${m}분", "${m} min between workouts") }
        "같은 운동" -> tr("같은 운동 하루 한 번만", "one of each workout a day")
        "평일 2개" -> tr("평일 하루 2개는 주 ${r.day.weekdayDoubleMaxPerWeek}번까지", "2 workouts on a weekday at most ${r.day.weekdayDoubleMaxPerWeek}× a week")
        else -> v
    }

    // ---------- ③·④ 빈 시간 채우기 ----------

    private fun fillExtras(base: List<PlannedSession>): List<PlannedSession> {
        val placed = base.toMutableList()
        val cache = r.fill.extraOrder.distinct().associateWith { candidates(it, null) }
        val limit = minOf(r.fill.extraUpToPerDay, r.day.maxSessions)
        for (date in days) {
            while ((done + placed).count { it.date == date } < limit) {
                val pick = r.fill.extraOrder.firstNotNullOfOrNull { act ->
                    cache.getValue(act)
                        .filter { it.session.date == date && violation(it.session, placed, avoidBudget = 0) == null }
                        .sortedWith(preference(Item(act), placed))
                        .firstOrNull { partsFit(placed + it.session) }
                } ?: break
                placed += pick.session
            }
        }
        return placed
    }

    // ---------- 순서 ----------

    /**
     * 부위가 안 정해진 칸에 순서대로 부위를 넣음. 마지막으로 한 부위 다음부터, 주 최대 횟수를 채운 부위는 건너뜀.
     * byOrder 가 아니면 횟수를 정한 부위는 이미 자리가 정해져 있으므로 나머지 부위만 돌아감.
     */
    private fun withParts(placed: List<PlannedSession>): List<PlannedSession> {
        if (cycles.isEmpty()) return placed
        val out = placed.toMutableList()
        for ((activity, all) in cycles) {
            val parts = if (byOrder) all else all.filter { p -> r.countRules.none { it.target.part == p && r.matches(it.target, activity, p) } }
            if (parts.isEmpty()) continue
            val at = turns.getOrPut(activity to parts) { turnAfterDone(activity, parts) }.copy()
            for (i in out.indices.filter { out[it].activity == activity && it >= req.keep.size }.sortedBy { out[it].start }) {
                if (out[i].part != null) continue
                val next = at.coming().firstOrNull { p -> !full(activity, p, out) } ?: continue
                out[i] = out[i].copy(part = next)
                at.go(next)
            }
        }
        return out
    }

    /** 부위 순서에서 지금 자리. ahead = 계획과 다르게 먼저 해 둔 부위 → 그 차례가 오면 한 번 건너뜀 */
    private data class Turn(val parts: List<String>, var last: String? = null, var ahead: Set<String> = emptySet()) {
        private fun after() = (last?.let { parts.indexOf(it) + 1 } ?: 0).let { from -> parts.indices.map { parts[(from + it) % parts.size] } }
        /** 다음에 할 부위부터 차례대로. 먼저 해 둔 부위는 뒤로, 방금 한 부위는 맨 뒤 (같은 부위가 연달아 안 나오게) */
        fun coming() = after().sortedBy { if (it == last) 2 else if (it in ahead) 1 else 0 }
        /** part 를 함: 그 사이에 건너뛴 '먼저 해 둔 부위'는 이제 다 쓴 것 */
        fun go(part: String) {
            if (ahead.isNotEmpty()) ahead = ahead - after().let { it.take(it.indexOf(part) + 1) }.toSet()
            last = part
        }
    }
    private val turns = mutableMapOf<Pair<String, List<String>>, Turn>()

    /**
     * 지금까지 한 것으로 본 순서의 자리 (12/21 사용자 결정: 못 한 부위를 안 건너뜀).
     * - 주 횟수를 채우려고 차례보다 먼저 한 부위(하체)는 안 셈 → 가슴·팔, (등 대신 다른 운동), 하체 다음은 못 한 등
     * - 「부위 바꾸기」로 고친 것이 차례와 다르면 먼저 해 둔 것으로 봄 → 가슴·팔 날에 등을 했으면 다음은 가슴·팔, 그다음은 하체
     */
    private fun turnAfterDone(activity: String, parts: List<String>): Turn {
        val at = Turn(parts)
        (req.recent + done + req.keep).filter { it.activity == activity && it.part in parts }.sortedBy { it.start }.forEach { s ->
            val part = s.part!!
            val slot = s.record?.slot?.part
            val swapped = s.record?.picked != null && part != slot
            // 앞 기록이 없으면 원래 칸 부위가 차례였던 것으로 봄
            if (at.last == null && swapped && slot in parts) at.last = parts[(parts.indexOf(slot) + parts.size - 1) % parts.size]
            when {
                at.last == null || part == at.coming().first() -> at.go(part)
                swapped -> at.ahead += part
                r.minimumRules.any { it.target.part == part && r.matches(it.target, s) } -> Unit
                else -> at.go(part)
            }
        }
        return at
    }

    /** 이 부위가 주 최대 횟수를 다 채웠는지 */
    private fun full(activity: String, part: String?, placed: List<PlannedSession>) = r.countRules.any { c ->
        c.max != null && c.target.part != null && r.matches(c.target, activity, part) && (weekDone() + placed).count { r.matches(c.target, it) } >= c.max
    }

    /** 순서대로 부위를 정했을 때 쉬기·간격·부위 최소 횟수를 지키는지 */
    private fun partsFit(placed: List<PlannedSession>): Boolean {
        if (!byOrder) return true
        val named = withParts(placed)
        val all = req.recent + done + named
        if (named.any { s -> !s.fixed && s.part != null && restRule(s, all) != null }) return false
        return r.minimumRules.filter { it.target.part != null && it.target.part in cycles[it.target.activity].orEmpty() }
            .all { c -> (weekDone() + named).count { r.matches(c.target, it) } >= c.min }
    }

    /** 순서에 서로 다른 운동이 섞였을 때(예: 헬스 → 러닝) 순서에서 벗어난 자리들 (몇 번째 칸인지). 그 칸에 못 하는 운동·이번 주 칸이 더 없는 운동을 건너뛴 건 안 셈 */
    private fun orderBreaks(placed: List<PlannedSession>): List<Int> {
        val steps = r.order?.steps.orEmpty()
        if (steps.mapNotNull { it.activity }.distinct().size < 2) return emptyList()
        val named = withParts(placed)
        fun fits(t: Target, s: PlannedSession) = t.activity == s.activity && (t.part == null || s.part == null || t.part == s.part)
        fun inOrder(s: PlannedSession) = !s.fixed && steps.any { it.activity == s.activity }
        val line = named.drop(req.keep.size).filter(::inOrder).sortedBy { it.start }
        var at = (req.recent + done + req.keep).filter(::inOrder).maxByOrNull { it.start }?.let { s -> steps.indexOfLast { fits(it, s) } } ?: -1
        val breaks = mutableListOf<Int>()
        line.forEachIndexed { i, s ->
            for (k in 1..steps.size) {
                val step = steps[(at + k) % steps.size]
                if (fits(step, s)) { at = (at + k) % steps.size; break }
                val left = line.drop(i + 1).any { it.activity == step.activity }
                if (left && !full(step.activity.orEmpty(), step.part, named.filter { it.start < s.start }) && slotFor(step.activity.orEmpty(), s, named - s) != null) breaks += i
            }
        }
        return breaks
    }

    /** at 칸 자리에 activity 를 대신 넣을 수 있는 칸 (같은 날, 되도록 같은 시각). 없으면 null */
    private fun slotFor(activity: String, at: PlannedSession, others: List<PlannedSession>, part: String? = null): PlannedSession? {
        val avoided = others.count { !it.done && !it.fixed && logic.hits(it.activity, it.start, it.end).avoidCount > 0 }
        return slots.getOrPut(activity) { candidates(activity, null) }.map { it.session.copy(part = part) }.filter { it.date == at.date }
            .sortedBy { abs(ChronoUnit.MINUTES.between(it.start, at.start)) }
            .firstOrNull { violation(it, others, avoidBudget = avoided) == null }
    }
    private val slots = mutableMapOf<String, List<Slot>>()

    /**
     * 서로 다른 운동이 섞인 순서: 이미 잡은 칸끼리 운동을 맞바꿔 앞에서부터 순서에 맞춤 (다른 조건을 어기는 맞바꿈은 안 함).
     * 끝까지 못 맞추면 가장 덜 벗어난 안
     */
    private fun followOrder(start: List<PlannedSession>): List<PlannedSession> {
        var now = start
        var breaks = orderBreaks(now)
        var answer = now to breaks.size
        while (breaks.isNotEmpty()) {
            val free = now.indices.filter { it >= req.keep.size && !now[it].fixed }
            var best: List<PlannedSession>? = null
            for (i in free) for (j in free) {
                if (i >= j || now[i].activity == now[j].activity) continue
                val others = now.filterIndexed { k, _ -> k != i && k != j }
                val a = slotFor(now[j].activity, now[i], others, now[j].part) ?: continue
                val b = slotFor(now[i].activity, now[j], others + a, now[i].part) ?: continue
                val next = now.toMutableList().also { it[i] = a; it[j] = b }
                val n = orderBreaks(next)
                val better = (n.firstOrNull() ?: Int.MAX_VALUE).compareTo(breaks.firstOrNull() ?: Int.MAX_VALUE).let { it > 0 || (it == 0 && n.size < breaks.size) }
                if (better && partsFit(next)) { breaks = n; best = next }
            }
            now = best ?: break
            if (breaks.size < answer.second) answer = now to breaks.size
        }
        return answer.first
    }

    // ---------- 후보 칸 만들기 ----------

    internal fun candidates(a: String, part: String?): List<Slot> {
        val ar = logic.activityRule(a)
        val fac = logic.facility(a)
        return days.flatMap { date ->
            if (logic.offDay(a, date) != null) return@flatMap emptyList()
            if (fac != null && logic.facilityClosure(fac, date) != null) return@flatMap emptyList()
            logic.windowsFor(date).flatMapIndexed { wi, w ->
                var segs: List<Span> = listOf(date.atTime(w.start) to date.atTime(w.end))
                r.exceptions.forEach { segs = RuleLogic.subtract(segs, it.start to it.end) }
                req.replanFrom?.let { f -> segs = RuleLogic.subtract(segs, LocalDateTime.MIN to f) }
                if (fac != null) {
                    segs = RuleLogic.intersect(segs, date.atTime(fac.open.start) to date.atTime(fac.open.end))
                    fac.closedTimes.forEach { segs = RuleLogic.subtract(segs, date.atTime(it.start) to date.atTime(it.end)) }
                }
                segs.flatMap { (s, e) -> slotsIn(s, e, ar, fac, wi, part) }
            }
        }
    }

    private fun slotsIn(
        s: LocalDateTime, e: LocalDateTime, ar: ActivityDef, fac: Facility?, wi: Int, part: String?,
    ): List<Slot> {
        val len = ChronoUnit.MINUTES.between(s, e).toInt()
        val d = minOf(ar.minutes, len)
        if (d < r.shortest(ar.id)) return emptyList()
        val step = if (fac?.startOnTheHour == true) 60 else r.slotStepMinutes
        val dayStart = s.toLocalDate().atStartOfDay()
        val fromMidnight = ChronoUnit.MINUTES.between(dayStart, s)
        // 시작은 step 단위로 맞춤 (12/04 집 확인: 지금 시각 19:39 에 시작하던 것)
        var t = dayStart.plusMinutes(((fromMidnight + step - 1) / step) * step)
        val out = mutableListOf<Slot>()
        while (!t.plusMinutes(d.toLong()).isAfter(e)) {
            out += Slot(r.session(ar.id, t, d, part = part), wi)
            t = t.plusMinutes(step.toLong())
        }
        return out
    }

    // ---------- 제약 확인 ----------

    /** 이 운동을 넣으면 깨지는 규칙 (없으면 null). */
    internal fun violation(s: PlannedSession, placed: List<PlannedSession>, avoidBudget: Int): String? {
        val all = done + placed
        val sameDay = all.filter { it.date == s.date }
        run {
            if (sameDay.size >= r.day.maxSessions) return "하루 최대"
            // 같은 운동은 하루 한 번만: 설정이 아니라 앱 기본 (12/15 사용자 결정). 강습·자유수영처럼 묶음이 같으면 같은 운동
            if (sameDay.any { r.groupOf(it.activity) == r.groupOf(s.activity) }) return "같은 운동"
            for (o in sameDay) {
                val gap = r.day.minGapMinutes.toLong()
                val okGap = if (o.start <= s.start) !s.start.isBefore(o.end.plusMinutes(gap))
                else !o.start.isBefore(s.end.plusMinutes(gap))
                if (!okGap) return "간격"
            }
            if (s.date in weekdays && sameDay.size + 1 >= 2) {
                val withS = all + s
                val doubles = weekdays.count { d -> withS.count { it.date == d } >= 2 }
                if (doubles > doubleLimit) return "평일 2개"
            }
        }
        for (c in r.countRules) {
            val max = c.max ?: continue
            if (r.matches(c.target, s) && all.count { r.matches(c.target, it) && inWeek(it.date) } + 1 > max) return "${r.label(c.target)} 최대"
        }
        restRule(s, req.recent + all)?.let { return it }
        val h = logic.hits(s.activity, s.start, s.end)
        h.forbidden?.let { return it }
        if (h.avoidCount > 0) {
            val used = placed.count { !it.done && !it.fixed && logic.hits(it.activity, it.start, it.end).avoidCount > 0 }
            if (used >= avoidBudget) return h.avoid.first().first
        }
        return null
    }

    /** 사이 간격·쉬기에 걸리면 그 규칙 이름 (지난주 기록도 봄: 일요일 하체 → 월요일 러닝) */
    private fun restRule(s: PlannedSession, all: List<PlannedSession>): String? {
        for (g in r.gapRules) {
            if (r.matches(g.target, s) && all.any { it !== s && r.matches(g.target, it) && RuleLogic.tooClose(it, s, g.hours.toLong()) }) {
                return "${r.label(g.target)} 간격"
            }
        }
        for (x in r.excludeRules) {
            if (RuleLogic.excluded(r, x, s, all)) return Reasons.excludeRule(r, x)
        }
        return null
    }

    // ---------- 바꾼 이유 문장 ----------

    private fun weatherReasons(placed: List<PlannedSession>) {
        val outdoor = r.activities.filter { it.outdoor }
        if (outdoor.isEmpty() || !r.weather.used) return
        val rainDays = outdoor.flatMap { a ->
            candidates(a.id, null).filter { logic.hasPrecip(it.session.start, it.session.end) }.map { it.session.date }
        }.distinct().sorted()
        if (rainDays.isNotEmpty() && r.weather.precipitation != Severity.IGNORE) reasons += Reasons.rainDays(rainDays, outdoor.map { shownName(it.name) })
        val ids = outdoor.map { it.id }.toSet()
        placed.filter { !it.done && it.activity in ids && logic.weatherMissing(it.start, it.end) }
            .forEach { reasons += Reasons.weatherMissing(it) }
    }

    private fun diffReasons(previous: List<PlannedSession>, placed: List<PlannedSession>) {
        fun key(s: PlannedSession) = Triple(s.activity, s.start, s.part)
        val from = req.replanFrom
        val prev = previous.filter { !it.done && (from == null || it.start >= from) && inWeek(it.date) }
        val now = placed.filter { !it.done && req.keep.none { k -> key(k) == key(it) } }
        val nowKeys = now.map(::key).toSet()
        val prevKeys = prev.map(::key).toSet()
        prev.filter { key(it) !in nowKeys }.forEach { reasons += Reasons.removed(it) }
        now.filter { key(it) !in prevKeys }.forEach { reasons += Reasons.added(it) }
    }

    companion object {
        /** 탐색 칸 수 한도. 테스트에서 성공한 탐색은 최대 약 1,000칸 → 5배 여유 (12/04: 20,000 → 5,000, 느림) */
        const val NODE_LIMIT = 5_000
    }
}
