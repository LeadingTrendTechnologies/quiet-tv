package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IdleDelayTest {
    @Test
    fun keepsTheChoices() {
        assertEquals(30_000L, idleDelayMillis(30_000L))
        assertEquals(60_000L, idleDelayMillis(60_000L))
        assertEquals(DEFAULT_IDLE_MS, idleDelayMillis(DEFAULT_IDLE_MS))
        assertEquals(5 * 60_000L, idleDelayMillis(5 * 60_000L))
        assertEquals(10 * 60_000L, idleDelayMillis(10 * 60_000L))
    }

    @Test
    fun offDisablesTheClock() {
        assertNull(idleDelayMillis(IDLE_OFF))
    }

    @Test
    fun unknownValuesFallBackToTwoMinutes() {
        assertEquals(DEFAULT_IDLE_MS, idleDelayMillis(0L))
        assertEquals(DEFAULT_IDLE_MS, idleDelayMillis(45_000L))
        assertEquals(DEFAULT_IDLE_MS, idleDelayMillis(15 * 60_000L))
    }
}
