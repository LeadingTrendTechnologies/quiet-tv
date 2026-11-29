package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalChannelsTest {
    @Test
    fun tunerRowsKeepBroadcastAndPlainInputs() {
        assertTrue(isLocalTunerChannel("TYPE_ATSC_T", "tuner/1", null))
        assertTrue(isLocalTunerChannel("TYPE_OTHER", "hdhr/1", null))
        assertTrue(isLocalTunerChannel("TYPE_OTHER", "hdhr/1", "  "))
        assertFalse(isLocalTunerChannel("TYPE_PREVIEW", "preview/1", null))
        assertFalse(isLocalTunerChannel("TYPE_OTHER", "app/1", "intent://watch"))
        assertFalse(isLocalTunerChannel("TYPE_OTHER", null, null))
        assertFalse(isLocalTunerChannel("", "tuner/1", null))
    }

    @Test
    fun lineupReadsNumberNameUrlAndDrm() {
        val parsed = parseLineup(
            """
            [
              {"GuideNumber":"2.1","GuideName":"WCBS","URL":"http://10.0.0.8/auto/v2.1"},
              {"GuideNumber":"4.1","GuideName":"WNBC","URL":"http://10.0.0.8/auto/v4.1","Tags":"favorite,drm"}
            ]
            """.trimIndent(),
        )
        assertEquals(2, parsed.size)
        assertEquals("2.1", parsed[0].number)
        assertEquals("WCBS", parsed[0].name)
        assertEquals("http://10.0.0.8/auto/v2.1", parsed[0].url)
        assertFalse(parsed[0].drm)
        assertTrue(parsed[1].drm)
    }

    @Test
    fun mergePrefersHdhrForTheSameNumber() {
        val tuner = listOf(LocalStation(name = "Tuner", number = "2.1", channelId = 9L))
        val hdhr = listOf(LocalStation(name = "WCBS", number = "2.1", streamUrl = "http://tv/2.1"))
        val merged = mergeLocalStations(hdhr, tuner)
        assertEquals(1, merged.size)
        assertEquals("http://tv/2.1", merged[0].streamUrl)
        assertEquals("WCBS", merged[0].name)
    }

    @Test
    fun antennaInputSkipsHdmi() {
        val inputs = listOf(
            TvExternalInput("HDMI_1", "HDMI 1"),
            TvExternalInput("HDMI_2", "Streamer"),
            TvExternalInput("CABLE", "Cable"),
            TvExternalInput("ANTENNA", "Live TV"),
        )
        assertEquals("ANTENNA", antennaInputId(inputs))
        assertEquals("CABLE", antennaInputId(listOf(TvExternalInput("HDMI_1", "HDMI 1"), TvExternalInput("CABLE", "Cable"))))
        assertNull(antennaInputId(listOf(TvExternalInput("HDMI_1", "HDMI 1"))))
    }

    @Test
    fun baseUrlTagIsReadFromDiscovery() {
        val url = "http://10.0.0.8:80"
        val body = url.toByteArray()
        val packet = byteArrayOf(0x00, 0x03, 0x00, 0x00, 0x2A, body.size.toByte()) + body
        assertEquals(url, hdhrBaseUrl(packet, packet.size))
    }
}
