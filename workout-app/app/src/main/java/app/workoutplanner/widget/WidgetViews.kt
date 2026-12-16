package app.workoutplanner.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.workoutplanner.MainActivity
import app.workoutplanner.R
import app.workoutplanner.data.PlanOps
import app.workoutplanner.planner.WidgetAction
import app.workoutplanner.planner.WidgetInfo
import app.workoutplanner.planner.tr
import app.workoutplanner.reminder.Reminders
import kotlin.math.ceil

/** 위젯 모양. 글씨체는 폰 설정 그대로(여기서도 레이아웃에서도 안 정함), 크기는 위젯 크기와 폰 글자 크기에 맞춤 */
object WidgetViews {
    /** 시안 크기 (dp) */
    private const val H = 158f
    private const val SMALL_W = 158f
    private const val WIDE_W = 318f
    private const val LEFT = 168f / 318f
    /** 한 줄 높이 ÷ 글자 크기 (글씨체마다 달라 넉넉히) */
    private const val LINE = 1.3f
    /** 알림이 쓰는 번호(0·3·칸 열쇠)와 안 겹치게 */
    private const val REQUEST = 0x31D6E7

    @Suppress("DEPRECATION")
    fun build(ctx: Context, i: WidgetInfo, wide: Boolean, o: Bundle): RemoteViews {
        if (Build.VERSION.SDK_INT >= 31) {
            val sizes = o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().filter { it.width > 0 && it.height > 0 }
            if (sizes.isNotEmpty()) return RemoteViews(sizes.take(16).associateWith { view(ctx, i, wide, it.width, it.height) })
        }
        fun dp(key: String, base: Float) = o.getInt(key).takeIf { it > 0 }?.toFloat() ?: base
        val w = if (wide) WIDE_W else SMALL_W
        // 가로 화면 = 가장 넓고 낮음, 세로 화면 = 가장 좁고 높음
        return RemoteViews(
            view(ctx, i, wide, dp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w), dp(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, H)),
            view(ctx, i, wide, dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w), dp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, H)),
        )
    }

    /** 크기 하나(dp)에 맞춘 위젯 */
    fun view(ctx: Context, i: WidgetInfo, wide: Boolean, w: Float, h: Float): RemoteViews {
        val k = minOf(w / (if (wide) WIDE_W else SMALL_W), h / H).coerceIn(0.75f, 1.4f)
        val v = RemoteViews(ctx.packageName, if (wide) R.layout.widget_wide else R.layout.widget_small)
        val pad = 15 * k
        fun px(dp: Float) = (dp * ctx.resources.displayMetrics.density).toInt()

        val textWidth = (if (wide) w * LEFT else w) - 2 * pad
        val detail = if (wide) i.wideDetail else i.detail
        // 폰 글자 크기도 따르되, 글이 길어 칸을 넘치면 들어갈 때까지 조금씩 줄임
        fun height(f: Float): Float {
            val title = titleSize(i.title, textWidth, f)
            val text = (12 * f + title * lines(i.title, title, textWidth) + 12 * f * lines(detail, 12 * f, textWidth)) * LINE + 8
            return text + if (wide) pad + 6 + 13.5f * f * LINE + 18 + pad else 2 * pad + (if (i.done == null) 0f else 4 + 12 * f * LINE + 11)
        }
        val wish = k * ctx.resources.configuration.fontScale.coerceIn(0.85f, 1.2f)
        val f = generateSequence(wish) { it - 0.03f }.first { height(it) <= h || it < 0.65f }
        v.text(R.id.w_label, i.label, 12 * f)
        val title = titleSize(i.title, textWidth, f)
        v.text(R.id.w_title, i.title, title)
        v.setInt(R.id.w_title, "setMaxLines", lines(i.title, title, textWidth))
        v.text(R.id.w_detail, detail, 12 * f)
        v.setInt(R.id.w_detail, "setMaxLines", lines(detail, 12 * f, textWidth))

        // 이번 주 계획이 아직 없음 → 횟수를 안 보여줌
        val empty = i.done == null
        v.setViewVisibility(R.id.w_bar, if (i.need == 0) View.GONE else View.VISIBLE)
        v.setProgressBar(R.id.w_bar, 100, i.percent, false)
        val all = open(ctx, if (i.action == WidgetAction.REPLAN) Reminders.ACTION_SHOW_REPLAN else null, null)
        v.setOnClickPendingIntent(android.R.id.background, all)

        if (!wide) {
            v.setViewPadding(android.R.id.background, px(pad), px(pad), px(pad), px(pad))
            v.setViewVisibility(R.id.w_week, if (empty) View.GONE else View.VISIBLE)
            v.text(R.id.w_week_label, tr("이번 주", "This week"), 12 * f)
            v.text(R.id.w_count, if (i.need == 0) times("${i.done}") else times("${i.have}/${i.need}"), 12 * f)
            return v
        }
        v.setViewPadding(R.id.w_text, px(pad), px(pad), px(pad), 0)
        v.setViewPadding(R.id.w_button, px(pad), px(6f), px(pad), px(pad))
        v.setViewPadding(R.id.w_right, px(14 * k), px(pad), px(14 * k), px(8f))
        v.text(R.id.w_button_text, i.button, 13.5f * f)
        val key = i.session?.let(PlanOps::key)
        v.setOnClickPendingIntent(R.id.w_button, when (i.action) {
            WidgetAction.START -> open(ctx, Widgets.ACTION_START, key)
            WidgetAction.CHECK -> open(ctx, Widgets.ACTION_CHECK, key)
            else -> all
        })
        v.text(R.id.w_week_label, if (i.need == 0 && !empty) tr("이번 주 한 운동", "Workouts this week") else tr("이번 주 목표", "Weekly goals"), 12 * f)
        v.text(R.id.w_count, if (empty) "–" else if (i.need == 0) times("${i.done}") else "${i.percent}%", 24 * f)
        goals(ctx, v, i, room = ((h - pad - 8 - 15 - (12 + 24) * f * LINE) / (12 * f * LINE + 3)).toInt().coerceAtLeast(1), f)
        return v
    }

    /** 목표별 횟수. 자리(room 줄)가 모자라면 마지막 줄에 "외 n개" */
    private fun goals(ctx: Context, v: RemoteViews, i: WidgetInfo, room: Int, f: Float) {
        v.removeAllViews(R.id.w_goals)
        fun row(name: String, count: String) = v.addView(R.id.w_goals, RemoteViews(ctx.packageName, R.layout.widget_goal).apply {
            text(R.id.g_name, name, 12 * f)
            text(R.id.g_count, count, 12 * f)
        })
        val shown = if (i.goals.size <= room) i.goals else i.goals.take(room - 1)
        shown.forEach { row(it.label, times("${it.have}/${it.need}")) }
        val more = i.goals.size - shown.size
        if (more > 0) row(tr("외 ${more}개", "+$more more"), "")
    }

    private fun times(n: String) = tr("${n}회", n)

    private fun RemoteViews.text(id: Int, s: String, dp: Float) {
        setTextViewText(id, s)
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, dp)
    }

    /** 한 줄에 들어가는 만큼 크게(최대 23). 길면 17까지 줄이고 그래도 넘치면 두 줄 */
    private fun titleSize(t: String, width: Float, f: Float) = (width / ems(t)).coerceIn(17 * f, 23 * f)

    private fun lines(t: String, size: Float, width: Float) = ceil(ems(t) * size / width - 0.01f).toInt().coerceIn(1, 2)

    /** 글자 크기로 나눈 대략의 너비. 한글 1, 그 밖은 0.6 (글씨체마다 달라 조금 넉넉히) */
    private fun ems(t: String) = t.sumOf { if (it.code > 0x2E80) 1.0 else if (it == ' ' || it == '·' || it == ':') 0.35 else 0.6 }.toFloat().coerceAtLeast(1f)

    private fun open(ctx: Context, action: String?, key: String?): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).setAction(action).putExtra(Reminders.EXTRA_KEY, key)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, REQUEST, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
