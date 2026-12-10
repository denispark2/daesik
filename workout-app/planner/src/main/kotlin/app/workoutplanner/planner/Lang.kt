package app.workoutplanner.planner

import java.time.LocalDate
import java.util.Locale

/*
 * 화면 말: 폰(또는 앱별 언어 설정)이 한국어면 한국어, 그 밖은 모두 영어.
 * 문구는 쓰는 자리에 tr("한국어", "English") 로 나란히 둠 → 하나만 고치고 잊는 일이 없게.
 */
val isKorean: Boolean get() = Locale.getDefault().language == "ko"

fun tr(ko: String, en: String): String = if (isKorean) ko else en

/** 이름 여러 개를 잇는 글자: "헬스·러닝" / "Strength training, Running" */
val listSep: String get() = tr("·", ", ")

/** 영어 단수·복수: "1 workout", "2 workouts" */
fun plural(n: Int, one: String): String = if (n == 1) "$n $one" else "$n ${one}s"

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
fun monthName(d: LocalDate): String = MONTHS[d.monthValue - 1]

/** "12월 9일" / "Dec 9" */
fun monthDay(d: LocalDate): String = tr("${d.monthValue}월 ${d.dayOfMonth}일", "${monthName(d)} ${d.dayOfMonth}")

/**
 * 앱이 미리 넣어 둔 운동·묶음·부위 이름. 저장은 늘 한국어로 하고(규칙끼리 이름으로 이어져 있음) 보여줄 때만 바꿈
 * → 언어를 바꿔도 규칙과 기록이 그대로 이어짐. 사용자가 직접 적은 이름은 적은 그대로.
 */
private val NAMES = listOf(
    "헬스" to "Strength training", "러닝" to "Running", "수영" to "Swimming", "자유수영" to "Swimming", "수영 강습" to "Swim lesson",
    "요가" to "Yoga", "필라테스" to "Pilates", "자전거" to "Cycling", "등산" to "Hiking", "하체" to "Legs", "가슴·팔" to "Chest & arms", "등" to "Back",
    "강습" to "Lesson", "수영장 (예시)" to "Pool (example)", "일립티컬" to "Elliptical", "로잉머신" to "Rowing machine",
)

fun shownName(stored: String): String = if (isKorean) stored else NAMES.firstOrNull { it.first == stored }?.second ?: stored

/** 영어 문장 가운데에 쓰는 이름: "running", "legs". 직접 적은 이름과 고유명사(Pilates)는 그대로 */
fun midName(stored: String): String = shownName(stored).let { if (it == stored || it == "Pilates") it else it.lowercase() }

/**
 * 화면에서 적은 이름 → 저장할 이름 (영어 화면에서 "Running" 을 그대로 두고 저장해도 "러닝" 으로 남게).
 * original: 고치기 전 이름. 그대로 두었으면 원래 이름 유지 ("Swimming" 은 수영·자유수영 둘 다라서)
 */
fun storedName(typed: String, original: String? = null): String = if (isKorean) typed
    else if (original != null && shownName(original).equals(typed, ignoreCase = true)) original
    else NAMES.firstOrNull { it.second.equals(typed, ignoreCase = true) }?.first ?: typed
