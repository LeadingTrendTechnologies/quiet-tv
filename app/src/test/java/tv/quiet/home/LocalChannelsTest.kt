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
    fun externalInputsReadTheDevicesInsideTheTvResponse() {
        val json = """
            {"type":"response","id":"inputs","payload":{"devices":[
              {"id":"HDMI_1","label":"HDMI 1","appId":"com.webos.app.hdmi1"},
              {"id":"TV","label":"Antenna/Cable","appId":"com.webos.app.livetv"}
            ],"returnValue":true}}
        """.trimIndent()
        val inputs = externalInputs(json)
        assertEquals(listOf("HDMI_1", "TV"), inputs.map { it.id })
        assertEquals("Antenna/Cable", inputs[1].label)
        assertEquals("TV", antennaInputId(inputs))
    }

    @Test
    fun channelsOpensLiveTvWhenTheListHasNoTuner() {
        val hdmiOnly = externalInputs(
            """{"type":"response","id":"inputs","payload":{"devices":[{"id":"HDMI_1","label":"HDMI 1"}],"returnValue":true}}""",
        )
        val calls = lgChannelsCalls(hdmiOnly)
        assertEquals("ssap://system.launcher/launch", calls[0].uri)
        assertEquals("com.webos.app.livetv", calls[0].appId)
        assertEquals("TV", calls[1].inputId)
    }

    @Test
    fun arcOutputIsLeftAlone() {
        assertNull(arcSoundOutput("external_arc"))
        assertNull(arcSoundOutput("soundbar"))
        assertEquals("external_arc", arcSoundOutput("tv_speaker"))
        assertEquals("external_arc", arcSoundOutput(null))
        assertTrue(lgReturned("""{"returnValue": true}"""))
        assertFalse(lgReturned("""{"returnValue":false}"""))
    }

    @Test
    fun channelsSwitchesToTheAntennaInputBeforeLaunching() {
        val inputs = listOf(
            TvExternalInput("HDMI_1", "HDMI 1"),
            TvExternalInput("TV", "Antenna/Cable"),
        )
        val calls = lgChannelsCalls(inputs)
        assertEquals("ssap://tv/switchInput", calls[0].uri)
        assertEquals("TV", calls[0].inputId)
        assertEquals("com.webos.app.livetv", calls[1].appId)
    }

    @Test
    fun baseUrlTagIsReadFromDiscovery() {
        val url = "http://10.0.0.8:80"
        val body = url.toByteArray()
        val packet = byteArrayOf(0x00, 0x03, 0x00, 0x00, 0x2A, body.size.toByte()) + body
        assertEquals(url, hdhrBaseUrl(packet, packet.size))
    }
}
