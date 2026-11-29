package tv.quiet.home

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoFavoritesTest {
    @Test
    fun readsFavoritePhotoAddresses() {
        val json = """
            {"mediaItems":[
              {"baseUrl":"https://lh3.googleusercontent.com/abc"},
              {"baseUrl":"https:\/\/lh3.googleusercontent.com\/def"}
            ]}
        """.trimIndent()
        assertEquals(
            listOf(
                "https://lh3.googleusercontent.com/abc",
                "https://lh3.googleusercontent.com/def",
            ),
            favoriteBaseUrls(json),
        )
    }

    @Test
    fun sizesTheDownload() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1920-h1080",
            photoDownloadUrl("https://lh3.googleusercontent.com/abc"),
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1920-h1080",
            photoDownloadUrl("https://lh3.googleusercontent.com/abc=w100"),
        )
    }
}
