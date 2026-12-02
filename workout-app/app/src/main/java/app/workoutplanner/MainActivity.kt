package app.workoutplanner

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.Activity
import app.workoutplanner.reminder.Reminders
import app.workoutplanner.ui.WorkoutApp
import app.workoutplanner.weather.WeatherAlarm

class MainActivity : ComponentActivity() {
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private lateinit var model: WorkoutModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Reminders.ensureChannel(this)
        WeatherAlarm.schedule(this)
        if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        model = WorkoutModel(applicationContext)
        setContent { WorkoutApp(model) }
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

    /** 알림 [다시 짜기] → 그 칸 기준으로 남은 계획 다시 짜고 '변경' 탭에서 바꿀지 고르게 함. */
    private fun handle(intent: Intent?) {
        // 날씨 알림 → '변경' 탭에서 다시 짠 계획 고르기
        if (intent?.action == Reminders.ACTION_SHOW_REPLAN) {
            intent.action = null
            model.requestedTab = 3
            return
        }
        if (intent?.action != Reminders.ACTION_REPLAN) return
        val key = intent.getStringExtra(Reminders.EXTRA_KEY) ?: return
        val actual = intent.getStringExtra(Reminders.EXTRA_ACTUAL)?.let { runCatching { Activity.valueOf(it) }.getOrNull() }
        intent.action = null
        androidx.core.app.NotificationManagerCompat.from(this).cancel(key.hashCode())
        model.replanAfterCheck(key, actual)
    }
}
