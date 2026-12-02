package tv.quiet.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HdmiGearTest {
    @Test
    fun anLgVendorIdCountsAsAnLg() {
        val gear = connectedGear(listOf(HdmiNeighbor("Living Room", LG_VENDOR_ID)))
        assertTrue(gear.lg)
        assertFalse(gear.sonos)
    }

    @Test
    fun anLgDisplayNameCountsAsAnLg() {
        val gear = connectedGear(listOf(HdmiNeighbor("LG TV", 0)))
        assertTrue(gear.lg)
        assertFalse(gear.sonos)
    }

    @Test
    fun aSonosBeamNameCountsAsASonos() {
        val gear = connectedGear(listOf(HdmiNeighbor("Sonos Beam", 0)))
        assertTrue(gear.sonos)
        assertFalse(gear.lg)
    }

    @Test
    fun aSonosVendorIdCountsAsASonos() {
        val gear = connectedGear(listOf(HdmiNeighbor("Family Room", SONOS_VENDOR_ID)))
        assertTrue(gear.sonos)
        assertFalse(gear.lg)
    }

    @Test
    fun aTclOrSonyTvHasNeither() {
        val gear = connectedGear(
            listOf(
                HdmiNeighbor("TCL", 0),
                HdmiNeighbor("Sony TV", 0x080046),
            ),
        )
        assertFalse(gear.lg)
        assertFalse(gear.sonos)
    }

    @Test
    fun anEmptyListHasNeither() {
        val gear = connectedGear(emptyList())
        assertFalse(gear.lg)
        assertFalse(gear.sonos)
    }

    @Test
    fun bothDevicesOnTheSameTreeCount() {
        val gear = connectedGear(
            listOf(
                HdmiNeighbor("LG", LG_VENDOR_ID),
                HdmiNeighbor("Sonos Beam", SONOS_VENDOR_ID),
            ),
        )
        assertTrue(gear.lg)
        assertTrue(gear.sonos)
    }
}
