package app.workoutplanner.review

import android.os.Build
import app.workoutplanner.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * 후기를 구글 시트(Apps Script 웹앱)로 보냄. 받는 주소는 local.properties 의 review.url (깃허브에 안 올라감).
 * 보내는 것: 별점, 쓴 글, 이름(쓴 경우만), 앱 버전, 안드로이드 버전, 언어. 위치·기록 같은 건 안 보냄.
 */
object ReviewSender {
    val ready: Boolean get() = BuildConfig.REVIEW_URL.startsWith("https://")

    suspend fun send(stars: Int, text: String, name: String): Boolean = withContext(Dispatchers.IO) {
        if (!ready) return@withContext false
        val body = JSONObject()
            .put("stars", stars)
            .put("text", text.trim().take(MAX_TEXT))
            .put("name", name.trim().take(MAX_NAME))
            .put("app", BuildConfig.VERSION_NAME)
            .put("android", Build.VERSION.RELEASE)
            .put("lang", Locale.getDefault().language)
            .toString()
        runCatching {
            val c = URL(BuildConfig.REVIEW_URL).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 10_000
                c.readTimeout = 15_000
                // Apps Script 는 doPost 를 끝낸 뒤 302 로 결과 주소를 줌 → 302 도 받은 것
                c.instanceFollowRedirects = false
                c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                c.responseCode in 200..399
            } finally {
                c.disconnect()
            }
        }.getOrDefault(false)
    }

    const val MAX_TEXT = 2000
    const val MAX_NAME = 40
}
