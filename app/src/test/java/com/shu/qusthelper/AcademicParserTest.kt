package com.shu.qusthelper

import com.shu.qusthelper.compose.AcademicParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 成绩 / 考试解析。样例是从真实接口返回里裁出来的字段（含重复行），
 * 结构照抄教务系统，所以能验证"重复行去重""优秀/合格算通过""加权均分"等逻辑。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AcademicParserTest {

    private val gradesJson = """
    {"items":[
      {"kcmc":"武侠电影研究","cj":"95","jd":"4.50","xf":"2.0","kch":"D215050200","jxb_id":"43DB5426F30858B4E0630100007F9603",
       "xnm":"2025","xqm":"12","kkbmmc":"传媒学院","kcxzmc":"公选课"},
      {"kcmc":"武侠电影研究","cj":"95","jd":"4.50","xf":"2.0","kch":"D215050200","jxb_id":"43DB5426F30858B4E0630100007F9603",
       "xnm":"2025","xqm":"12","kkbmmc":"传媒学院","kcxzmc":"公选课"},
      {"kcmc":"化工原理A1","cj":"71","jd":"1.60","xf":"3.0","kch":"D201010111","jxb_id":"AAA1",
       "xnm":"2025","xqm":"12","kkbmmc":"化工学院","kcxzmc":"必修课"},
      {"kcmc":"大学物理实验B2","cj":"优秀","jd":"4.50","xf":"1.0","kch":"D2020","jxb_id":"BBB2",
       "xnm":"2025","xqm":"3","kkbmmc":"数理学院","kcxzmc":"必修课"},
      {"kcmc":"马克思主义基本原理","cj":"不及格","jd":"0","xf":"3.0","kch":"D2210","jxb_id":"CCC3",
       "xnm":"2024","xqm":"12","kkbmmc":"马克思主义学院","kcxzmc":"必修课"}
    ]}
    """.trimIndent()

    private val examsJson = """
    {"items":[
      {"kcmc":"化工原理A1","kssj":"2026-07-16(14:30-16:30)","cdmc":"1教203","cdxqmc":"四方校区",
       "ksfs":"笔试","jsxx":"02804/屈树国","zwxh":"27"},
      {"kcmc":"物理化学C","kssj":"2026-07-15(14:30-16:30)","cdmc":"2教218","cdxqmc":"四方校区",
       "ksfs":"笔试","jsxx":"04229/于晓","zwxh":""}
    ]}
    """.trimIndent()

    @Test
    fun duplicateRowsAreDeduped() {
        val g = AcademicParser.parseGrades(gradesJson)
        assertEquals("5 行里有 1 行是重复的，应该剩 4 门", 4, g.size)
        assertEquals(1, g.count { it.course == "武侠电影研究" })
    }

    @Test
    fun scoresAndCreditsAreParsed() {
        val g = AcademicParser.parseGrades(gradesJson).first { it.course == "化工原理A1" }
        assertEquals("71", g.score)
        assertEquals(3.0, g.credit, 0.001)
        assertTrue(g.passed)
        assertEquals("2025-2026-2", g.termLabel)
    }

    @Test
    fun passRulesCoverNumericAndWords() {
        assertTrue(AcademicParser.isPassed("95"))
        assertTrue(AcademicParser.isPassed("60"))
        assertFalse(AcademicParser.isPassed("59.5"))
        assertTrue(AcademicParser.isPassed("优秀"))
        assertTrue(AcademicParser.isPassed("合格"))
        assertFalse(AcademicParser.isPassed("不及格"))
        assertFalse(AcademicParser.isPassed("缺考"))
        assertFalse(AcademicParser.isPassed(""))
    }

    @Test
    fun gpaIsWeightedByCredit() {
        val g = AcademicParser.parseGrades(gradesJson)
        // (4.5*2 + 1.6*3 + 4.5*1 + 0*3) / (2+3+1+3) = 18.3 / 9 = 2.03
        val s = AcademicParser.summary(g)
        assertEquals(2.03, s.avgGpa, 0.01)
        assertEquals(9.0, s.gradedCredit, 0.01)
        assertEquals("总评字段要读到", "71", g.first { it.course == "化工原理A1" }.score)
        assertEquals(1.6, g.first { it.course == "化工原理A1" }.gpa!!, 0.001)
    }

    @Test
    fun termGpaCalculatedPerTerm() {
        val g = AcademicParser.parseGrades(gradesJson)
        val term2 = g.filter { it.termLabel == "2025-2026-2" }
        // (4.5*2 + 1.6*3) / 5 = 2.76
        assertEquals(2.76, AcademicParser.termGpa(term2), 0.01)
    }

    @Test
    fun summaryCountsOnlyPassedCredits() {
        val s = AcademicParser.summary(AcademicParser.parseGrades(gradesJson))
        assertEquals(4, s.courseCount)
        assertEquals(1, s.failedCount)
        // 2.0 + 3.0 + 1.0 通过；3.0 不及格不算
        assertEquals(6.0, s.passedCredit, 0.001)
        assertEquals(9.0, s.totalCredit, 0.001)
        // 加权：95*2 + 71*3 = 403 / 5 = 80.6（优秀不参与数值平均）
        assertEquals(80.6, s.weightedAvg, 0.05)
    }

    @Test
    fun examsAreParsedWithPlaceAndTime() {
        val e = AcademicParser.parseExams(examsJson)
        assertEquals(2, e.size)
        assertEquals("化工原理A1", e[0].course)
        assertEquals("1教203", e[0].place)
        assertEquals("四方校区", e[0].campus)
        assertEquals("屈树国", e[0].teacher)     // 教师字段 02804/屈树国 取名字
        assertEquals("27", e[0].seat)
        assertEquals("2026-07-16(14:30-16:30)", e[0].time)
    }

    @Test
    fun emptyAndBrokenJsonAreSafe() {
        assertTrue(AcademicParser.parseGrades(null).isEmpty())
        assertTrue(AcademicParser.parseGrades("{oops").isEmpty())
        assertTrue(AcademicParser.parseGrades("""{"items":[]}""").isEmpty())
        assertTrue(AcademicParser.parseExams("").isEmpty())
    }

    @Test
    fun termsSortNearToFar() {
        // "2025-3" 字符串比 "2025-12" 大，直接用字符串排会把春季排到秋季前面
        val keys = listOf("2024-12", "2025-3", "2025-12", "2024-3")
        val sorted = keys.sortedByDescending { AcademicParser.termSortKey(it) }
        assertEquals(
            "近→远：2025 春(12) → 2025 秋(3) → 2024 春(12) → 2024 秋(3)",
            listOf("2025-12", "2025-3", "2024-12", "2024-3"), sorted
        )
        assertTrue(AcademicParser.termSortKey("2026-3") > AcademicParser.termSortKey("2025-12"))
    }

    @Test
    fun examShareTextHasEverything() {
        val e = AcademicParser.parseExams(examsJson)[0]
        val text = AcademicParser.examShareText(e)
        assertTrue(text.contains("化工原理A1"))
        assertTrue(text.contains("2026-07-16(14:30-16:30)"))
        assertTrue(text.contains("1教203"))
        assertTrue(text.contains("座位：27"))
        assertTrue(text.contains("屈树国"))
    }

    @Test
    fun termKeysWalkBackwardsFromCurrent() {
        val autumn = AcademicParser.termKeys("2026", "3", 4)
        assertEquals(listOf("2026" to "3", "2025" to "12", "2025" to "3", "2024" to "12"), autumn)
        val spring = AcademicParser.termKeys("2026", "12", 3)
        assertEquals(listOf("2026" to "12", "2026" to "3", "2025" to "12"), spring)
    }
}
