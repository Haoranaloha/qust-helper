package com.shu.qusthelper.compose

import org.junit.Assert.*
import org.junit.Test

class GraduateDirectoryTest {
    @Test fun filtersByIntakeYearAndMatchesInstitutionOrMajorCode() {
        val selected = GraduateDirectory.search(2027, " 青岛科技 085602 ")
        assertTrue(selected.isNotEmpty())
        assertTrue(selected.all { it.year == 2027 && it.code == "085602" && it.school == "青岛科技大学" })
        assertTrue(selected.all { it.url.startsWith("https://yzs.qust.edu.cn/") })
        assertTrue(GraduateDirectory.search(2026, "青岛科技").isNotEmpty())
        assertTrue(GraduateDirectory.search(2028, "").isEmpty())
    }

    @Test fun listsBothSchoolsForChemicalEngineeringInTheSameIntake() {
        val selected = GraduateDirectory.search(2027, "085602")
        assertEquals(setOf("青岛科技大学", "中国石油大学（华东）"), selected.map { it.school }.toSet())
        assertTrue(selected.any { it.plan.contains("72") && it.plan.contains("不含") })
    }
}
