package it.trenilive.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MonitorScreenDateTest {
    private val rome = ZoneId.of("Europe/Rome")

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, rome).toInstant().toEpochMilli()

    @Test
    fun pastRunMovesToTodayAtSameTime() {
        val favourite = millis(2026, 12, 13, 8, 30)
        val now = millis(2026, 12, 18, 10, 0)

        assertEquals(millis(2026, 12, 18, 8, 30), departureOnToday(favourite, now))
    }

    @Test
    fun runOnTodayIsUnchanged() {
        val favourite = millis(2026, 12, 18, 17, 5)
        val now = millis(2026, 12, 18, 9, 0)

        assertEquals(favourite, departureOnToday(favourite, now))
    }
}
