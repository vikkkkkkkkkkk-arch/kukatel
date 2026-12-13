package sk.kukatel.tv.data

import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** What the info panel shows about the focused title. */
data class Info(val year: String?, val genres: String, val overview: String?, val rating: Double, val runtime: Int?)

/**
 * Lists only carry a poster, title and sometimes a text, so year, genres and a description are looked up
 * for the one title that is focused.
 */
@Singleton
class ItemInfo @Inject constructor(private val api: TmdbApi, private val modules: ModuleRepository) {
    private val cache = ConcurrentHashMap<String, Info>()

    /** Null when TMDB does not know the title or cannot be reached. */
    suspend fun get(item: TmdbItem): Info? {
        val lang = tmdbLang()
        val key = "$lang:${item.mediaType}:${item.id}:${item.imdbId}"
        cache[key]?.let { return it }
        return try {
            val real = modules.resolve(item) ?: return null
            val d = detail(real, lang)
            // TMDB often has no Slovak or Czech description; English is better than none.
            val overview = d.overview?.takeIf { it.isNotBlank() }
                ?: detail(real, "en-US").overview?.takeIf { it.isNotBlank() }
                ?: item.overview
            Info(years(d), d.genres.take(3).joinToString(", ") { it.name }, overview, d.voteAverage, d.runtime?.takeIf { it > 0 })
                .also { cache[key] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** "2025 - ?" for a series with another episode scheduled, "2008 - 2013" for a finished one. */
    private fun years(d: TmdbDetail): String? {
        val start = d.year ?: return null
        val end = if (d.nextEpisodeToAir != null) "?" else d.lastEpisodeToAir?.airDate?.take(4)
        return if (end == null || end == start) start else "$start - $end"
    }

    private suspend fun detail(item: TmdbItem, lang: String) =
        if (item.mediaType == TYPE_TV) api.tv(item.id, lang) else api.movie(item.id, lang)
}
