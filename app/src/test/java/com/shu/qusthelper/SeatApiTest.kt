package com.shu.qusthelper

import com.shu.qusthelper.compose.SeatApi
import com.shu.qusthelper.compose.SeatDot
import com.shu.qusthelper.compose.SeatFavorites
import com.shu.qusthelper.compose.SeatSeg
import com.shu.qusthelper.compose.SeatState
import com.shu.qusthelper.compose.SegKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 座位接口解析：样本来自真机抓包（seatMenu / reserve），字段缺失也不能崩 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SeatApiTest {

    private val menuJson = """
        {"code":0,"message":"查询成功","data":[
          {"id":1,"name":"崂山校区","totalCount":3447,"remainCount":2997,"children":[
            {"id":1,"name":"崂山图书馆","totalCount":1476,"remainCount":1033,"children":[
              {"id":43,"name":"二楼报纸阅览室","totalCount":360,"remainCount":340,"property":0},
              {"id":50,"name":"二楼明德大厅","totalCount":180,"remainCount":173,"property":0}
            ]},
            {"id":2,"name":"活动场地","totalCount":10,"remainCount":10,"children":[
              {"id":99,"name":"篮球场","totalCount":1,"remainCount":1,"property":1}
            ]}
          ]},
          {"id":2,"name":"四方校区","totalCount":900,"remainCount":700,"children":[
            {"id":14,"name":"四方图书馆","totalCount":400,"remainCount":300,"children":[
              {"id":76,"name":"工科图书阅览室 ","totalCount":76,"remainCount":60,"property":0}
            ]}
          ]}
        ]}
    """.trimIndent()

    private val reserveJson = """
        {"code":0,"message":"查询成功","data":[
          {"devId":2984,"devSn":2727,"devName":"SFGK-001","devStatus":0,"devProp":2,
           "coordinate":"23.722628,77.561837","roomId":76,"roomName":"工科图书阅览室 ",
           "labName":"四方图书馆","openStart":"08:00","openEnd":"22:00",
           "openTimes":[{"openStartTime":"08:00","openEndTime":"22:00"}],"resvRule":{"ruleId":1},"resvInfo":[]},
          {"devId":2985,"devSn":2728,"devName":"SFGK-002","devStatus":0,
           "coordinate":"23.722628,80.561837","roomId":76,"roomName":"工科图书阅览室 ",
           "openTimes":[{"openStartTime":"08:00","openEndTime":"22:00"}],"resvRule":{"ruleId":1},"resvInfo":[]},
          {"devId":2986,"devSn":2729,"devName":"SFGK-003","devStatus":2,
           "coordinate":"26.722628,77.561837","roomId":76,"roomName":"工科图书阅览室 ",
           "openTimes":[{"openStartTime":"08:00","openEndTime":"22:00"}],"resvRule":{"ruleId":1},
           "resvInfo":[{"startTime":"2026-12-07 08:00:00","endTime":"2026-12-07 22:00:00","resvStatus":1093}]}
        ]}
    """.trimIndent()

    @Test
    fun parsesRoomsAndSkipsActivityVenues() {
        val rooms = SeatApi.parseMenu(menuJson)
        assertEquals(3, rooms.size)
        assertEquals("二楼报纸阅览室", rooms[0].name)
        assertEquals(340, rooms[0].remain)
        assertEquals(360, rooms[0].total)
        assertTrue(rooms[0].path.contains("崂山"))
        assertFalse("property=1 的活动场地先不收", rooms.any { it.roomId == 99 })
        assertEquals(76, rooms.last().roomId)
        assertEquals("工科图书阅览室", rooms.last().name)   // 尾部空格被 trim
    }

    @Test
    fun parsesSeatsWithCoordinates() {
        val seats = SeatApi.parseSeats(reserveJson, 0L)   // 固定时刻，别让 22 点后跑测试把空闲变不可约
        assertEquals(3, seats.size)
        assertEquals("SFGK-001", seats[0].sn)
        assertEquals(23.722628f, seats[0].x, 0.0001f)
        assertEquals(77.561837f, seats[0].y, 0.0001f)
        assertEquals(SeatState.FREE, seats[0].state)
        assertEquals(SeatState.TAKEN, seats[2].state)
        assertEquals("08:00", seats[2].resvInfo.single().start)   // 日期前缀被剥掉
    }

    @Test
    fun layoutSortsByRowThenColumn() {
        val sorted = SeatApi.layout(SeatApi.parseSeats(reserveJson, 0L))
        assertEquals(listOf("SFGK-001", "SFGK-003", "SFGK-002"), sorted.map { it.sn })
    }

    @Test
    fun reservePathCarriesRoomAndDate() {
        assertEquals(
            "ic-web/reserve?roomIds=76&resvDates=20261207&sysKind=8",
            SeatApi.reservePath(76, "20261207")
        )
        assertEquals("ic-web/seatMenu", SeatApi.MENU_PATH)
    }

    @Test
    fun sifangLibraryExcludesOtherCampusesAndStudyRooms() {
        val mixed = menuJson.replace("四方图书馆", "图书馆").replace(
            "{\"id\":14", "{\"name\":\"自习教室\",\"children\":[{\"id\":72,\"name\":\"三教\"}]},{\"id\":14")
        assertEquals(listOf(76), SeatApi.parseSifangLibrary(mixed).map { it.roomId })
    }

    @Test
    fun seatsWithoutCoordinatesStillHaveAListEntry() {
        val seats = SeatApi.parseSeats("""{"data":[{"devId":42,"devName":"A-01","coordinate":null}]}""")
        assertEquals("A-01", seats.single().sn)
        assertFalse(seats.single().x.isFinite())
    }

    @Test
    fun mobileHomeDoesNotBecomePartOfTheApiPath() {
        assertEquals("https://example.test/https/school/ic-web/seatMenu",
            SeatApi.menuUrl("https://example.test/https/school/mobile.html#/ic/homePage"))
    }

    @Test
    fun seatStatesFollowSchoolColors() {
        val noon = 0L
        val open = listOf(SeatSeg("08:00", "22:00"))
        assertEquals(SeatState.FREE, SeatApi.stateOf(open, emptyList(), true, true, false, "22:00", 0, noon))
        // 整天被约走 → 黄
        assertEquals(SeatState.TAKEN, SeatApi.stateOf(open, listOf(SeatSeg("08:00", "22:00", 64)), true, true, false, "22:00", 0, noon))
        // 只约走一上午 → 部分占用（黄绿），而不是灰
        assertEquals(SeatState.PARTIAL, SeatApi.stateOf(open, listOf(SeatSeg("08:00", "12:00", 64)), true, true, false, "22:00", 0, noon))
        assertEquals(SeatState.PARTIAL, SeatApi.stateOf(open, listOf(SeatSeg("08:00", "12:00", 2048)), true, true, false, "22:00", 0, noon))
        assertEquals(SeatState.CLOSED, SeatApi.stateOf(open, emptyList(), true, false, false, "22:00", 0, noon))   // 无规则
        assertEquals(SeatState.CLOSED, SeatApi.stateOf(open, emptyList(), true, true, true, "22:00", 0, noon))    // onlyView
    }

    @Test
    fun segmentsMarkBookedPartialPastAndFree() {
        // 用 UTC 纪元构造北京墙钟：10:00 北京 = 02:00 UTC，19:00 北京 = 11:00 UTC
        val now = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 2, 0, 0)
        }.timeInMillis
        val dot = SeatDot(
            sn = "A-1", devId = 1, x = 0f, y = 0f, state = SeatState.PARTIAL, roomName = "",
            openTimes = listOf(
                SeatSeg("08:00", "12:00"),
                SeatSeg("13:30", "17:30"),
                SeatSeg("18:30", "22:00")
            ),
            resvInfo = listOf(SeatSeg("08:00", "10:30", 64))
        )
        val views = SeatApi.segmentsFor(dot, now)
        // 08:00-12:00 被 08:00-10:30 的预约切成两段
        assertEquals(SegKind.RESERVED, views[0].kind)
        assertEquals(SegKind.FREE, views[1].kind)
        assertEquals(SegKind.FREE, views[2].kind)
        // 已过的时段
        val pastNow = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 11, 0, 0)
        }.timeInMillis
        assertEquals(SegKind.PAST, SeatApi.segmentsFor(dot, pastNow)[0].kind)
    }

    @Test
    fun timeNormalizationKeepsHhmm() {
        assertEquals("08:00", SeatApi.hhmm("2026/12/07 08:00"))
        assertEquals("08:00", SeatApi.hhmm("2026-12-07 08:00:00"))   // 真机 resvInfo 的完整格式
        assertEquals("13:30", SeatApi.hhmm("13:30"))
        assertEquals("", SeatApi.hhmm(""))
        assertEquals("", SeatApi.hhmm("abc"))
    }

    @Test
    fun slotsExpandOpenTimesByHalfHour() {
        val dot = SeatDot("A", 1, 0f, 0f, SeatState.FREE, "", openTimes = listOf(SeatSeg("08:00", "22:00")))
        val s = SeatApi.slots(dot, 30)
        assertEquals("08:00", s.first())
        assertEquals("21:30", s.last())
        assertEquals(28, s.size)
    }

    @Test
    fun soldOutWhenRemainingFreeTimeIsAllPast() {
        // 上午空闲、下午被约满：下午时段看就是「已约满」，不是笼统的「部分占用」
        val open = listOf(SeatSeg("08:00", "22:00"))
        val booked = listOf(SeatSeg("10:30", "22:00", 64))
        val evening = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 11, 0, 0)
        }.timeInMillis  // 北京 19:00
        assertEquals(SeatState.SOLD_OUT, SeatApi.stateOf(open, booked, true, true, false, "22:00", 0, evening))
        // 上午时段看还空闲 → 部分占用
        val morning = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 1, 0, 0)
        }.timeInMillis  // 北京 09:00
        assertEquals(SeatState.PARTIAL, SeatApi.stateOf(open, booked, true, true, false, "22:00", 0, morning))
    }

    @Test
    fun slotsDefaultToFiveMinutes() {
        val dot = SeatDot("A", 1, 0f, 0f, SeatState.FREE, "", openTimes = listOf(SeatSeg("08:00", "22:00")))
        val s = SeatApi.slots(dot)
        assertEquals("08:00", s.first())
        assertEquals("08:05", s[1])
        assertEquals("21:55", s.last())
        assertEquals(168, s.size)
    }

    @Test
    fun bucketFreeChecksTimeBucketsWithFutureFreeTime() {
        val evening = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 11, 0, 0)
        }.timeInMillis  // 北京 19:00
        val morningFree = SeatDot(
            "A", 1, 0f, 0f, SeatState.PARTIAL, "",
            openTimes = listOf(SeatSeg("08:00", "22:00")),
            resvInfo = listOf(SeatSeg("12:00", "22:00", 64))
        )
        val morning = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 1, 0, 0)
        }.timeInMillis  // 北京 09:00
        assertTrue(SeatApi.bucketFree(morningFree, "08:00", "12:00", morning))   // 上午还有空
        assertFalse(SeatApi.bucketFree(morningFree, "12:00", "18:00", evening))  // 下午约满
        assertFalse(SeatApi.bucketFree(morningFree, "18:00", "22:00", evening))
    }

    @Test
    fun durationLabelSaysHoursAndMinutes() {
        assertEquals("共 2 小时", SeatApi.durationLabel("08:00", "10:00"))
        assertEquals("共 1 小时 30 分钟", SeatApi.durationLabel("08:00", "09:30"))
        assertEquals("共 45 分钟", SeatApi.durationLabel("08:00", "08:45"))
    }

    @Test
    fun seatFavoritesRoundTrip() {
        assertEquals("3,7,12", SeatFavorites.encodeSeats(setOf(12, 3, 7)))
        assertEquals(setOf(3, 7, 12), SeatFavorites.decodeSeats("3,7,12"))
        assertEquals(emptySet<Int>(), SeatFavorites.decodeSeats("x"))
        assertEquals(setOf(1, 2), SeatFavorites.toggleSeat(setOf(1), 2))
        assertEquals(emptySet<Int>(), SeatFavorites.toggleSeat(setOf(1), 1))
    }

    @Test
    fun defaultRangeStartsAfterNowAndLastsOneHour() {
        // 北京 20:03 → 开始档 20:05，结束 21:05
        val now = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 12, 3, 0)
        }.timeInMillis
        val dot = SeatDot("A", 1, 0f, 0f, SeatState.FREE, "", openTimes = listOf(SeatSeg("08:00", "22:00")))
        assertEquals("20:05" to "21:05", SeatApi.defaultRange(dot, now))
    }

    @Test
    fun clampToFutureLiftsStartedSegmentsAndDropsPastOnes() {
        // 北京 20:00 整
        val now = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 12, 0, 0)
        }.timeInMillis
        val clamped = SeatApi.clampToFuture(
            listOf(SeatSeg("08:00", "22:00"), SeatSeg("19:00", "19:30")), now
        )
        assertEquals(listOf(SeatSeg("20:05", "22:00")), clamped)
    }

    @Test
    fun parsesOwnReservationsAndStatusBits() {
        val json = """
            {"code":0,"data":[
              {"resvDevInfoList":[{"devName":"SFWW-005","roomName":"外文期刊阅览室 "}],"resvBeginTime":1796727600000,"resvEndTime":1796731200000,"resvStatus":2,"uuid":"u1"},
              {"resvDevInfoList":[{"devName":"SFWW-006","roomName":"外文期刊阅览室 "}],"resvBeginTime":1796695200000,"resvEndTime":1796702400000,"resvStatus":4,"uuid":"u2"},
              {"resvDevInfoList":[{"devName":"SFWW-007","roomName":"外文期刊阅览室 "}],"resvBeginTime":1796630400000,"resvEndTime":1796637600000,"resvStatus":2048,"uuid":"u3"}
            ]}
        """.trimIndent()
        val list = SeatApi.parseOwnReservations(json)
        assertEquals(3, list.size)
        assertEquals("外文期刊阅览室 · SFWW-005", list[0].targetName)
        assertEquals("12-08 19:00-20:00", SeatApi.ownTimeText(list[0].begin, list[0].end))
        assertEquals("未生效", SeatApi.ownStatusText(2))
        assertEquals("已生效", SeatApi.ownStatusText(4))
        assertEquals("暂离", SeatApi.ownStatusText(2048))
        assertEquals("已完成", SeatApi.ownStatusText(128))
        assertEquals("审核中", SeatApi.ownStatusText(256))
        assertTrue(SeatApi.canCancel(2))
        assertTrue(!SeatApi.canCancel(4))
    }

    @Test
    fun allowedDatesStartsTodayAndDashes() {
        val now = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 4, 0, 0)
        }.timeInMillis
        val dates = SeatApi.allowedDates(1440, now)
        assertEquals(2, dates.size)
        assertEquals("20261207", dates[0].first)
        assertTrue(dates[0].second.startsWith("今天"))
        assertEquals("20261208", dates[1].first)
        assertTrue(dates[1].second.startsWith("明天"))
        assertEquals("2026-12-08", SeatApi.dashDate("20261208"))
    }

    @Test
    fun nonBit64StatusesAlsoOccupyTomorrowSegments() {
        // 明天列表里预约记录的状态是 1093/1029 这类组合位（含 2 未生效 / 4 已生效 / 1024 审核通过），没有 64 也要算占用
        val dot = SeatDot(
            "SFWW-001", 1, 0f, 0f, SeatState.PARTIAL, "",
            openTimes = listOf(SeatSeg("08:00", "22:00")),
            resvInfo = listOf(SeatSeg("18:00", "20:00", 1029))
        )
        val views = SeatApi.segmentsFor(dot, 0L)
        assertTrue(views.any { it.seg == SeatSeg("18:00", "20:00") && it.kind == SegKind.RESERVED })
        assertTrue(!SeatApi.freeDuring(dot, "19:00", "20:00", 0L))
        assertTrue(SeatApi.freeDuring(dot, "10:00", "11:00", 0L))
    }

    @Test
    fun freeDuringCoversWholeRangeOrNot() {
        val dot = SeatDot(
            "SFWW-001", 1, 0f, 0f, SeatState.FREE, "",
            openTimes = listOf(SeatSeg("08:00", "22:00")),
            resvInfo = listOf(SeatSeg("10:00", "12:00", 64))
        )
        // 未来日期（now=0）：10:00-12:00 被约 → false；19:00-20:00 空 → true
        assertTrue(!SeatApi.freeDuring(dot, "10:00", "12:00", 0L))
        assertTrue(SeatApi.freeDuring(dot, "19:00", "20:00", 0L))
        assertTrue(SeatApi.freeDuring(dot, "18:00", "20:30", 0L))
        // 今天（now=北京 08:30）：开始已过会把起点抬到 now，08:30-09:00 仍空 → true
        val now = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 7, 0, 30, 0)
        }.timeInMillis
        assertTrue(SeatApi.freeDuring(dot, "08:00", "09:00", now))
        // 整段都在过去 → false
        assertTrue(!SeatApi.freeDuring(dot, "07:00", "07:30", now))
    }

    @Test
    fun parsesLogonNameForSessionOwner() {
        assertEquals(
            "2401010632",
            SeatApi.parseLogonName("""{"code":0,"data":{"accNo":143675,"logonName":"2401010632","trueName":"张皓然"}}""")
        )
        assertEquals(null, SeatApi.parseLogonName("""{"code":1,"message":"未登录"}"""))
    }

    @Test
    fun stampMillisUsesBeijingTime() {
        val ms = SeatApi.stampMillis("2026-12-08", "19:00")
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+08:00"))
        cal.timeInMillis = ms
        assertEquals(19, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(java.util.Calendar.MINUTE))
        assertEquals(8, cal.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(0L, SeatApi.stampMillis("", "19:00"))
    }

    @Test
    fun badJsonReturnsEmpty() {
        assertTrue(SeatApi.parseMenu("not json").isEmpty())
        assertTrue(SeatApi.parseSeats("{}").isEmpty())
        assertTrue(SeatApi.parseSeats(null).isEmpty())
    }
}
