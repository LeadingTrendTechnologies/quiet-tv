package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperIndexTest {
    @Test
    fun staysOnFirstUntilIntervalElapses() {
        assertEquals(0, wallpaperIndex(0L, 0L, 60_000L, 6))
        assertEquals(0, wallpaperIndex(59_999L, 0L, 60_000L, 6))
    }

    @Test
    fun advancesAndWraps() {
        assertEquals(1, wallpaperIndex(60_000L, 0L, 60_000L, 6))
        assertEquals(5, wallpaperIndex(5 * 60_000L, 0L, 60_000L, 6))
        assertEquals(0, wallpaperIndex(6 * 60_000L, 0L, 60_000L, 6))
    }

    @Test
    fun emptyOrBadInterval() {
        assertEquals(0, wallpaperIndex(10_000L, 0L, 60_000L, 0))
        assertEquals(0, wallpaperIndex(10_000L, 0L, 0L, 6))
    }

    @Test
    fun doesNotGoNegativeWhenAnchorIsAhead() {
        assertEquals(0, wallpaperIndex(1_000L, 5_000L, 60_000L, 6))
    }

    @Test
    fun seedKeepsInstalledAppsInDockOrder() {
        val installed = listOf(
            "com.netflix.ninja",
            "com.tubitv",
            "com.android.tv.settings",
            "com.apple.atve.androidtv.appletv",
        )
        assertEquals(
            listOf(
                "com.apple.atve.androidtv.appletv",
                "com.netflix.ninja",
                "com.tubitv",
            ),
            seedDock(installed),
        )
    }

    @Test
    fun moveDockItemReordersAndIgnoresBadIndexes() {
        val dock = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), moveDockItem(dock, 0, 1))
        assertEquals(listOf("a", "c", "b"), moveDockItem(dock, 2, 1))
        assertEquals(dock, moveDockItem(dock, 0, 0))
        assertEquals(dock, moveDockItem(dock, -1, 0))
        assertEquals(dock, moveDockItem(dock, 0, 3))
    }

    @Test
    fun dockEditKeepsFocusOnTheRow() {
        val dock = listOf("a", "b", "c")
        assertEquals("b", dockFocusAfterEdit(moveDockItem(dock, 1, 0), "b"))
        assertEquals("b", dockFocusAfterEdit(moveDockItem(dock, 1, 2), "b"))
        assertEquals("c", dockFocusAfterRemove(dock, "b"))
        assertEquals("b", dockFocusAfterRemove(dock, "c"))
        assertEquals("b", dockFocusAfterRemove(listOf("a", "b"), "a"))
        assertNull(dockFocusAfterRemove(listOf("a"), "a"))
        assertEquals("a", dockFocusAfterRemove(dock, "missing"))
    }

    @Test
    fun channelsTileAppendsOnceAndKeepsItsPlace() {
        assertEquals(listOf("a", CHANNELS_DOCK_ID), withChannelsTile(listOf("a")))
        assertEquals(listOf(CHANNELS_DOCK_ID, "a"), withChannelsTile(listOf(CHANNELS_DOCK_ID, "a")))
        assertEquals(listOf(CHANNELS_DOCK_ID), withChannelsTile(emptyList()))
    }

    @Test
    fun keptDockDropsMissingPackagesAndKeepsChannels() {
        val dock = listOf("com.gone", CHANNELS_DOCK_ID, "com.here")
        assertEquals(
            listOf(CHANNELS_DOCK_ID, "com.here"),
            keptDock(dock) { it == "com.here" },
        )
    }

    @Test
    fun seedStopsAtTheDockLimit() {
        assertEquals(2, seedDock(DOCK_SEED, limit = 2).size)
        assertEquals(emptyList<String>(), seedDock(DOCK_SEED, limit = 0))
    }

    @Test
    fun backdropClipUsesTheWallpaperName() {
        assertEquals("coast.mp4", backdropClip("coast.jpg"))
        assertEquals("snow.mp4", backdropClip("snow.jpg"))
        assertEquals("coast.mp4", backdropClip("coast"))
    }

    @Test
    fun wallpaperCatalogHasTwentyUniqueStills() {
        assertEquals(20, WALLPAPERS.size)
        val stems = WALLPAPERS.map { it.first.substringBeforeLast('.') }
        assertEquals(stems.size, stems.toSet().size)
    }

    @Test
    fun backdropCatalogHasTwentyClips() {
        assertEquals(20, BACKDROP_CLIPS.size)
        assertEquals(BACKDROP_CLIPS.size, BACKDROP_CLIPS.toSet().size)
        BACKDROP_CLIPS.forEach { clip ->
            assertTrue(clip.endsWith(".mp4"))
            assertTrue(WALLPAPERS.any { it.first == backdropPoster(clip) })
        }
    }

    @Test
    fun seasonFollowsTheNorthernCalendar() {
        assertEquals(Season.WINTER, seasonFor(12))
        assertEquals(Season.WINTER, seasonFor(1))
        assertEquals(Season.WINTER, seasonFor(2))
        assertEquals(Season.SPRING, seasonFor(3))
        assertEquals(Season.SPRING, seasonFor(5))
        assertEquals(Season.SUMMER, seasonFor(6))
        assertEquals(Season.SUMMER, seasonFor(8))
        assertEquals(Season.AUTUMN, seasonFor(9))
        assertEquals(Season.AUTUMN, seasonFor(11))
    }

    @Test
    fun seasonClipsMatchTheTimeOfYear() {
        val winter = clipsForSeason(Season.WINTER)
        val summer = clipsForSeason(Season.SUMMER)
        val autumn = clipsForSeason(Season.AUTUMN)
        assertTrue(winter.contains("snow.mp4"))
        assertTrue(!winter.contains("lavender.mp4"))
        assertTrue(summer.contains("lavender.mp4"))
        assertTrue(!summer.contains("snow.mp4"))
        assertTrue(autumn.contains("autumn.mp4"))
        Season.entries.forEach { season ->
            val clips = clipsForSeason(season)
            assertTrue(clips.isNotEmpty())
            clips.forEach { clip -> assertTrue(BACKDROP_CLIPS.contains(clip)) }
        }
        val covered = Season.entries.flatMap { clipsForSeason(it) }.toSet()
        assertEquals(BACKDROP_CLIPS.toSet(), covered)
    }

    @Test
    fun backdropCacheKeepsThePlayingClipAndTheNext() {
        assertEquals(
            setOf("coast.mp4", "coast.mp4.partial", "alpine.mp4", "alpine.mp4.partial"),
            backdropFilesToKeep("coast.mp4", "alpine.mp4"),
        )
        assertEquals(
            setOf("coast.mp4", "coast.mp4.partial"),
            backdropFilesToKeep("coast.mp4", null),
        )
        assertEquals(emptySet<String>(), backdropFilesToKeep(null, null))
        assertEquals(
            "https://github.com/LeadingTrendTechnologies/quiet-tv/releases/download/backdrops/coast.mp4",
            backdropClipUrl("coast.mp4"),
        )
    }

    @Test
    fun nextJazzMountStartsOnMellowSmoothJazz() {
        assertEquals(
            listOf("https://stream.ella-radio.de/ella-mellow-smooth-jazz/mp3-192/"),
            JAZZ_MOUNTS,
        )
        assertEquals(JAZZ_MOUNTS[0], nextJazzMount(null))
        assertEquals(JAZZ_MOUNTS[0], nextJazzMount(JAZZ_MOUNTS[0]))
        assertEquals(JAZZ_MOUNTS[0], nextJazzMount("https://example.invalid/nope"))
    }

    @Test
    fun randomOtherIndexSkipsTheCurrent() {
        val count = 6
        for (current in 0 until count) {
            val seen = (0 until count - 1).map { randomOtherIndex(current, count, it) }.toSet()
            assertEquals((0 until count).filter { it != current }.toSet(), seen)
        }
    }

    @Test
    fun randomOtherIndexCanOpenOnAny() {
        val seen = (0 until 6).map { randomOtherIndex(-1, 6, it) }.toSet()
        assertEquals((0 until 6).toSet(), seen)
    }

    @Test
    fun randomOtherIndexFoldsANegativeRoll() {
        assertEquals(5, randomOtherIndex(-1, 6, -1))
        assertEquals(5, randomOtherIndex(0, 6, -1))
    }

    @Test
    fun randomOtherIndexSingleChoice() {
        assertEquals(0, randomOtherIndex(0, 1, 4))
        assertEquals(0, randomOtherIndex(-1, 0, 3))
    }

    @Test
    fun waitIsTheRemainderOfTheInterval() {
        assertEquals(40_000L, millisUntilNext(20_000L, 0L, 60_000L))
        assertEquals(60_000L, millisUntilNext(60_000L, 0L, 60_000L))
        assertEquals(1L, millisUntilNext(59_999L, 0L, 60_000L))
    }
}
