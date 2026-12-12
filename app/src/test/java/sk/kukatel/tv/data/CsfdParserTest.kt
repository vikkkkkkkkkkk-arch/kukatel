package sk.kukatel.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CsfdParserTest {
    @Test
    fun picksFirstFilmLinkFromSearch() {
        val html = """<a href="/uzivatel/1/">x</a><a href="/film/254156-pocatek/" class="a">Počátek</a><a href="/film/9-other/">o</a>"""
        assertEquals("/film/254156-pocatek", CsfdParser.firstFilmPath(html))
    }

    @Test
    fun readsRoundedRatingFromJsonLd() {
        val html = """<script type="application/ld+json">{"aggregateRating":{"ratingValue":88.66077253386042,"ratingCount":1}}</script>"""
        assertEquals(89, CsfdParser.rating(html))
        assertEquals(74, CsfdParser.rating(""""ratingValue": "74""""))
    }

    @Test
    fun missingOrChangedMarkupYieldsNull() {
        assertNull(CsfdParser.firstFilmPath("<html>nothing</html>"))
        assertNull(CsfdParser.rating("<html>no rating</html>"))
        assertNull(CsfdParser.rating(""""ratingValue":0"""))
    }
}
