package it.trenilive.ui

import it.trenilive.domain.TrainRef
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

    @Test
    fun allRunsMoveToTheSameRomeDayPreservingTimesAndOrigins() {
        val now = millis(2026, 12, 31, 0, 15)
        val trains = listOf(
            TrainRef("10228", "S01645", millis(2026, 12, 30, 8, 30)),
            TrainRef("10228", "S01003", millis(2026, 12, 29, 17, 5)),
            TrainRef("9916", "italo", millis(2027, 1, 1, 23, 45)),
            TrainRef("23809", "S08539", millis(2026, 12, 31, 12, 0)),
            TrainRef("unknown", "origin", 0),
        )

        assertEquals(
            listOf(
                trains[0].copy(departureMillis = millis(2026, 12, 31, 8, 30)),
                trains[1].copy(departureMillis = millis(2026, 12, 31, 17, 5)),
                trains[2].copy(departureMillis = millis(2026, 12, 31, 23, 45)),
                trains[3],
                trains[4],
            ),
            monitorTrainsOnToday(trains, now),
        )
    }

    @Test
    fun collidingRunsMergeWithoutLosingTracking() {
        val now = millis(2026, 12, 31, 10, 0)
        val yesterday = TrainRef("10228", "S01645", millis(2026, 12, 30, 8, 30))
        val today = yesterday.copy(departureMillis = millis(2026, 12, 31, 8, 30))
        val other = TrainRef("23809", "S08539", millis(2026, 12, 29, 12, 0))

        assertEquals(
            listOf(today, other.copy(departureMillis = millis(2026, 12, 31, 12, 0))),
            monitorTrainsOnToday(listOf(yesterday, other, today), now),
        )
        assertEquals(listOf(today), monitorTrainsOnToday(listOf(yesterday, today), now))
    }
}
