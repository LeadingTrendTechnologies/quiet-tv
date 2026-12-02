package tv.quiet.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkEdgeTest {
    @Test
    fun whiteEdgeNeedsADarkRing() {
        assertTrue(artworkEdgeIsLight(8, 8) { _, _ -> WHITE })
    }

    @Test
    fun darkEdgeKeepsTheWhiteRing() {
        assertFalse(artworkEdgeIsLight(8, 8) { _, _ -> DARK })
    }

    @Test
    fun transparentEdgeKeepsTheWhiteRing() {
        assertFalse(artworkEdgeIsLight(8, 8) { _, _ -> TRANSPARENT })
    }

    @Test
    fun whiteCenterWithADarkEdgeKeepsTheWhiteRing() {
        assertFalse(
            artworkEdgeIsLight(8, 8) { x, y ->
                if (x == 0 || y == 0 || x == 7 || y == 7) DARK else WHITE
            },
        )
    }

    private companion object {
        const val WHITE = (255 shl 24) or (255 shl 16) or (255 shl 8) or 255
        const val DARK = (255 shl 24) or (20 shl 16) or (20 shl 8) or 20
        const val TRANSPARENT = (255 shl 16) or (255 shl 8) or 255
    }
}
