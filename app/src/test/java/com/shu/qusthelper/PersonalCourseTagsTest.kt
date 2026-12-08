package com.shu.qusthelper.compose

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonalCourseTagsTest {
    @Test fun togglingOneTermDoesNotTagTheSameNamedCourseInAnotherTerm() {
        val a = PersonalCourseTags.key("2025-3", "选修课", "2.0")
        val b = PersonalCourseTags.key("2025-12", "选修课", "2.0")
        val marked = PersonalCourseTags.toggle(emptySet(), a)
        assertEquals(setOf(a), marked)
        assertEquals(1, listOf(a, b).count { it in marked })
        assertEquals(emptySet<String>(), PersonalCourseTags.toggle(marked, a))
    }
}
