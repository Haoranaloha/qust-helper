package com.shu.qusthelper.compose

import org.junit.Assert.*
import org.junit.Test

class ScheduleInsightTest {
    private fun c(from: Int, to: Int) = Course("测试课", "", "", "", setOf(1), 1, from, to)

    @Test fun mergedOverlapsDoNotCreateFakeGapsOrDoubleCount() {
        val result = ScheduleInsight.of(listOf(c(1, 4), c(3, 4), c(5, 6)))
        assertEquals(6, result.periods)
        assertEquals(1, result.longClasses)
        assertEquals(listOf(110), result.gaps)
    }

    @Test fun aLateFirstClassDoesNotCountMorningAsFreeTimeBetweenClasses() {
        assertEquals(emptyList<Int>(), ScheduleInsight.of(listOf(c(7, 8))).gaps)
    }

    @Test fun emptyDayHasNoClassesOrGaps() {
        assertEquals(0, ScheduleInsight.of(emptyList()).periods)
        assertEquals(emptyList<Int>(), ScheduleInsight.of(emptyList()).gaps)
    }
}
