package tv.quiet.home

import java.io.File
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
    fun menuKeepsADownloadedUpdateWhenTheCheckFails() {
        val ready = UpdateCheck.Ready(
            DownloadedUpdate(File("quiet.apk"), RemoteVersion(61, "1.15.24")),
        )
        val available = UpdateOffer.Available("1.15.24")
        assertEquals(available, offerFromCheck(ready, UpdateOffer.Checking))
        assertEquals(UpdateOffer.Current, offerFromCheck(UpdateCheck.Current, available))
        assertEquals(available, offerFromCheck(UpdateCheck.Failed, available))
        assertEquals(UpdateOffer.Unreachable, offerFromCheck(UpdateCheck.Failed, UpdateOffer.Checking))
    }

    @Test
    fun newerCodeOnly() {
        assertTrue(isNewerRelease(37, 36))
        assertFalse(isNewerRelease(36, 36))
        assertFalse(isNewerRelease(35, 36))
    }

    @Test
    fun installsOnAClearShelfAtWake() {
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
            ),
        )
    }

    @Test
    fun progressSpansDownloadSessionAndInstall() {
        assertEquals(0f, updateFraction(UpdatePhase.Download, 0, 100))
        assertEquals(0.4f, updateFraction(UpdatePhase.Download, 50, 100)!!, 0.0001f)
        assertEquals(0.8f, updateFraction(UpdatePhase.Download, 100, 100)!!, 0.0001f)
        assertEquals(0.8f, updateFraction(UpdatePhase.Session, 0, 100)!!, 0.0001f)
        assertEquals(0.95f, updateFraction(UpdatePhase.Session, 100, 100)!!, 0.0001f)
        assertEquals(0.95f, updateFraction(UpdatePhase.Install, 0, 100)!!, 0.0001f)
        assertEquals(1f, updateFraction(UpdatePhase.Install, 100, 100)!!, 0.0001f)
        assertNull(updateFraction(UpdatePhase.Download, 10, 0))
        assertNull(updateFraction(UpdatePhase.Download, 10, -1))
    }

    @Test
    fun playbackAndTheAppListBlockAnUpdate() {
        assertFalse(clear(playing = true))
        assertFalse(clear(libraryOpen = true))
        assertFalse(clear(stationsOpen = true))
        assertTrue(clear())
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
