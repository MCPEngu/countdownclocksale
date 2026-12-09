package com.mcpengu1.countdownclocksale.time

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SecondBoundaryTest {

    @Test
    fun beforeTheEpoch_isStillAlignedToWholeSeconds() {
        assertEquals(59, SecondBoundary.secondOfMinute(-1))
        assertEquals(59, SecondBoundary.secondOfMinute(-1000))
        assertEquals(58, SecondBoundary.secondOfMinute(-1001))
    }

    @Test
    fun secondOfMinute_matchesTheCalendar_inWholeMinuteZones() {
        // Including negative offsets and the half/quarter-hour zones.
        for (id in listOf("UTC", "Asia/Ho_Chi_Minh", "America/St_Johns", "Asia/Kathmandu", "Pacific/Pago_Pago")) {
            val cal = Calendar.getInstance(TimeZone.getTimeZone(id))
            for (t in listOf(0L, 1_793_000_123L, 1_793_059_999L, 1_761_523_200_000L, 1_761_523_259_999L)) {
                cal.timeInMillis = t
                assertEquals("$id $t", cal.get(Calendar.SECOND), SecondBoundary.secondOfMinute(t))
            }
        }
    }
}
