package io.github.jzadl.betterglasses.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCatalogParserTest {
    @Test
    fun `parses a json array of names`() {
        val names = MediaCatalogParser.parse("""["clip.mp4","photo.jpg"]""")
        assertEquals(listOf("clip.mp4", "photo.jpg"), names)
    }

    @Test
    fun `parses an object with a files array and paths`() {
        val names = MediaCatalogParser.parse(
            """{"files":[{"name":"DCIM/a.mp4"},{"fileName":"b.jpg"}]}""",
        )
        assertEquals(listOf("a.mp4", "b.jpg"), names)
    }

    @Test
    fun `parses a nested list and removes duplicates`() {
        val names = MediaCatalogParser.parse(
            """{"items":[{"path":"x.mp4"},{"path":"x.mp4"},{"name":"y.mp4"}]}""",
        )
        assertEquals(listOf("x.mp4", "y.mp4"), names)
    }

    @Test
    fun `falls back to plain text lines and ignores comments`() {
        val names = MediaCatalogParser.parse(
            """
            # catalogue
            clip.mp4
            photo.jpg	12345
            // ignored
            """.trimIndent(),
        )
        assertEquals(listOf("clip.mp4", "photo.jpg"), names)
    }

    @Test
    fun `excludes the catalogue file itself`() {
        val names = MediaCatalogParser.parse("media.config\nclip.mp4")
        assertEquals(listOf("clip.mp4"), names)
    }

    @Test
    fun `empty input yields an empty list`() {
        assertTrue(MediaCatalogParser.parse("   ").isEmpty())
        assertTrue(MediaCatalogParser.parse("\uFEFF").isEmpty())
    }

    @Test
    fun `plain text longer than the file name limit is ignored`() {
        val long = "a".repeat(300)
        assertEquals(emptyList<String>(), MediaCatalogParser.parse(long))
    }
}
