package com.shu.qusthelper.compose

import org.junit.Assert.assertEquals
import org.junit.Test

class GradeCategoryMixTest {
    @Test fun preservesOfficialNamesAndDoesNotCallUnclassifiedCoursesElectives() {
        assertEquals(listOf("专业选修" to 2, "公共必修" to 1, "未标注课程性质" to 1),
            GradeCategoryMix.count(listOf("专业选修", "公共必修", " 专业选修 ", "")))
    }
}
