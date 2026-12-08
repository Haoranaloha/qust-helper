package com.shu.qusthelper.compose

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.shu.qusthelper.R
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.Duration
import java.util.concurrent.TimeUnit

internal object TodoDueNotice {
    const val ENABLED = "todo_due_enabled"
    const val CHANNEL = "todo_due"
    private const val WORK = "todo_due_daily"
    private const val NOTICE = 2270

    fun date(value: String): LocalDate? = runCatching { LocalDate.parse(value) }.getOrNull()

    fun pending(todos: List<TodoStore.Todo>, today: LocalDate): List<TodoStore.Todo> =
        todos.filter { !it.done && date(it.due)?.let { deadline -> deadline <= today } == true }

    fun schedule(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(WORK)
            NotificationManagerCompat.from(context).cancel(NOTICE)
            return
        }
        val now = ZonedDateTime.now()
        val at = now.toLocalDate().atTime(9, 0).atZone(now.zone)
        val next = if (at.isAfter(now)) at else at.plusDays(1)
        val request = PeriodicWorkRequestBuilder<TodoDueWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS).build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun test(context: Context): Boolean = post(context, "待办到期提醒 · 测试", "这是一条测试，不会改动待办。", NOTICE + 1)

    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<TodoDueWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork("todo_due_now", ExistingWorkPolicy.KEEP, request)
    }

    fun notifyDue(context: Context, todos: List<TodoStore.Todo>, today: LocalDate): Boolean {
        if (todos.isEmpty()) {
            NotificationManagerCompat.from(context).cancel(NOTICE)
            return true
        }
        val overdue = todos.count { date(it.due)?.isBefore(today) == true }
        val titles = todos.take(5).joinToString("\n") { "${it.due}  ${it.title}" }
        return post(context, "今天到期 ${todos.size - overdue} 项 · 已过期 $overdue 项", titles, NOTICE)
    }

    private fun post(context: Context, title: String, body: String, id: Int): Boolean = runCatching {
        val system = context.getSystemService(NotificationManager::class.java)
        system.createNotificationChannel(NotificationChannel(CHANNEL, "待办到期提醒", NotificationManager.IMPORTANCE_DEFAULT))
        val mgr = NotificationManagerCompat.from(context)
        if (!mgr.areNotificationsEnabled() || system.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = PendingIntent.getActivity(context, NOTICE, Intent(context, TodoActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        mgr.notify(id, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_class)
            .setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
        true
    }.getOrDefault(false)
}

class TodoDueWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("qust", Context.MODE_PRIVATE)
        if (prefs.getBoolean(TodoDueNotice.ENABLED, false)) {
            val today = LocalDate.now()
            TodoDueNotice.notifyDue(applicationContext, TodoDueNotice.pending(TodoStore.load(prefs), today), today)
        }
        return Result.success()
    }
}
