package tv.quiet.home

import android.media.tv.TvInputInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceControlsTest {
    @Test
    fun keepsANetworkName() {
        assertEquals("Troyer", cleanSsid("\"Troyer\""))
        assertEquals("Troyer", cleanSsid("Troyer"))
    }

    @Test
    fun dropsAHiddenNetworkName() {
        assertNull(cleanSsid("<unknown ssid>"))
        assertNull(cleanSsid("\"<unknown ssid>\""))
        assertNull(cleanSsid("  "))
        assertNull(cleanSsid(null))
    }

    @Test
    fun keepsHardwareInputs() {
        assertTrue(isDeviceInput(TvInputInfo.TYPE_HDMI, "com.tcl.tvinput/.TvPassThroughService/HW15"))
        assertTrue(isDeviceInput(TvInputInfo.TYPE_TUNER, "com.tcl.tvinput/.TunerInputService/HW2"))
        assertTrue(isDeviceInput(TvInputInfo.TYPE_COMPOSITE, "com.tcl.tvinput/.TvPassThroughService/HW3"))
        assertTrue(isDeviceInput(9, "com.tcl.tvinput/.TvPassThroughService/HW15"))
        assertTrue(isDeviceInput(TvInputInfo.TYPE_OTHER, "com.example/.Hdmi", passthrough = true))
        assertFalse(isDeviceInput(TvInputInfo.TYPE_TUNER, "tv.pluto.android/com.paramount.android.pplus.feature.tif.impl.service.TifService"))
        assertFalse(isDeviceInput(TvInputInfo.TYPE_OTHER, "com.peacocktv.peacockandroid/preview"))
        assertFalse(isDeviceInput(TvInputInfo.TYPE_TUNER, "com.google.android.videos/.tv.usecase.tvinput.playback.TvInputService"))
    }

    @Test
    fun namesHardwareTypeCodes() {
        val sources = presentSources(
            listOf(
                ListedInput("com.tcl.tvinput/.TvPassThroughService/HW15", 9, ""),
                ListedInput("com.tcl.tvinput/.TvPassThroughService/HW16", 9, ""),
                ListedInput("com.tcl.tvinput/.TunerInputService/HW2", 2, ""),
            ),
        )
        assertEquals(listOf("HDMI 1", "HDMI 2", "TV"), sources.map { it.label })
    }

    @Test
    fun namesHdmiPortsInOrder() {
        val sources = presentSources(
            listOf(
                ListedInput("com.tcl.tvinput/.TunerInputService/HW2", TvInputInfo.TYPE_TUNER, ""),
                ListedInput("com.tcl.tvinput/.TvPassThroughService/HW17", TvInputInfo.TYPE_HDMI, ""),
                ListedInput("com.tcl.tvinput/.TvPassThroughService/HW15", TvInputInfo.TYPE_HDMI, "HDMI1"),
                ListedInput("com.tcl.tvinput/.TvPassThroughService/HW16", TvInputInfo.TYPE_HDMI, ""),
                ListedInput("com.tcl.tvinput/.TvPassThroughService/HW3", TvInputInfo.TYPE_COMPOSITE, ""),
            ),
        )
        assertEquals(listOf("HDMI 1", "HDMI 2", "HDMI 3", "TV", "AV"), sources.map { it.label })
    }

    @Test
    fun listsTheTclPorts() {
        data class Row(val id: String, val type: Int, val pass: Boolean, val label: String)
        val rows = listOf(
            Row("com.google.android.videos/.tv.usecase.tvinput.playback.TvInputService", 0, false, "Google Play Movies & TV"),
            Row("tv.pluto.android/com.paramount.android.pplus.feature.tif.impl.service.TifService", 0, false, "Pluto TV"),
            Row("com.peacocktv.peacockandroid/com.peacock.peacocktv.recs.PreviewVideoInputService", 0, false, "Peacock TV"),
            Row("com.tcl.tvinput/.TvPassThroughService/HW3", 1001, true, ""),
            Row("com.tcl.tvinput/.TvPassThroughService/HW17", 1007, true, ""),
            Row("com.tcl.tvinput/.TunerInputService/HW2", 0, false, "Antenna TV"),
            Row("com.tcl.tvinput/.TvPassThroughService/HW15", 1007, true, "HDMI1"),
            Row("com.tcl.channelplus/com.tcl.iptv.service.InputService", 0, false, "TCL Channel"),
            Row("com.tcl.tvinput/.TvPassThroughService/HW16", 1007, true, ""),
        )
        val listed = rows.mapNotNull { row ->
            if (!isDeviceInput(row.type, row.id, row.pass)) null
            else ListedInput(row.id, normalizeInputType(row.type), row.label)
        }
        assertEquals(
            listOf("HDMI 1", "HDMI 2", "HDMI 3", "Antenna TV", "AV"),
            presentSources(listed).map { it.label },
        )
    }

    @Test
    fun channelsInputIsTheAntennaOrCableTuner() {
        val inputs = listOf(
            ListedInput("com.tcl.tvinput/.TvPassThroughService/HW15", TvInputInfo.TYPE_HDMI, "HDMI 1"),
            ListedInput("com.tcl.tvinput/.TunerInputService/HW2", 0, "Antenna TV"),
            ListedInput("tv.pluto.android/com.paramount.android.pplus.feature.tif.impl.service.TifService", 0, "Pluto TV"),
        )
        assertEquals("com.tcl.tvinput/.TunerInputService/HW2", broadcastInput(inputs)?.id)
        assertEquals(
            "CABLE",
            broadcastInput(
                listOf(
                    ListedInput("HDMI_1", TvInputInfo.TYPE_HDMI, "HDMI 1"),
                    ListedInput("CABLE", 0, "Antenna/Cable"),
                ),
            )?.id,
        )
        assertNull(
            broadcastInput(
                listOf(ListedInput("com.tcl.tvinput/.TvPassThroughService/HW15", TvInputInfo.TYPE_HDMI, "HDMI 1")),
            ),
        )
    }
}
