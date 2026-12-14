package app.workoutplanner.review

import android.os.Build
import app.workoutplanner.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * 후기를 두 곳에 보냄 (local.properties 에 주소가 있는 곳만, 깃허브에 안 올라감):
 *  1) 구글 시트(Apps Script 웹앱) — review.url. 들어오면 카톡 알림
 *  2) Supabase reviews 표 — supabase.url + supabase.key (공개용 키. 표는 넣기만 열려 있음)
 * 둘 중 한 곳이라도 받으면 보낸 것으로 봄.
 * 보내는 것: 별점, 쓴 글, 이름(쓴 경우만), 앱 버전, 안드로이드 버전, 언어. 위치·기록 같은 건 안 보냄.
 */
object ReviewSender {
    private val sheetReady: Boolean get() = BuildConfig.REVIEW_URL.startsWith("https://")
    private val dbReady: Boolean get() = BuildConfig.SUPABASE_URL.startsWith("https://") && BuildConfig.SUPABASE_KEY.startsWith("sb_publishable_")
    val ready: Boolean get() = sheetReady || dbReady

    suspend fun send(stars: Int, text: String, name: String): Boolean = withContext(Dispatchers.IO) {
        if (!ready) return@withContext false
        val t = text.trim().take(MAX_TEXT)
        val n = name.trim().take(MAX_NAME)
        val app = BuildConfig.VERSION_NAME
        val android = Build.VERSION.RELEASE ?: ""
        val lang = Locale.getDefault().language
        coroutineScope {
            val sheet = async { if (sheetReady) toSheet(stars, t, n, app, android, lang) else false }
            val db = async { if (dbReady) toSupabase(stars, t, n, app, android, lang) else false }
            val a = sheet.await()
            val b = db.await()
            a || b
        }
    }

    private fun toSheet(stars: Int, text: String, name: String, app: String, android: String, lang: String): Boolean {
        val body = JSONObject()
            .put("stars", stars).put("text", text).put("name", name)
            .put("app", app).put("android", android).put("lang", lang)
            .toString()
        // Apps Script 는 doPost 를 끝낸 뒤 302 로 결과 주소를 줌 → 302 도 받은 것
        return post(BuildConfig.REVIEW_URL, body, emptyMap()) in 200..399
    }

    private fun toSupabase(stars: Int, text: String, name: String, app: String, android: String, lang: String): Boolean {
        val body = JSONObject()
            .put("별점", stars).put("후기", text).put("이름", name)
            .put("앱 버전", app.take(20)).put("안드로이드", android.take(20)).put("언어", lang.take(10))
            .toString()
        val headers = mapOf(
            "apikey" to BuildConfig.SUPABASE_KEY,
            "Content-Type" to "application/json",
            "Prefer" to "return=minimal",
        )
        // 넣기만 되고 읽기는 막혀 있어서 return=minimal (성공하면 201)
        return post(BuildConfig.SUPABASE_URL.trimEnd('/') + "/rest/v1/reviews", body, headers) in 200..299
    }

    private fun post(url: String, body: String, headers: Map<String, String>): Int = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            c.responseCode
        } finally {
            c.disconnect()
        }
    }.getOrDefault(-1)

    const val MAX_TEXT = 2000
    const val MAX_NAME = 40
}
