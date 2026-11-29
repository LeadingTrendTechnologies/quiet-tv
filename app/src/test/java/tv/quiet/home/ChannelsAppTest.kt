package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelsAppTest {
    private val apps = listOf(
        TvApp("com.example.xumo", "Xumo"),
        TvApp("com.example.pluto", "Pluto TV"),
    )

    @Test
    fun returnsTheSavedApp() {
        assertEquals(apps[0], chosenChannelsApp("com.example.xumo", apps))
    }

    @Test
    fun missingPackageIsUnset() {
        assertNull(chosenChannelsApp("com.example.gone", apps))
    }

    @Test
    fun blankSavedValueIsUnset() {
        assertNull(chosenChannelsApp(null, apps))
        assertNull(chosenChannelsApp("", apps))
        assertNull(chosenChannelsApp("  ", apps))
    }
}
