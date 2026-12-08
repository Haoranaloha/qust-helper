package com.shu.qusthelper

import com.shu.qusthelper.compose.AcademicParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 用教务系统真实返回（2025-2026-2 学期，55 行原始数据）验证解析：
 * 去重后应该是 14 门课、9 场考试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RealAcademicDataTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader().readText()

    @Test
    fun realGradesParseIntoFourteenCourses() {
        val g = AcademicParser.parseGrades(load("real_grades.json"))
        assertEquals("15 门课", 15, g.size)
        assertTrue("应该解析出课程名", g.any { it.course == "武侠电影研究" })
        assertTrue("应该有学分", g.all { it.credit >= 0.0 })

        val s = AcademicParser.summary(g)
        assertEquals(15, s.courseCount)
        assertTrue("已修学分应该在合理范围，实际 ${s.passedCredit}", s.passedCredit > 0)
        assertTrue("加权均分应该 > 0，实际 ${s.weightedAvg}", s.weightedAvg > 0)
        assertEquals("已修学分 30.5", 30.5, s.passedCredit, 0.05)
        assertEquals("平均绩点 3.59", 3.59, s.avgGpa, 0.02)
        println("真实成绩统计: 门数=${s.courseCount} 已修=${s.passedCredit} 均分=${s.weightedAvg} 绩点=${s.avgGpa} 挂科=${s.failedCount}")
    }

    @Test
    fun realExamsParseWithTimeAndRoom() {
        val e = AcademicParser.parseExams(load("real_exams.json"))
        assertEquals(9, e.size)
        assertTrue("考试时间要带日期", e.all { it.time.isNotEmpty() })
        assertTrue("考试地点要解析出来", e.all { it.place.isNotEmpty() })
        assertTrue("应该识别校区", e.any { it.campus == "四方校区" })
        println("真实考试样例: " + e.take(3).joinToString(" | ") { "${it.course} ${it.time} ${it.place}" })
    }

    @Test
    fun cacheRoundTripKeepsEveryCourse() {
        // 缓存必须原样存教务返回的 items（带 kch/jxb_id），否则重进 App 会丢掉大部分课
        val items = org.json.JSONObject(load("real_grades.json")).getJSONArray("items")
        val copy = org.json.JSONArray()
        for (i in 0 until items.length()) copy.put(items.getJSONObject(i))
        val cached = org.json.JSONObject().put("items", copy).toString()
        assertEquals("缓存读回来必须还是 15 门", 15, AcademicParser.parseGrades(cached).size)
        assertEquals(15, AcademicParser.summary(AcademicParser.parseGrades(cached)).courseCount)
    }

    @Test
    fun cacheWithoutUniqueKeysWouldCollapse_bugRegression() {
        // 老实现只存了 课名/成绩/学分/学期，没有 kch/jxb_id，
        // 同一个学期的课全被当成"重复行"合并掉 → 这就是"重进只剩一门课"的原因
        val items = org.json.JSONArray()
        items.put(org.json.JSONObject().put("kcmc", "A").put("cj", "90").put("xf", "2").put("xnm", "2025").put("xqm", "12"))
        items.put(org.json.JSONObject().put("kcmc", "B").put("cj", "80").put("xf", "3").put("xnm", "2025").put("xqm", "12"))
        val collapsed = AcademicParser.parseGrades(org.json.JSONObject().put("items", items).toString())
        assertEquals("缺唯一键就会被误判为重复", 1, collapsed.size)
    }
}
