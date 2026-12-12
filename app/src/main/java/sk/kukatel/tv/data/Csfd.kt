package sk.kukatel.tv.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Reads the two things we need from ČSFD pages. Pure functions so they can be unit tested. */
object CsfdParser {
    private val filmLink = Regex("""href="(/film/\d+-[^"/]+)/""")
    // The film page embeds schema.org JSON-LD with the average rating in percent.
    private val ratingValue = Regex(""""ratingValue"\s*:\s*"?([0-9]+(?:\.[0-9]+)?)""")

    /** Path of the first search hit, e.g. "/film/254156-pocatek", or null. */
    fun firstFilmPath(searchHtml: String): String? = filmLink.find(searchHtml)?.groupValues?.get(1)

    /** Average rating 0..100, or null when the page has none (unrated or layout changed). */
    fun rating(filmHtml: String): Int? =
        ratingValue.find(filmHtml)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 1.0..100.0 }?.let { Math.round(it).toInt() }
}

/**
 * ČSFD has no official API, so this scrapes two public pages. It is optional and strictly best effort:
 * any failure (offline, bot check, layout change) yields null and the UI simply shows no ČSFD rating.
 */
@Singleton
class Csfd @Inject constructor(private val client: OkHttpClient) {
    // ConcurrentHashMap rejects null values, so "no rating" is stored as -1.
    private val cache = ConcurrentHashMap<String, Int>()

    suspend fun rating(title: String, year: String?): Int? {
        val key = "$title|$year"
        cache[key]?.let { return it.takeIf { v -> v >= 0 } }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val q = URLEncoder.encode(listOfNotNull(title, year).joinToString(" "), "UTF-8")
                val path = CsfdParser.firstFilmPath(get("$BASE/hledat/?q=$q")) ?: return@runCatching null
                CsfdParser.rating(get("$BASE$path/"))
            }.onFailure { Log.w(TAG, "ČSFD lookup failed for \"$title\"", it) }.getOrNull()
        }
        // Misses are cached too (until the app restarts): if ČSFD answers automated clients with a bot check,
        // we must not keep hitting it on every detail screen. We do not try to get around such protection.
        cache[key] = result ?: -1
        return result
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", "KUKATEL").build()
        client.newCall(req).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code}" }
            return r.body?.string().orEmpty()
        }
    }

    private companion object {
        const val BASE = "https://www.csfd.cz"
        const val TAG = "Csfd"
    }
}
