package com.shu.qusthelper.compose

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class FriendAvailabilityTest {
    private val start = LocalDate.parse("2026-12-07")
    private fun course(name: String, first: Int, last: Int) = Course(name, "room", "teacher", "1", setOf(1), 1, first, last)

    @Test fun shareUsesAbsoluteDateAndContainsOnlyBusySlots() {
        val mine = FriendAvailability.snapshot(listOf(course("private", 1, 4), course("other", 3, 6)), 1, start)
        val token = mine.encode()
        assertFalse(token.contains("private"))
        assertEquals(mine, FriendAvailability.decode(token))
        assertEquals(63, mine.busy.first())
        assertEquals((7..10).toList(), mine.commonFree(FriendAvailability.snapshot(emptyList(), 1, start))?.first())
    }

    @Test fun mismatchedWeekOrInvalidPayloadIsNotReportedAsFree() {
        val mine = FriendAvailability.snapshot(emptyList(), 1, start)
        assertNull(mine.commonFree(FriendAvailability.snapshot(emptyList(), 1, start.plusWeeks(1))))
        assertNull(FriendAvailability.decode(mine.encode().replace("Asia/Shanghai", "UTC")))
        assertNull(FriendAvailability.decode(mine.encode().dropLast(1)))
        assertNull(FriendAvailability.decode(mine.encode().replace(":0,", ":1024,")))
    }
}
