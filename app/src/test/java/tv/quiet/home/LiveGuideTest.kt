package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveGuideTest {
    @Test
    fun recognizesYouTubeTvChannels() {
        assertTrue(isYouTubeTvSource("com.google.android.youtube.tvunplugged", null, null))
        assertTrue(isYouTubeTvSource(null, null, "https://tv.youtube.com/watch/abc"))
        assertFalse(isYouTubeTvSource("com.netflix.ninja", null, null))
        assertFalse(isYouTubeTvSource(null, "tv.pluto.android/input", null))
    }

    @Test
    fun airingFractionClampsToTheProgram() {
        assertEquals(0.5f, airingFraction(1_500L, 1_000L, 2_000L), 0.001f)
        assertEquals(0f, airingFraction(500L, 1_000L, 2_000L), 0.001f)
        assertEquals(1f, airingFraction(3_000L, 1_000L, 2_000L), 0.001f)
        assertEquals(0f, airingFraction(1_500L, 2_000L, 2_000L), 0.001f)
    }
}
