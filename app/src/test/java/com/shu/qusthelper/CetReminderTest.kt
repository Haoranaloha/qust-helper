package com.shu.qusthelper.compose

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class CetReminderTest {
    @Test fun datesAreStrictAndReminderUsesBeijingTime() {
        val now = Instant.parse("2026-12-11T01:00:00Z")
        assertEquals(Instant.parse("2026-12-11T12:30:00Z"), CetReminder.next("2026-12-11", "20:30", now))
        assertNull(CetReminder.next("2026-02-30", "20:30", now))
        assertNull(CetReminder.next("2026-12-12", "24:00", now))
        assertNull(CetReminder.next("2026-12-11", "09:00", now))
    }
}
