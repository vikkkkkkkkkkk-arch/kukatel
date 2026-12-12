package sk.kukatel.tv.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamParserTest {
    @Test
    fun parsesFullFeaturedRelease() {
        val t = StreamParser.parse("Torrentio 4K\nThe.Movie.2160p.DV.HDR10+.HEVC.TrueHD.Atmos.7.1\n💾 12.5 GB 🇬🇧")
        assertEquals(2160, t.quality)
        assertEquals(listOf("DV", "HDR10+"), t.hdr)
        assertEquals("HEVC", t.codec)
        assertEquals(listOf("Atmos", "TrueHD", "7.1"), t.audio)
        assertEquals(listOf("en"), t.languages)
        assertEquals((12.5 * (1L shl 30)).toLong(), t.sizeBytes)
    }

    @Test
    fun parsesPlainDdAndLanguages() {
        val t = StreamParser.parse("Movie 1080p x264 DD5.1 CZ dabing 1.4 GB")
        assertEquals(1080, t.quality)
        assertEquals("AVC", t.codec)
        assertEquals(listOf("DD", "5.1"), t.audio)
        assertEquals(listOf("cs"), t.languages)
    }

    @Test
    fun ddPlusIsNotAlsoDd() {
        assertEquals(listOf("DD+", "5.1"), StreamParser.parse("720p DDP5.1").audio)
        assertEquals(listOf("DD+"), StreamParser.parse("1080p DD+").audio)
    }

    @Test
    fun unknownStreamHasNoTags() {
        val t = StreamParser.parse("some stream")
        assertNull(t.quality)
        assertTrue(t.audio.isEmpty() && t.hdr.isEmpty())
    }

    @Test
    fun sortsBestQualityThenPreferredLanguage() {
        fun s(name: String, q: Int, langs: List<String> = emptyList()) =
            SourceStream("m", name, "https://x/$name", emptyList(), StreamTags(quality = q, languages = langs))
        val sorted = StreamParser.sort(listOf(s("720", 720), s("1080de", 1080, listOf("de")), s("1080en", 1080, listOf("en")), s("4k", 2160)))
        assertEquals(listOf("4k", "1080en", "1080de", "720"), sorted.map { it.title })
    }

    @Test
    fun manifestResourceSupportHandlesBothForms() {
        val json = Json { ignoreUnknownKeys = true }
        val m = json.decodeFromString<Manifest>(
            """{"id":"a","name":"A","types":["movie","series"],"idPrefixes":["tt"],
               "resources":["catalog",{"name":"stream","types":["movie"],"idPrefixes":["tt"]}],
               "catalogs":[{"type":"movie","id":"top","extra":[{"name":"search"}]}]}"""
        )
        assertTrue(m.supports("catalog", "series", "tt1"))
        assertTrue(m.supports("stream", "movie", "tt1"))
        assertFalse(m.supports("stream", "series", "tt1:1:1"))
        assertFalse(m.supports("stream", "movie", "kitsu:1"))
        assertTrue(m.catalogs.first().searchable)
    }
}
