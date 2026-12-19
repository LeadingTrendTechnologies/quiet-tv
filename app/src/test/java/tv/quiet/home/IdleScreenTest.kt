package tv.quiet.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleScreenTest {
    @Test
    fun holdsTheScreenWhileIdleIsPlaying() {
        assertTrue(
            shouldHoldIdleScreen(
                chromeVisible = false,
                homeStarted = true,
                updating = false,
            ),
        )
    }

    @Test
    fun releasesTheScreenWhenChromeIsVisible() {
        assertFalse(
            shouldHoldIdleScreen(
                chromeVisible = true,
                homeStarted = true,
                updating = false,
            ),
        )
    }

    @Test
    fun releasesTheScreenWhenHomeIsNotStarted() {
        assertFalse(
            shouldHoldIdleScreen(
                chromeVisible = false,
                homeStarted = false,
                updating = false,
            ),
        )
    }

    @Test
    fun releasesTheScreenDuringAnUpdate() {
        assertFalse(
            shouldHoldIdleScreen(
                chromeVisible = false,
                homeStarted = true,
                updating = true,
            ),
        )
    }
}
