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
import app.workoutplanner.data.PlanOps
import app.workoutplanner.data.SavedLocation
import app.workoutplanner.data.Store
import app.workoutplanner.data.WeatherCache
import app.workoutplanner.planner.OpenMeteo
import app.workoutplanner.planner.Reasons
import app.workoutplanner.planner.WeatherApiException
import app.workoutplanner.planner.monthDay
import app.workoutplanner.planner.tr
import app.workoutplanner.planner.weatherBlocked
import app.workoutplanner.planner.weatherChanged
import app.workoutplanner.planner.withDust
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
 * 날씨 받기: Open-Meteo 시간별 비·눈·기온(8일) + 미세먼지(약 5일). 인증키 없음.
 * - 위치는 폰 위치 한 번 (대략 위치 권한). 받은 위치는 폰 안에 저장하고, 예보를 물을 때 약 1km 단위로만 보냄
 * - 받은 날씨로 앞으로의 실외 운동 조건 판정이 바뀌었거나, 남은 계획 칸이 비 등에 걸리면 남은 계획을 다시 짜서 바로 바꿈
 *   (12/14 사용자 결정: 묻지 않고 바로. 알림으로 알려줌)
 * - 받는 때: 매일 05:30, 앱 열 때(30분 안에 받았으면 건너뜀), 실외 운동 3시간 전·1시간 전 (WeatherCheckReceiver)
 */
object WeatherSync {
    private val AT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private const val RECENT_MINUTES = 30L

    data class Outcome(val message: String, val replanned: Boolean = false)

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

    /** 시·도 이름 (예: 서울특별시). 설정 화면에 보여 주기만 함. */
    @Suppress("DEPRECATION")
    private fun adminArea(ctx: Context, lat: Double, lon: Double): String? = runCatching {
        if (!Geocoder.isPresent()) return null
        Geocoder(ctx, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()?.adminArea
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
     * 날씨 받아 저장하고, 판정이 바뀌었거나 남은 칸이 날씨에 걸리면 남은 계획을 다시 짜서 바로 바꿈.
     * force = false 면 30분 안에 받은 적 있을 때 건너뜀 (앱 열 때마다 부르는 용).
     */
    suspend fun refresh(ctx: Context, force: Boolean): Outcome = withContext(Dispatchers.IO) {
        val store = Store(ctx)
        val snap = store.read()
        val now = LocalDateTime.now()
        val last = snap.weather?.fetchedAt?.let { runCatching { LocalDateTime.parse(it, AT) }.getOrNull() }
        if (!force && last != null && ChronoUnit.MINUTES.between(last, now) < RECENT_MINUTES) {
            return@withContext Outcome(snap.weather?.note ?: tr("날씨 ${last.format(HM)}에 받음", "Forecast updated at ${last.format(HM)}"))
        }
        val loc = snap.location ?: locate(ctx)
            ?: return@withContext Outcome(tr("위치가 없어 날씨를 못 받아요. '내 설정' → 실외 운동 조건에서 위치 받기를 눌러 주세요", "Location needed for forecast. Go to Settings → Outdoor conditions → Get location"))
        val zone = ZoneId.systemDefault()
        val hours = try {
            OpenMeteo.weather(get(OpenMeteo.weatherUrl(loc.lat, loc.lon, zone)), zone).ifEmpty { throw WeatherApiException(tr("예보가 비어 있음", "no forecast data")) }
        } catch (e: Exception) {
            return@withContext Outcome(tr("날씨 예보를 못 받았어요: ${e.message} (전에 받은 날씨로 계속)", "Couldn't update forecast: ${e.message} (using last update)"))
        }
        var dustNote: String? = null
        val dust = try {
            OpenMeteo.dustBad(get(OpenMeteo.airUrl(loc.lat, loc.lon, zone)), zone)
        } catch (e: Exception) {
            dustNote = tr("미세먼지 예보는 못 받아 전에 받은 것으로 계속: ${e.message}", "Couldn't update air quality: ${e.message} (using last update)")
            snap.weather?.hours.orEmpty().filter { it.dustBad }.map { it.time }.toSet()
        }
        val merged = withDust(hours, dust)
        val until = hours.last().time
        val note = listOfNotNull(tr("날씨 ${now.format(HM)}에 받음 (${until.monthValue}/${until.dayOfMonth}까지)", "Forecast updated at ${now.format(HM)} (through ${monthDay(until.toLocalDate())})"), dustNote).joinToString(" · ")
        store.writeWeather(WeatherCache(now.format(AT), merged, note))

        val rules = snap.rules ?: return@withContext Outcome(note)
        val plan = snap.plan ?: return@withContext Outcome(note)
        val blocked = weatherBlocked(rules, plan.sessions, merged, now)
        if (blocked.isEmpty() && !weatherChanged(snap.weather?.hours.orEmpty(), merged, rules.weather, now)) {
            return@withContext Outcome(note)
        }
        val cause = blocked.firstOrNull()?.let { tr("${Reasons.at(it)} ${Reasons.what(it)} 시간에 날씨 나쁨", "bad weather for ${Reasons.what(it)}, ${Reasons.at(it)}") } ?: tr("날씨 예보 바뀜", "forecast changed")
        val rp = PlanOps.replan(ctx, now, cause, rules, dropTodayFrom = null, onlyIfChanged = true)
            ?: return@withContext Outcome(tr("$note · 예보가 바뀌었지만 계획은 그대로", "$note · Forecast changed, no plan changes needed"))
        // 12/14: 날씨로 다시 짠 계획은 묻지 않고 바로 바꿈
        if (PlanOps.accept(ctx) != PlanOps.Accept.APPLIED) return@withContext Outcome(tr("$note · 예보가 바뀌어 다시 짠 계획이 있어요. '플랜' 탭에서 확인해 주세요", "$note · Forecast changed. Check the Plan tab"), replanned = true)
        Outcome(tr("$note · ${cause}이라 남은 계획을 바꿨어요 (${rp.at})", "$note · Plan updated: $cause (${rp.at})"), replanned = true)
    }

    private val HM = DateTimeFormatter.ofPattern("M/d HH:mm")

    fun notifyChanged(ctx: Context, out: Outcome) =
        Reminders.show(ctx, tr("날씨 때문에 계획을 바꿨어요", "Plan updated for the weather"), out.message, 7001, Reminders.ACTION_SHOW_REPLAN)
}

/** 매일 아침 05:30 쯤(대략 시각) 삼성헬스 기록 맞추고 날씨 받기. 아침 운동보다 먼저. */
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
                if (out.replanned) WeatherSync.notifyChanged(context, out)
            } finally {
                p.finish()
            }
        }
    }
}

/** 실외 운동 3시간 전·1시간 전: 날씨를 새로 받아 그 칸이 비 등에 걸리면 바로 다시 짬 (12/14) */
class WeatherCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val p = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val out = PlanOps.lock.withLock { WeatherSync.refresh(context, force = true) }
                if (out.replanned) WeatherSync.notifyChanged(context, out)
            } finally {
                p.finish()
            }
        }
    }
}
