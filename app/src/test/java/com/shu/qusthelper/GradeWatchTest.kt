package com.shu.qusthelper

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GradeWatchTest {
    private fun row(id: String, score: String): String = """{"kch":"$id","kcmc":"课程$id","cj":"$score"}"""
    private fun data(vararg rows: String) = GradeWatch.parse("""{"items":[${rows.joinToString(",")}]}""")!!

    @Test fun firstSuccessIsSilentAndLaterNewGradesAreDetectedOnce() {
        val first = GradeWatch.compare(null, data(row("A", "80")))
        assertTrue(first.added.isEmpty())
        val next = GradeWatch.compare(first.seen, data(row("A", "85"), row("B", "优秀")))
        assertEquals(listOf("课程B"), next.added)
        assertTrue(GradeWatch.compare(next.seen, data(row("B", "优秀"))).added.isEmpty())
    }

    @Test fun emptyOrTemporarilyMissingRowsNeverEraseSeenAndUnreleasedIsIgnored() {
        val first = GradeWatch.compare(null, data(row("A", "80")))
        val blank = GradeWatch.compare(first.seen, data(row("B", "")))
        assertEquals(first.seen, blank.seen)
        assertTrue(GradeWatch.compare(blank.seen, data(row("A", "80"))).added.isEmpty())
    }

    @Test fun invalidResponseIsNotAnEmptyBaseline() {
        assertNull(GradeWatch.parse("<html>登录</html>"))
        assertNull(GradeWatch.parse("{}"))
        assertNull(GradeWatch.parse("""{"totalResult":2,"items":[${row("A", "80")}]}"""))
        assertEquals(emptyMap<String, String>(), GradeWatch.parse("""{"items":[]}"""))
    }
}
