package tv.quiet.home

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepButtonTest {
    @Test
    fun reservedKeysStayWithTheTv() {
        assertTrue(sleepKeyReserved(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(sleepKeyReserved(KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(sleepKeyReserved(KeyEvent.KEYCODE_ENTER))
        assertTrue(sleepKeyReserved(KeyEvent.KEYCODE_BACK))
        assertTrue(sleepKeyReserved(KeyEvent.KEYCODE_HOME))
        assertTrue(sleepKeyReserved(KeyEvent.KEYCODE_VOLUME_UP))
        assertTrue(sleepKeyReserved(KeyEvent.KEYCODE_VOLUME_MUTE))
        assertTrue(sleepKeyReserved(KeyEvent.KEYCODE_POWER))
        assertFalse(sleepKeyAssignable(KeyEvent.KEYCODE_BACK))
        assertFalse(sleepKeyAssignable(0))
    }

    @Test
    fun spareButtonsCanBeAssigned() {
        assertTrue(sleepKeyAssignable(KeyEvent.KEYCODE_MENU))
        assertTrue(sleepKeyAssignable(KeyEvent.KEYCODE_INFO))
        assertTrue(sleepKeyAssignable(KeyEvent.KEYCODE_GUIDE))
        assertTrue(sleepKeyAssignable(KeyEvent.KEYCODE_PROG_RED))
        assertTrue(sleepKeyAssignable(4514))
    }

    @Test
    fun savedKeysClearAndMatch() {
        assertNull(sleepSavedKey(SLEEP_KEY_NONE))
        assertNull(sleepSavedKey(KeyEvent.KEYCODE_HOME))
        assertEquals(KeyEvent.KEYCODE_MENU, sleepSavedKey(KeyEvent.KEYCODE_MENU))
        assertTrue(sleepKeyMatches(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_MENU))
        assertFalse(sleepKeyMatches(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO))
        assertFalse(sleepKeyMatches(null, KeyEvent.KEYCODE_MENU))
    }
}
