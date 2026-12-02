package tv.quiet.home

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeKeyTest {
    @Test
    fun firstPressAfterAPauseSendsTheOpeningStep() {
        assertTrue(
            shouldNudgeVolume(
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                nowMs = 5_000,
                lastMs = 0,
            ),
        )
    }

    @Test
    fun theNextPressInTheSameBurstDoesNot() {
        assertFalse(
            shouldNudgeVolume(
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                nowMs = 5_400,
                lastMs = 5_000,
            ),
        )
    }

    @Test
    fun aHeldRepeatAndAReleaseDoNot() {
        assertFalse(
            shouldNudgeVolume(
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.ACTION_DOWN,
                repeatCount = 1,
                nowMs = 8_000,
                lastMs = 0,
            ),
        )
        assertFalse(
            shouldNudgeVolume(
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.ACTION_UP,
                repeatCount = 0,
                nowMs = 8_000,
                lastMs = 0,
            ),
        )
        assertFalse(
            shouldNudgeVolume(
                KeyEvent.KEYCODE_VOLUME_MUTE,
                KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                nowMs = 8_000,
                lastMs = 0,
            ),
        )
    }
}
