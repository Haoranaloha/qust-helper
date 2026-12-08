package com.shu.qusthelper

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.shu.qusthelper.compose.AcademicActivity
import kotlinx.coroutines.CancellationException

import java.util.concurrent.TimeUnit

class GradeWatchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE)
        val user = prefs.getString("user", null)?.takeIf { it.isNotBlank() } ?: return Result.success()
        if (!prefs.getBoolean(ENABLED, false) || DemoMode.isOn(ctx)) return Result.success()
        JwxtClient.appCtx = ctx
        val term = Term.current()
        val scope = kotlinx.coroutines.CoroutineScope(coroutineContext)
        val raw = try {
            JwxtClient(scope).fetchGradesForWatch(user, term.xnm, term.xqm)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (!prefs.getBoolean(ENABLED, false) || DemoMode.isOn(ctx) || prefs.getString("user", null) != user) return Result.success()
        val current = raw?.let(GradeWatch::parse)
        if (current == null) {
            prefs.edit().putString(STATUS, "本次未取到成绩，请在成绩页手动刷新一次").apply()
            return Result.success()
        }
        val watch = ctx.getSharedPreferences("grade_watch", Context.MODE_PRIVATE)
        val identity = "$user:${term.xnm}:${term.xqm}"
        val previous = if (watch.getString("identity", null) == identity) watch.getStringSet("seen", null) else null
        val result = GradeWatch.compare(previous, current)
        val sent = result.added.isEmpty() || post(ctx, result.added)
        if (sent) watch.edit().putString("identity", identity).putStringSet("seen", result.seen).apply()
        prefs.edit().putLong(LAST, System.currentTimeMillis()).putString(STATUS, when {
            !sent -> "发现新成绩，请开启系统里的「新成绩提醒」通知"
            previous == null -> "已建立本学期基线，历史成绩不会推送"
            result.added.isNotEmpty() -> "发现新成绩，已通知"
            else -> "本次未发现新成绩"
        }).apply()
        return Result.success()
    }

    companion object {
        const val ENABLED = "grade_watch_enabled"
        const val STATUS = "grade_watch_status"
        const val LAST = "grade_watch_last"
        private const val CHANNEL = "grade_watch"

        fun schedule(ctx: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(ctx)
            if (enabled) {
                wm.enqueueUniquePeriodicWork(CHANNEL, ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<GradeWatchWorker>(30, TimeUnit.MINUTES).build())
            } else wm.cancelUniqueWork(CHANNEL)
        }

        fun testNotification(ctx: Context): Boolean = post(ctx, emptyList())

        private fun post(ctx: Context, names: List<String>): Boolean = runCatching {
            val mgr = ctx.getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(NotificationChannel(CHANNEL, "新成绩提醒", NotificationManager.IMPORTANCE_DEFAULT))
            val nm = NotificationManagerCompat.from(ctx)
            if (!nm.areNotificationsEnabled() || mgr.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
            val test = names.isEmpty()
            val intent = PendingIntent.getActivity(ctx, 2251, Intent(ctx, AcademicActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val body = if (test) "这是测试通知，没有查询教务。" else names.take(5).joinToString("、") + if (names.size > 5) "等 ${names.size} 门" else ""
            val notification = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_class).setContentTitle(if (test) "新成绩提醒 · 测试" else "有新成绩了")
                .setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(intent).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
            nm.notify(if (test) 2252 else 2251, notification)
            true
        }.getOrDefault(false)
    }
}
