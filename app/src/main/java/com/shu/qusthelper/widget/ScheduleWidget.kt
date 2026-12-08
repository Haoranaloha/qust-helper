package com.shu.qusthelper.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.shu.qusthelper.R
import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.ScheduleRepo
import java.util.Calendar

/**
 * 桌面小组件：显示「正在上 / 下一节」+ 今天还剩几节。
 * 数据直接读 SharedPreferences 里缓存的课表，不联网。
 */
class ScheduleWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> mgr.updateAppWidget(id, buildViews(ctx)) }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == ACTION_REFRESH) refresh(ctx)
    }

    companion object {
        const val ACTION_REFRESH = "com.shu.qusthelper.WIDGET_REFRESH"

        /** 数据变了就调这个：刷新所有已添加的小组件 */
        fun refresh(ctx: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, ScheduleWidget::class.java))
                if (ids == null || ids.isEmpty()) return
                val views = buildViews(ctx)
                ids.forEach { id -> mgr.updateAppWidget(id, views) }
            } catch (_: Exception) {
            }
        }

        /** 小组件要显示的四行文字（纯逻辑，固定时间可测） */
        data class WidgetTexts(
            val title: String,
            val time: String,
            val name: String,
            val room: String,
            val footer: String
        )

        fun textsFor(courses: List<Course>, week: Int, dayIdx: Int, nowMin: Int): WidgetTexts {
            fun clock(m: Int) = "%d:%02d".format(m / 60, m % 60)
            if (courses.isEmpty()) {
                return WidgetTexts("还没有课表", "", "打开 小勤爱学习 刷新", "", "点一下打开应用")
            }
            val day = dayIdx + 1
            if (dayIdx < 0) {
                return WidgetTexts("假期", "", "今天不上课", "", "第${week}周")
            }
            // 明天（周几循环）：给小组件底部加一句"明天几节 · 第一门"
            val tomorrowDay = if (day >= 7) 1 else day + 1
            val tomorrowList = ScheduleRepo.coursesOn(courses, week, tomorrowDay).sortedBy { it.fromJc }
            val tomorrowNote = if (tomorrowList.isEmpty()) "明天没课"
            else "明天 ${tomorrowList.size} 节 · ${tomorrowList.first().name} " +
                clock(ScheduleRepo.sectionStartMin(tomorrowList.first().section))

            val total = ScheduleRepo.coursesOn(courses, week, day).size
            val remain = ScheduleRepo.remainingToday(courses, week, day, nowMin)
            val next = ScheduleRepo.nextUpcoming(courses, week, day, nowMin)
            if (total == 0) {
                return WidgetTexts("今天没课", "", "好好休息 ☕", "", "第${week}周 · $tomorrowNote")
            }
            if (next == null) {
                return WidgetTexts(
                    "今天的课上完了", "", "收工 🎉", "", "今天 $total 节都上完了 · $tomorrowNote"
                )
            }
            val where = listOf(next.course.room, next.course.teacher)
                .filter { it.isNotEmpty() }.joinToString(" · ")
            val range = "${clock(next.startMin)}-${clock(next.endMin)}"
            return if (next.ongoing) {
                WidgetTexts(
                    "正在上课", range, next.course.name, where,
                    "还剩 ${next.minutes} 分钟 · 今天还剩 $remain 节 · $tomorrowNote"
                )
            } else {
                WidgetTexts(
                    "下一节 · 还有 ${next.minutes} 分", range, next.course.name, where,
                    "今天还剩 $remain 节 · $tomorrowNote"
                )
            }
        }

        /** 组装 RemoteViews（抽出来方便测试） */
        fun buildViews(ctx: Context): RemoteViews {
            val views = RemoteViews(ctx.packageName, R.layout.widget_schedule)
            val prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
            val courses = ScheduleRepo.parseCourses(prefs.getString("kb_json", null))
            val now = Calendar.getInstance()
            val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            val t = textsFor(courses, ScheduleRepo.currentWeek(), ScheduleRepo.todayIndex(), nowMin)
            views.setTextViewText(R.id.wTitle, t.title)
            views.setTextViewText(R.id.wTime, t.time)
            views.setTextViewText(R.id.wName, t.name)
            views.setTextViewText(R.id.wRoom, t.room)
            views.setTextViewText(R.id.wFooter, t.footer)

            // 点小组件打开应用
            val open = Intent(ctx, com.shu.qusthelper.compose.ComposeMainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pi = PendingIntent.getActivity(
                ctx, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.wName, pi)
            views.setOnClickPendingIntent(R.id.wTitle, pi)
            return views
        }
    }
}
