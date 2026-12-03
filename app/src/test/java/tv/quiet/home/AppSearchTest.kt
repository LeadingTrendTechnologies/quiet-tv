package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearchTest {
    private val netflix = TvApp("com.netflix.ninja", "Netflix")
    private val pluto = TvApp("com.example.pluto", "Pluto TV")
    private val apps = listOf(netflix, pluto)

    @Test
    fun exactNameLaunches() {
        val match = matchAppQuery("Netflix", apps)
        assertEquals(netflix, match.launch)
        assertEquals("Netflix", match.query)
        assertEquals(listOf(netflix), match.shown)
    }

    @Test
    fun openLaunchAndStartLaunch() {
        assertEquals(netflix, matchAppQuery("open Netflix", apps).launch)
        assertEquals(netflix, matchAppQuery("Launch Netflix", apps).launch)
        assertEquals(pluto, matchAppQuery("start Pluto TV", apps).launch)
        assertEquals("Pluto TV", matchAppQuery("start  Pluto TV", apps).query)
    }

    @Test
    fun partialStaysAFilter() {
        val match = matchAppQuery("net", apps)
        assertNull(match.launch)
        assertEquals(listOf(netflix), match.shown)
        assertEquals("net", match.query)
    }

    @Test
    fun partialDoesNotIncludeOtherApps() {
        val match = matchAppQuery("open plu", apps)
        assertNull(match.launch)
        assertEquals(listOf(pluto), match.shown)
    }

    @Test
    fun emptyShowsEveryApp() {
        val match = matchAppQuery("   ", apps)
        assertNull(match.launch)
        assertEquals(apps, match.shown)
        assertEquals("", match.query)
    }

    @Test
    fun twoExactNamesDoNotLaunch() {
        val twin = TvApp("com.example.other", "Netflix")
        val match = matchAppQuery("Netflix", listOf(netflix, twin))
        assertNull(match.launch)
        assertEquals(listOf(netflix, twin), match.shown)
    }

    @Test
    fun caseDoesNotMatter() {
        val match = matchAppQuery("NETFLIX", apps)
        assertEquals(netflix, match.launch)
    }

    @Test
    fun trailingPunctuationStillMatches() {
        val match = matchAppQuery("Netflix.", apps)
        assertEquals(netflix, match.launch)
        assertEquals("Netflix", match.query)
    }

    @Test
    fun playSearchOpensTheStoreForTheCleanedName() {
        val targets = playStoreSearchTargets("open Netflix.")
        assertEquals("market://search?q=Netflix", targets[0])
        assertEquals("https://play.google.com/store/search?q=Netflix&c=apps", targets[1])
    }

    @Test
    fun playSearchEncodesSpaces() {
        assertEquals(
            "market://search?q=Pluto%20TV",
            playStoreSearchTargets("start Pluto TV")[0],
        )
    }

    @Test
    fun blankPlaySearchHasNoIntent() {
        assertTrue(playStoreSearchTargets("   ").isEmpty())
    }
}
