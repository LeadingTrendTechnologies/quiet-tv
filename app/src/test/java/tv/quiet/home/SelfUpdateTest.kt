package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfUpdateTest {
    @Test
    fun readsTheReleaseVersion() {
        val parsed = parseRemoteVersion(
            """
            {
              "versionCode": 37,
              "versionName": "1.15.0"
            }
            """.trimIndent(),
        )
        assertEquals(37L, parsed?.versionCode)
        assertEquals("1.15.0", parsed?.versionName)
        val swapped = parseRemoteVersion("""{"versionName":"1.15.0","versionCode":37}""")
        assertEquals(37L, swapped?.versionCode)
        assertEquals("1.15.0", swapped?.versionName)
    }

    @Test
    fun ignoresABodyThatIsNotAVersion() {
        assertNull(parseRemoteVersion(""))
        assertNull(parseRemoteVersion("not json"))
        assertNull(parseRemoteVersion("""{"versionName":"1.15.0"}"""))
        assertNull(parseRemoteVersion("""{"versionCode":0,"versionName":"1.15.0"}"""))
        assertNull(parseRemoteVersion("""{"versionCode":37,"versionName":""}"""))
    }

    @Test
    fun newerCodeOnly() {
        assertTrue(isNewerRelease(37, 36))
        assertFalse(isNewerRelease(36, 36))
        assertFalse(isNewerRelease(35, 36))
    }

    @Test
    fun installWaitsUntilTheClockIsAlone() {
        assertFalse(
            canApplyUpdate(
                homeStarted = true,
                onHomeShelf = true,
                libraryOpen = false,
                sportsOpen = false,
                inputsOpen = false,
                channelsOpen = false,
                stationsOpen = false,
                idlePickerOpen = false,
                playing = false,
                movingDock = false,
                clockOnly = false,
                idleEnabled = true,
            ),
        )
        assertTrue(
            canApplyUpdate(
                homeStarted = true,
                onHomeShelf = true,
                libraryOpen = false,
                sportsOpen = false,
                inputsOpen = false,
                channelsOpen = false,
                stationsOpen = false,
                idlePickerOpen = false,
                playing = false,
                movingDock = false,
                clockOnly = true,
                idleEnabled = true,
            ),
        )
    }

    @Test
    fun playbackAndTheAppListBlockAnUpdate() {
        assertFalse(clear(playing = true))
        assertFalse(clear(libraryOpen = true))
        assertFalse(clear(stationsOpen = true))
        assertTrue(clear())
    }

    @Test
    fun idleOffStillUpdatesOnAClearHome() {
        assertTrue(
            canApplyUpdate(
                homeStarted = true,
                onHomeShelf = true,
                libraryOpen = false,
                sportsOpen = false,
                inputsOpen = false,
                channelsOpen = false,
                stationsOpen = false,
                idlePickerOpen = false,
                playing = false,
                movingDock = false,
                clockOnly = false,
                idleEnabled = false,
            ),
        )
    }

    private fun clear(
        playing: Boolean = false,
        libraryOpen: Boolean = false,
        stationsOpen: Boolean = false,
    ): Boolean {
        return homeIsClear(
            homeStarted = true,
            onHomeShelf = true,
            libraryOpen = libraryOpen,
            sportsOpen = false,
            inputsOpen = false,
            channelsOpen = false,
            stationsOpen = stationsOpen,
            idlePickerOpen = false,
            playing = playing,
            movingDock = false,
        )
    }
}
