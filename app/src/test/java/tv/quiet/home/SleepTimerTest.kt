package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SleepTimerTest {
    @Test
    fun keepsTheChoices() {
        assertEquals(15 * 60_000L, sleepDurationMillis(15 * 60_000L))
        assertEquals(30 * 60_000L, sleepDurationMillis(30 * 60_000L))
        assertEquals(60 * 60_000L, sleepDurationMillis(60 * 60_000L))
        assertEquals(90 * 60_000L, sleepDurationMillis(90 * 60_000L))
        assertEquals(120 * 60_000L, sleepDurationMillis(120 * 60_000L))
    }

    @Test
    fun offDisablesTheTimer() {
        assertNull(sleepDurationMillis(SLEEP_OFF))
    }

    @Test
    fun unknownValuesStayOff() {
        assertNull(sleepDurationMillis(0L))
        assertNull(sleepDurationMillis(45_000L))
        assertNull(sleepDurationMillis(45 * 60_000L))
    }

    @Test
    fun remainingTimeCountsDown() {
        assertEquals(42 * 60_000L, sleepRemainingMillis(1_000_000L + 42 * 60_000L, 1_000_000L))
        assertNull(sleepRemainingMillis(0L, 1_000_000L))
        assertNull(sleepRemainingMillis(1_000_000L, 1_000_000L))
        assertNull(sleepRemainingMillis(999_000L, 1_000_000L))
    }

    @Test
    fun remainingMinutesRoundUp() {
        assertEquals(42, sleepRemainingMinutes(42 * 60_000L))
        assertEquals(43, sleepRemainingMinutes(42 * 60_000L + 1L))
        assertEquals(1, sleepRemainingMinutes(1L))
        assertEquals(0, sleepRemainingMinutes(0L))
    }
}
