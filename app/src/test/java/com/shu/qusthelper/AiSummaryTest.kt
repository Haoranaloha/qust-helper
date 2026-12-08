package com.shu.qusthelper

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 通知 AI 摘要：重点验「没配置/失败时必须退回本地规则」这条降级链，
 * 以及缓存（内容没变不重复调模型）、接口地址拼接这两个容易翻车的点。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiSummaryTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private fun notices() = listOf(
        NoticeSource.Notice("关于2026-2027学年第一学期选课的通知", "http://a", "2026-11-14", "教务处"),
        NoticeSource.Notice("四六级考试报名开始", "http://b", "2026-11-13", "教务处"),
        NoticeSource.Notice("化工学院关于评教的通知", "http://c", "2026-11-12", "化工学院"),
        NoticeSource.Notice("校园风光摄影比赛", "http://d", "2026-11-10", "学校官网")
    )

    @Test
    fun `本地规则摘要 - 条数分来源，并挑出重点关注`() {
        val text = AiSummary.localRule(notices())
        assertTrue(text, text.contains("共聚合 4 条"))
        assertTrue(text, text.contains("教务处 2"))
        assertTrue(text, text.contains("【重点关注】3 条"))
        assertTrue(text, text.contains("选课"))
    }

    @Test
    fun `本地规则摘要 - 同样输入一定得到同样输出`() {
        assertEquals(AiSummary.localRule(notices()), AiSummary.localRule(notices()))
    }

    @Test
    fun `没命中关键词时明确说没有，而不是空白`() {
        val plain = listOf(
            NoticeSource.Notice("校园风光摄影比赛", "http://d", "2026-11-10", "学校官网")
        )
        val text = AiSummary.localRule(plain)
        assertTrue(text, text.contains("没有命中"))
    }

    @Test
    fun `没配置接口时 - 摘要走本地规则且给出原因`() = runBlocking {
        val r = AiSummary.summarize(ctx, notices(), force = true)
        assertEquals(AiSummary.SRC_LOCAL, r.source)
        assertTrue(r.error.orEmpty(), r.error.orEmpty().contains("未配置"))
        assertTrue(r.text.contains("共聚合 4 条"))
    }

    @Test
    fun `第二次同样内容 - 直接用缓存不重新算`() = runBlocking {
        AiSummary.summarize(ctx, notices(), force = true)
        val second = AiSummary.summarize(ctx, notices(), force = false)
        assertTrue(second.fromCache)
    }

    @Test
    fun `内容变了 - 缓存失效要重算`() = runBlocking {
        AiSummary.summarize(ctx, notices(), force = true)
        val changed = notices() + NoticeSource.Notice("新增：调课通知", "http://e", "2026-11-15", "教务处")
        val r = AiSummary.summarize(ctx, changed, force = false)
        assertTrue(!r.fromCache)
        assertTrue(r.text.contains("共聚合 5 条"))
    }

    @Test
    fun `接口地址拼接 - 各种写法都落到 chat completions`() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiSummary.endpoint("https://api.deepseek.com/v1/")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiSummary.endpoint(" https://api.deepseek.com/v1 ")
        )
        // 用户直接填了完整地址，不能拼成 /chat/completions/chat/completions
        assertEquals(
            "https://x.com/v1/chat/completions",
            AiSummary.endpoint("https://x.com/v1/chat/completions")
        )
    }

    @Test
    fun `内容指纹 - 条数或最新标题变了就变`() {
        val a = AiSummary.stampOf(notices())
        val b = AiSummary.stampOf(notices() + notices().first())
        assertTrue(a != b)
        assertNotNull(a)
    }
}
