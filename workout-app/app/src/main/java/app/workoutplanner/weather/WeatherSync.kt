package app.workoutplanner.weather

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import app.workoutplanner.BuildConfig
import app.workoutplanner.data.PlanOps
import app.workoutplanner.data.SavedLocation
import app.workoutplanner.data.Store
import app.workoutplanner.data.WeatherCache
import app.workoutplanner.planner.AirKoreaForecast
import app.workoutplanner.planner.KmaForecast
import app.workoutplanner.planner.KmaGrid
import app.workoutplanner.planner.WeatherApiException
import app.workoutplanner.planner.mergeDust
import app.workoutplanner.planner.weatherChanged
import app.workoutplanner.reminder.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 날씨 받기: 기상청 단기예보(비·눈·기온, 주는 만큼 최대 5일) + 에어코리아 미세먼지 예보(오늘~모레, 권역 등급).
 * - 위치는 폰 위치 한 번 (대략 위치 권한). 받은 위치는 폰 안에만 저장
 * - 공공데이터포털 인증키: workout-app/local.properties 의 dataGoKrKey (저장소에 안 올림)
 * - 받은 날씨로 앞으로의 실외 운동 조건 판정이 바뀌면 남은 계획을 다시 짬
 */
object WeatherSync {
    private val AT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private const val RECENT_MINUTES = 30L

    data class Outcome(val message: String, val replanned: Boolean = false)

    fun hasKey() = BuildConfig.DATA_GO_KR_KEY.isNotBlank()

    fun hasLocationPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** 폰 위치 한 번 받아 저장 (권한 없거나 못 받으면 null). */
    @SuppressLint("MissingPermission")
    suspend fun locate(ctx: Context): SavedLocation? {
        if (!hasLocationPermission(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val loc = lastKnown(lm) ?: current(ctx, lm) ?: return null
        val admin = withContext(Dispatchers.IO) { adminArea(ctx, loc.latitude, loc.longitude) }
        val saved = SavedLocation(loc.latitude, loc.longitude, admin)
        Store(ctx).writeLocation(saved)
        return saved
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(lm: LocationManager): Location? =
        listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }

    @SuppressLint("MissingPermission")
    private suspend fun current(ctx: Context, lm: LocationManager): Location? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return null
        return withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    lm.getCurrentLocation(provider, null, ctx.mainExecutor) { if (cont.isActive) cont.resume(it) }
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    /** 시·도 이름 (예: 광주광역시). 미세먼지 예보 권역을 고르는 데만 씀. */
    @Suppress("DEPRECATION")
    private fun adminArea(ctx: Context, lat: Double, lon: Double): String? = runCatching {
        if (!Geocoder.isPresent()) return null
        Geocoder(ctx, Locale.KOREA).getFromLocation(lat, lon, 1)?.firstOrNull()?.adminArea
    }.getOrNull()

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        try {
            val code = c.responseCode
            if (code !in 200..299) throw WeatherApiException("HTTP $code")
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /**
     * 날씨 받아 저장하고, 판정이 바뀌었으면 남은 계획을 다시 짬.
     * force = false 면 30분 안에 받은 적 있을 때 건너뜀 (앱 열 때마다 부르는 용).
     */
    suspend fun refresh(ctx: Context, force: Boolean): Outcome = withContext(Dispatchers.IO) {
        if (!hasKey()) return@withContext Outcome("공공데이터포털 인증키가 없어 날씨를 못 받아요 (local.properties 의 dataGoKrKey)")
        val store = Store(ctx)
        val snap = store.read()
        val now = LocalDateTime.now()
        val last = snap.weather?.fetchedAt?.let { runCatching { LocalDateTime.parse(it, AT) }.getOrNull() }
        if (!force && last != null && ChronoUnit.MINUTES.between(last, now) < RECENT_MINUTES) {
            return@withContext Outcome(snap.weather?.note ?: "날씨 ${last.format(HM)}에 받음")
        }
        val loc = snap.location ?: locate(ctx)
            ?: return@withContext Outcome("위치가 없어 날씨를 못 받아요. '내 설정' → 실외 운동 조건에서 위치 받기를 눌러 주세요")
        val key = BuildConfig.DATA_GO_KR_KEY
        val hours = try {
            fun page(n: Int) = get(KmaForecast.url(key, KmaForecast.baseTime(now), KmaGrid.toGrid(loc.lat, loc.lon), n))
            val first = page(1)
            val rest = (2..KmaForecast.pages(first)).map { page(it) }
            KmaForecast.parse(first, *rest.toTypedArray()).ifEmpty { throw WeatherApiException("예보가 비어 있음") }
        } catch (e: Exception) {
            return@withContext Outcome("기상청 예보를 못 받았어요: ${e.message} (전에 받은 날씨로 계속)")
        }
        val regions = AirKoreaForecast.regionsOf(loc.adminArea)
        var dustNote: String? = null
        val dust = if (regions.isEmpty()) {
            dustNote = "미세먼지 지역을 몰라 미세먼지 기준은 안 씀"
            emptyMap()
        } else try {
            val today = LocalDate.now()
            // 새벽(첫 발표 전)에는 오늘 발표가 없을 수 있어 어제 발표로
            AirKoreaForecast.parse(get(AirKoreaForecast.url(key, today)), regions)
                .ifEmpty { AirKoreaForecast.parse(get(AirKoreaForecast.url(key, today.minusDays(1))), regions) }
        } catch (e: Exception) {
            dustNote = "미세먼지 예보를 못 받음: ${e.message}"
            emptyMap()
        }
        val merged = mergeDust(hours, dust)
        val until = hours.last().time
        val note = listOfNotNull("날씨 ${now.format(HM)}에 받음 (기상청, ${until.monthValue}/${until.dayOfMonth}까지)", dustNote).joinToString(" · ")
        store.writeWeather(WeatherCache(now.format(AT), merged, note))

        val rules = snap.rules ?: return@withContext Outcome(note)
        if (snap.plan == null || !weatherChanged(snap.weather?.hours.orEmpty(), merged, rules.weather, now)) {
            return@withContext Outcome(note)
        }
        val rp = PlanOps.replan(ctx, now, "날씨 예보 바뀜", rules, dropTodayFrom = null, onlyIfChanged = true)
            ?: return@withContext Outcome("$note · 예보가 바뀌었지만 계획은 그대로")
        Outcome("$note · 예보가 바뀌어 남은 계획을 다시 짰어요 (${rp.at}). '플랜' 탭에서 바꿀지 골라 주세요", replanned = true)
    }

    private val HM = DateTimeFormatter.ofPattern("M/d HH:mm")
}

/** 매일 아침 05:30 쯤(대략 시각) 삼성헬스 기록 맞추고 날씨 받기. 05시 발표 뒤, 아침 운동보다 먼저. */
object WeatherAlarm {
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            ctx, 2, Intent(ctx, WeatherReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        var next = LocalDate.now().atTime(5, 30)
        if (next <= LocalDateTime.now()) next = next.plusDays(1)
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, at, AlarmManager.INTERVAL_DAY, pi)
    }
}

class WeatherReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val p = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val out = PlanOps.lock.withLock {
                    PlanOps.sync(context)
                    WeatherSync.refresh(context, force = true)
                }
                if (out.replanned) Reminders.show(context, "날씨 때문에 다시 짠 계획이 있어요", out.message, 7001, Reminders.ACTION_SHOW_REPLAN)
            } finally {
                p.finish()
            }
        }
    }
}
