package app.workoutplanner

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.reminder.Reminders
import app.workoutplanner.ui.PrivacyPage
import app.workoutplanner.ui.WorkoutApp
import app.workoutplanner.ui.WorkoutTheme
import app.workoutplanner.weather.WeatherAlarm
import app.workoutplanner.widget.Widgets

class MainActivity : ComponentActivity() {
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private lateinit var model: WorkoutModel
    /** Health Connect 권한 화면에서 "왜 쓰나요"를 눌러 열었음 → 개인정보 설명만 보여 주고, 닫으면 그 화면으로 돌아감 */
    private var rationale by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 앱은 늘 밝은 화면 → 폰이 어두운 모드여도 위아래 시스템 글자를 진하게
        enableEdgeToEdge(SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT), SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        Reminders.ensureChannel(this)
        WeatherAlarm.schedule(this)
        rationale = intent?.action in RATIONALE
        if (Build.VERSION.SDK_INT >= 33 && !rationale) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        model = WorkoutModel(applicationContext)
        setContent { WorkoutTheme { if (rationale) PrivacyPage { finish() } else WorkoutApp(model) } }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        rationale = intent.action in RATIONALE
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // 알림 버튼·자동 확인이 저장된 계획을 바꿨을 수 있음
        model.reload()
    }

    override fun onStop() {
        super.onStop()
        // 앱 언어를 바꿨거나 날이 바뀌었을 수 있음
        Widgets.refreshLater(this)
    }

    /** 알림 [다시 짜기] → 남은 계획 다시 짜고 '플랜' 탭에서 바꿀지 고르게 함. [직접 입력] → 입력 창. */
    private fun handle(intent: Intent?) {
        // 날씨 알림 → '플랜' 탭에서 다시 짠 계획 고르기
        if (intent?.action == Reminders.ACTION_SHOW_REPLAN) {
            intent.action = null
            model.requestedTab = WorkoutModel.TAB_PLAN
            return
        }
        val action = intent?.action
        // 위젯 버튼. 최근 앱 목록에서 다시 열면 같은 요청이 또 오므로 그때는 무시
        if (action == Widgets.ACTION_START || action == Widgets.ACTION_CHECK) {
            intent.action = null
            val key = intent.getStringExtra(Reminders.EXTRA_KEY) ?: return
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
            if (action == Widgets.ACTION_START) model.startFor(key) else model.checkFor(key)
            return
        }
        if (action != Reminders.ACTION_REPLAN && action != Reminders.ACTION_MANUAL) return
        val key = intent.getStringExtra(Reminders.EXTRA_KEY) ?: return
        intent.action = null
        androidx.core.app.NotificationManagerCompat.from(this).cancel(Reminders.askId(key))
        val keys = Reminders.keys(key)
        if (action == Reminders.ACTION_REPLAN) model.replanAfterCheck(keys) else model.enterFor(keys.first())
    }

    private companion object {
        /** 안드로이드 13 이하, 14 이상 */
        val RATIONALE = setOf("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE", "android.intent.action.VIEW_PERMISSION_USAGE")
    }
}
