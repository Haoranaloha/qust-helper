package com.shu.qusthelper

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 真连服务器的验证：走学校自己的 wvpn 隧道进教务。
 *
 * 需要环境变量（没有就跳过，不污染 CI）：
 *   QUST_USER=2401010632 QUST_PASS=***
 * 跑法：
 *   QUST_USER=... QUST_PASS=... gradle testDebugUnitTest --tests '*WvpnLiveTest*'
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WvpnLiveTest {

    private val user = System.getenv("QUST_USER").orEmpty()
    private val pass = System.getenv("QUST_PASS").orEmpty()

    /** 用户报的问题：成绩/空教室查询失败，必须先回课表页刷新。这里模拟会话失效后直接查 */
    @Test
    fun dataApisRecoverWhenSessionIsStale() {
        assumeTrue("没有设置 QUST_USER/QUST_PASS，跳过", user.isNotEmpty() && pass.isNotEmpty())
        val client = JwxtClient.shared(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO))
        client.setStoredPass(pass)
        val loginErr = runBlocking { client.login(user, pass) }
        assumeTrue("先登录失败（$loginErr），跳过", loginErr == null)

        // 把会话弄坏（等价于 token 过期），模拟用户直接从别的页面发起查询
        client.forceRelogin()
        val t0 = System.currentTimeMillis()
        // 考试安排（用户选的 #12：先验证校外能不能拿到）
        val te = System.currentTimeMillis()
        val exams = runBlocking { client.fetchExams("2026", "3") }
        println("⏱ 取考试安排：${System.currentTimeMillis() - te} ms，成功=${exams.isSuccess}")
        assertTrue("隧道里取考试安排失败：${exams.exceptionOrNull()?.message}", exams.isSuccess)

        val grades = runBlocking { client.fetchGrades("2025", "12") }
        println("⏱ 会话失效后直接查成绩：${System.currentTimeMillis() - t0} ms，成功=${grades.isSuccess}")
        assertTrue("成绩查询没能自愈：${grades.exceptionOrNull()?.message}", grades.isSuccess)
        assertTrue("返回内容不是 JSON", grades.getOrThrow().trimStart().startsWith("{"))

        val t1 = System.currentTimeMillis()
        val rooms = runBlocking { client.fetchFreeRooms(10, "1", 3) }
        println("⏱ 会话失效后直接查空教室：${System.currentTimeMillis() - t1} ms，成功=${rooms.isSuccess}")
        assertTrue("空教室查询没能自愈：${rooms.exceptionOrNull()?.message}", rooms.isSuccess)
    }

    @Test
    fun wvpnTunnelLandsInJiaowu() {
        assumeTrue("没有设置 QUST_USER/QUST_PASS，跳过真机验证", user.isNotEmpty() && pass.isNotEmpty())

        val client = JwxtClient.shared(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO))
        val t0 = System.currentTimeMillis()
        val err = client.wvpnLoginForTest(user, pass)
        println("⏱ 冷启动登录：${System.currentTimeMillis() - t0} ms")
        assertNull("wvpn 登录失败：$err\n${JwxtClient.lastDiag}", err)
        assertTrue("BASE 应该指向 wvpn 隧道：${JwxtClient.BASE}", JwxtClient.BASE.contains("wvpn.qust.edu.cn"))

        val t1 = System.currentTimeMillis()
        val kb = runBlocking { client.fetchKb("2026", "3") }
        println("⏱ 取课表：${System.currentTimeMillis() - t1} ms")
        assertTrue("隧道里取课表失败：${kb.exceptionOrNull()?.message}\n${JwxtClient.lastDiag}", kb.isSuccess)
        val json = kb.getOrThrow()
        assertTrue("课表 JSON 里应该有 kbList", json.contains("kbList"))
        val courses = com.shu.qusthelper.compose.ScheduleRepo.parseCourses(json)
        assertTrue("课表应该解析出课程，实际 ${courses.size} 门", courses.isNotEmpty())

        val t2 = System.currentTimeMillis()
        val tf = System.currentTimeMillis()
        val rooms = runBlocking { client.fetchFreeRooms(10, "1", 3) }
        println("⏱ 查空教室：${System.currentTimeMillis() - tf} ms，成功=${rooms.isSuccess}")
        assertTrue("隧道里查空教室失败：${rooms.exceptionOrNull()?.message}", rooms.isSuccess)

        // 考试安排（用户选的 #12：先验证校外能不能拿到）
        val te = System.currentTimeMillis()
        val exams = runBlocking { client.fetchExams("2026", "3") }
        println("⏱ 取考试安排：${System.currentTimeMillis() - te} ms，成功=${exams.isSuccess}")
        assertTrue("隧道里取考试安排失败：${exams.exceptionOrNull()?.message}", exams.isSuccess)

        val grades = runBlocking { client.fetchGrades("2025", "12") }
        println("⏱ 取成绩：${System.currentTimeMillis() - t2} ms")
        assertTrue("隧道里取成绩失败：${grades.exceptionOrNull()?.message}", grades.isSuccess)
        assertNotNull(grades.getOrNull())
    }
}
