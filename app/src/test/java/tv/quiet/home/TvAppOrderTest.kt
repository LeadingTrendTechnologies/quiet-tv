package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Test

class TvAppOrderTest {
    @Test
    fun installedAppsComeFirstInAlphabeticalOrder() {
        val apps = listOf(
            TvApp("com.hulu.livingroomplus", "Hulu", installed = false),
            TvApp("com.google.android.youtube.tv", "YouTube"),
            TvApp("com.netflix.ninja", "Netflix"),
            TvApp("com.tubitv", "Tubi", installed = false),
            TvApp("com.apple.atve.androidtv.appletv", "Apple TV"),
        )
        assertEquals(
            listOf("Apple TV", "Netflix", "YouTube", "Hulu", "Tubi"),
            sortTvApps(apps).map { it.label },
        )
    }

    @Test
    fun appsPagePutsPinnedAppsFirstInDockOrder() {
        val apps = listOf(
            TvApp("com.hulu.livingroomplus", "Hulu", installed = false),
            TvApp("com.google.android.youtube.tv", "YouTube"),
            TvApp("com.netflix.ninja", "Netflix"),
            TvApp("com.tubitv", "Tubi", installed = false),
            TvApp("com.apple.atve.androidtv.appletv", "Apple TV"),
            TvApp("com.disney.disneyplus", "Disney+"),
        )
        val dock = listOf(
            "com.disney.disneyplus",
            CHANNELS_DOCK_ID,
            "com.netflix.ninja",
            "com.missing",
        )
        assertEquals(
            listOf("Disney+", "Netflix", "Apple TV", "YouTube", "Hulu", "Tubi"),
            orderTvApps(apps, dock).map { it.label },
        )
    }
}
