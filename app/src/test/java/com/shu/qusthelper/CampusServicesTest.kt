package com.shu.qusthelper.compose

import org.junit.Assert.*
import org.junit.Test

class CampusServicesTest {
    @Test fun learningUsesOnlyOfficialPublishedUserEntrypoints() {
        assertEquals("https://qust.fanya.chaoxing.com/portal", CampusServices.LEARNING_SCHOOL)
        assertEquals("https://i.chaoxing.com", CampusServices.LEARNING_WEB)
        assertEquals("https://student.qust.edu.cn/info/1272/12529.htm", CampusServices.LEARNING_GUIDE)
    }
    @Test fun usesTheConfirmedProvidersInsteadOfUjing() {
        assertEquals(listOf("智慧笑联", "一合物联", "大白U帮", "青科大座位预约"), CampusServices.entries.map { it.provider })
        assertEquals(listOf("com.xiaolian.prometheus", "com.zhuochi.hydream"), CampusServices.entries.mapNotNull { it.androidPackage })
    }

    @Test fun listsAllFourRoomsShownUnderSifangLibrary() {
        assertEquals(listOf("外文期刊阅览室", "工科图书阅览室", "文理图书阅览室", "科技期刊阅览室"), CampusServices.sifangLibraryRooms)
        assertTrue(CampusServices.SIFANG_PERIODICALS.endsWith("#/ic/seatPredetermine/75"))
    }

    @Test fun libraryHasTheSchoolPortalAndSchoolRules() {
        val library = CampusServices.entries.single { it.provider == "青科大座位预约" }
        assertEquals("https://portal.qust.edu.cn/", library.openUrl)
        assertEquals("https://nic.qust.edu.cn/info/1022/1997.htm", library.guideUrl)
        assertTrue(library.detail.contains("青岛科技大学图书馆"))
        assertTrue(library.detail.contains("企业微信"))
    }
}
