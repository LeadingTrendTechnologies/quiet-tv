package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppReadyTest {
    @Test
    fun realNamesAreReady() {
        assertTrue(appLabelReady("Netflix", "com.netflix.ninja"))
        assertTrue(appLabelReady("YouTube", "com.google.android.youtube.tv"))
    }

    @Test
    fun blankAndPackageFallbacksAreNotReady() {
        assertFalse(appLabelReady("", "com.netflix.ninja"))
        assertFalse(appLabelReady("   ", "com.netflix.ninja"))
        assertFalse(appLabelReady("com.netflix.ninja", "com.netflix.ninja"))
        assertFalse(appLabelReady("ninja", "com.netflix.ninja"))
        assertFalse(appLabelReady("NINJA", "com.netflix.ninja"))
    }

    @Test
    fun dockLabelsWaitForEveryPinnedApp() {
        val dock = listOf("com.netflix.ninja", CHANNELS_DOCK_ID, "com.disney.disneyplus")
        val ready = listOf(
            TvApp("com.netflix.ninja", "Netflix"),
            TvApp("com.disney.disneyplus", "Disney+"),
        )
        assertTrue(dockLabelsReady(dock, ready))
        assertFalse(dockLabelsReady(dock, null))
        assertFalse(
            dockLabelsReady(
                dock,
                listOf(TvApp("com.netflix.ninja", "Netflix")),
            ),
        )
        assertFalse(
            dockLabelsReady(
                dock,
                listOf(
                    TvApp("com.netflix.ninja", "com.netflix.ninja"),
                    TvApp("com.disney.disneyplus", "Disney+"),
                ),
            ),
        )
    }

    @Test
    fun channelsTileDoesNotBlockDockLabels() {
        val dock = listOf(CHANNELS_DOCK_ID)
        assertTrue(dockLabelsReady(dock, emptyList()))
        assertTrue(dockLabelsReady(dock, listOf(TvApp("com.netflix.ninja", "Netflix"))))
    }

    @Test
    fun queryLooksCompleteOnlyWhenAppsAndDockLabelsAreReady() {
        val dock = listOf("com.netflix.ninja", CHANNELS_DOCK_ID)
        assertFalse(appsQueryLooksComplete(null, dock))
        assertFalse(appsQueryLooksComplete(emptyList(), dock))
        assertFalse(
            appsQueryLooksComplete(
                listOf(TvApp("com.netflix.ninja", "ninja")),
                dock,
            ),
        )
        assertTrue(
            appsQueryLooksComplete(
                listOf(TvApp("com.netflix.ninja", "Netflix")),
                dock,
            ),
        )
        assertTrue(
            appsQueryLooksComplete(
                listOf(TvApp("com.disney.disneyplus", "Disney+")),
                listOf(CHANNELS_DOCK_ID),
            ),
        )
    }

    @Test
    fun displayLabelFallsBackAfterRetries() {
        assertEquals("Netflix", displayAppLabel("Netflix", "com.netflix.ninja"))
        assertEquals("ninja", displayAppLabel("", "com.netflix.ninja"))
        assertEquals("ninja", displayAppLabel("com.netflix.ninja", "com.netflix.ninja"))
        assertEquals("ninja", displayAppLabel("ninja", "com.netflix.ninja"))
        assertEquals(
            listOf("Netflix", "ninja"),
            withDisplayLabels(
                listOf(
                    TvApp("com.netflix.ninja", "Netflix"),
                    TvApp("com.example.ninja", ""),
                ),
            ).map { it.label },
        )
    }
}
