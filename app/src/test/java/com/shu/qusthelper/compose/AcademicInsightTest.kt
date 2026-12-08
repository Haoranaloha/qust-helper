package com.shu.qusthelper.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学情分析的口径测试。这些数字会直接显示给学生看，算错了比不显示更糟。
 */
class AcademicInsightTest {

    private fun g(
        course: String,
        credit: Double,
        gpa: Double?,
        term: String,
        passed: Boolean = true
    ) = GradeItem(
        course = course,
        score = if (passed) "85" else "52",
        credit = credit,
        gpa = gpa,
        termKey = term,
        termLabel = term,
        college = "化工学院",
        category = "必修课",
        teacher = "王海涛",
        passed = passed,
        numeric = if (passed) 85.0 else 52.0
    )

    @Test
    fun termGpaIsCreditWeighted() {
        // 学期 1：4 学分绩点 4.0 + 2 学分绩点 2.0 → 加权 (16+4)/6 = 3.333
        val list = listOf(
            g("高等数学", 4.0, 4.0, "2025-1"),
            g("体育", 2.0, 2.0, "2025-1"),
            g("英语", 3.0, 3.0, "2025-2")
        )
        val r = AcademicInsights.analyze(list)
        assertEquals(2, r.termGpas.size)
        assertEquals(3.333, r.termGpas[0].second, 0.01)
        assertEquals(3.0, r.termGpas[1].second, 0.01)
    }

    @Test
    fun deltaComparesTwoMostRecentTerms() {
        val list = listOf(
            g("A", 4.0, 3.0, "2025-1"),
            g("B", 4.0, 3.5, "2025-2"),
            g("C", 4.0, 3.8, "2026-1")
        )
        val r = AcademicInsights.analyze(list)
        assertEquals(3.8, r.currentTermGpa!!, 0.001)
        assertEquals(0.3, r.delta!!, 0.001)
        assertTrue(r.headline.contains("高"))
    }

    @Test
    fun failedCoursesAreListedAndWarned() {
        val list = listOf(
            g("物理化学", 3.5, 0.0, "2025-2", passed = false),
            g("有机化学", 4.0, 0.0, "2025-2", passed = false),
            g("线性代数", 3.0, 4.0, "2025-2")
        )
        val r = AcademicInsights.analyze(list)
        assertEquals(listOf("物理化学", "有机化学"), r.failedCourses)
        assertTrue(r.warnings.any { it.contains("2 门不及格") })
        // 学分统计：通过 3.0，总 10.5
        assertEquals(3.0, r.passedCredit, 0.001)
        assertEquals(10.5, r.totalCredit, 0.001)
    }

    @Test
    fun lowGpaTriggersWarning() {
        val list = listOf(
            g("A", 2.0, 1.5, "2026-1"),
            g("B", 2.0, 1.9, "2026-1")
        )
        val r = AcademicInsights.analyze(list)
        assertTrue(r.warnings.any { it.contains("低于 2.0") })
    }

    @Test
    fun emptyGradesProduceNoCard() {
        val r = AcademicInsights.analyze(emptyList())
        assertTrue(!r.hasAny)
        assertNull(r.currentTermGpa)
        assertNull(r.delta)
    }

    @Test
    fun zeroCreditCourseIsIgnored() {
        val list = listOf(
            g("形势与政策", 0.0, 5.0, "2026-1"),
            g("化工原理", 4.0, 3.0, "2026-1")
        )
        val r = AcademicInsights.analyze(list)
        assertEquals(1, r.termGpas.size)
        assertEquals(3.0, r.termGpas[0].second, 0.001)
    }

    @Test
    fun termLabelShowsYearAndSemester() {
        // 统一成「学年|第几学期」：2025-2 → 2025-2026|第2学期，2026-1 → 2026-2027|第1学期
        val list = listOf(
            g("A", 3.0, 3.0, "2025-2"),
            g("B", 3.0, 3.5, "2026-1")
        )
        val r = AcademicInsights.analyze(list)
        assertEquals("2025-2026|第2学期", r.termGpas[0].first)
        assertEquals("2026-2027|第1学期", r.termGpas[1].first)
    }

    @Test
    fun termLabelHandlesJiaoWuCodes() {
        // 教务真实口径：3/1 = 第1学期，12/2 = 第2学期，其它 = 短学期（不能把 3 当暑期）
        val list = listOf(
            g("A", 3.0, 3.0, "2024-3"),
            g("B", 3.0, 3.3, "2024-12"),
            g("C", 3.0, 3.6, "2025-3")
        )
        val r = AcademicInsights.analyze(list)
        assertEquals("2024-2025|第1学期", r.termGpas[0].first)
        assertEquals("2024-2025|第2学期", r.termGpas[1].first)
        assertEquals("2025-2026|第1学期", r.termGpas[2].first)
    }
}
