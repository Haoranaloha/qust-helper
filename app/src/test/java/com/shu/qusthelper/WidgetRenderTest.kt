package com.shu.qusthelper

import android.content.ComponentName
import android.content.Context
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.widget.ScheduleWidget
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 小组件：RemoteViews 能真的渲染出来，且 manifest 里注册了 APPWIDGET_UPDATE */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w400dp-h800dp-xhdpi")
class WidgetRenderTest {

    private fun seed(coursesJson: String?) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val e = ctx.getSharedPreferences("qust", Context.MODE_PRIVATE).edit()
        if (coursesJson == null) e.remove("kb_json") else e.putString("kb_json", coursesJson)
        e.apply()
    }

    @Test
    fun remoteViewsRenderWithCourses() {
        seed(
            """{"kbList":[{"kcmc":"化工原理A2","cdmc":"3教202","xm":"王晓红",
               "zcd":"1-18周","xqj":"1","jcor":"1-2"}]}"""
        )
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val views = ScheduleWidget.buildViews(ctx)
        val root = views.apply(ctx, null)

        val title = root.findViewById<TextView>(R.id.wTitle).text.toString()
        val name = root.findViewById<TextView>(R.id.wName).text.toString()
        val footer = root.findViewById<TextView>(R.id.wFooter).text.toString()

        assertTrue("标题为空", title.isNotEmpty())
        assertTrue("课名为空", name.isNotEmpty())
        assertTrue("底部为空", footer.isNotEmpty())
        // 周一第1-2节的课：无论此刻几点，文案都落在这些集合里
        assertTrue(
            "意外的标题：$title",
            listOf("下一节", "正在上课", "今天的课上完了", "今天没课", "假期")
                .any { title.startsWith(it) }
        )
    }

    @Test
    fun remoteViewsRenderWithoutCache() {
        seed(null)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val root = ScheduleWidget.buildViews(ctx).apply(ctx, null)
        val title = root.findViewById<TextView>(R.id.wTitle).text.toString()
        assertTrue(title.contains("还没有课表"))
    }

    @Test
    fun widgetReceiverIsRegisteredForUpdates() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val intent = android.content.Intent("android.appwidget.action.APPWIDGET_UPDATE")
            .setPackage(ctx.packageName)
        val receivers = ctx.packageManager.queryBroadcastReceivers(intent, 0)
        assertTrue(
            "manifest 里没有注册接收 APPWIDGET_UPDATE 的 ScheduleWidget",
            receivers.any { it.activityInfo.name.endsWith("ScheduleWidget") }
        )
    }
}
