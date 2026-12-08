package com.shu.qusthelper.compose

import org.junit.Assert.assertEquals
import org.junit.Test

class GradeDistributionTest {
    @Test fun groupsNumericScoresWithoutTreatingTextAsZero() {
        assertEquals(
            listOf(1, 2, 2, 1, 2, 3),
            GradeDistribution.count(listOf(59.9, 60.0, 69.9, 70.0, 79.9, 80.0, 90.0, 100.0, null, Double.NaN, 101.0))
        )
    }

    @Test fun emptyGradesHaveZeroCounts() {
        assertEquals(List(6) { 0 }, GradeDistribution.count(emptyList()))
    }
}
