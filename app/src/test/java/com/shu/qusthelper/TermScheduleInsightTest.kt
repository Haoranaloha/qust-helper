package com.shu.qusthelper.compose

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class TermScheduleInsightTest {
    @Test fun countsUniquePeriodsAndDaysOnTheActualCourseWeeks() {
        fun c(weeks: Set<Int>, first: Int, last: Int) = Course("test", "", "", "", weeks, 1, first, last)
        val summary = TermScheduleInsight.of(listOf(c(setOf(1, 2), 1, 4), c(setOf(1), 3, 10), c(setOf(19), 9, 10)))
        assertEquals(14, summary.periods)
        assertEquals(2, summary.classDays)
        assertEquals(2, summary.earlyDays)
        assertEquals(1, summary.eveningDays)
        assertEquals(BigDecimal("100.00"), summary.estimate("1400"))
        assertNull(summary.estimate("-1"))
        assertNull(TermScheduleInsight.of(emptyList()).estimate("1400"))
    }
}
