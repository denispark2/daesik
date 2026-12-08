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
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.reminder.Reminders
import app.workoutplanner.ui.WorkoutApp
import app.workoutplanner.ui.WorkoutTheme
import app.workoutplanner.weather.WeatherAlarm

class MainActivity : ComponentActivity() {
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private lateinit var model: WorkoutModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 앱은 늘 밝은 화면 → 폰이 어두운 모드여도 위아래 시스템 글자를 진하게
        enableEdgeToEdge(SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT), SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        Reminders.ensureChannel(this)
        WeatherAlarm.schedule(this)
        if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        model = WorkoutModel(applicationContext)
        setContent { WorkoutTheme { WorkoutApp(model) } }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // 알림 버튼·자동 확인이 저장된 계획을 바꿨을 수 있음
        model.reload()
    }

    /** 알림 [다시 짜기] → 그 칸 기준으로 남은 계획 다시 짜고 '플랜' 탭에서 바꿀지 고르게 함. */
    private fun handle(intent: Intent?) {
        // 날씨 알림 → '플랜' 탭에서 다시 짠 계획 고르기
        if (intent?.action == Reminders.ACTION_SHOW_REPLAN) {
            intent.action = null
            model.requestedTab = WorkoutModel.TAB_PLAN
            return
        }
        if (intent?.action != Reminders.ACTION_REPLAN) return
        val key = intent.getStringExtra(Reminders.EXTRA_KEY) ?: return
        val actual = intent.getStringExtra(Reminders.EXTRA_ACTUAL)
        intent.action = null
        androidx.core.app.NotificationManagerCompat.from(this).cancel(key.hashCode())
        model.replanAfterCheck(key, actual)
    }
}
