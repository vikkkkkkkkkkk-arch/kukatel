package sk.kukatel.tv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Something the background check found that the user should hear about. */
sealed interface Alert {
    val item: WatchItem
    data class NewEpisode(override val item: WatchItem, val season: Int, val episode: Int, val name: String?) : Alert
    data class SourceFound(override val item: WatchItem) : Alert
}

/** One line of the calendar: an episode or movie release that is still ahead (or today). */
data class CalendarEntry(val date: String, val item: WatchItem, val label: String?)

@Singleton
class WatchlistRepository @Inject constructor(
    private val dao: WatchlistDao,
    private val tmdb: TmdbApi,
    private val modules: ModuleRepository,
) {
    val items: Flow<List<WatchItem>> = dao.all()

    fun isWatching(type: String, tmdbId: Int): Flow<Boolean> = dao.contains(watchKey(type, tmdbId))

    suspend fun add(type: String, d: TmdbDetail) {
        dao.add(
            WatchItem(
                key = watchKey(type, d.id), type = type, tmdbId = d.id, title = d.displayTitle,
                posterUrl = d.posterUrl, imdbId = d.externalIds.imdbId, addedAt = System.currentTimeMillis(),
                // Start from "what already aired", so following a running series does not notify about old episodes.
                lastEpisode = d.lastEpisodeToAir?.code ?: 0,
                sourceNotified = false,
            )
        )
    }

    suspend fun remove(type: String, tmdbId: Int) = dao.delete(watchKey(type, tmdbId))

    /** Called by the periodic worker. Updates the stored state and returns what is new. */
    suspend fun check(): List<Alert> {
        val alerts = mutableListOf<Alert>()
        for (item in dao.everyone()) {
            try {
                if (item.type == TYPE_TV) {
                    val last = tmdb.tv(item.tmdbId, tmdbLang(), "external_ids").lastEpisodeToAir ?: continue
                    if (last.code > item.lastEpisode) {
                        dao.update(item.copy(lastEpisode = last.code))
                        alerts += Alert.NewEpisode(item, last.season, last.episode, last.name)
                    }
                } else if (!item.sourceNotified && item.imdbId != null) {
                    val found = modules.enabled.first().any { modules.streams(it, item.type, item.imdbId, 0, 0).isNotEmpty() }
                    if (found) {
                        dao.update(item.copy(sourceNotified = true))
                        alerts += Alert.SourceFound(item)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One unreachable title must not stop the check for the others; it is retried next run.
            }
        }
        // Two users following one title get one notification.
        return alerts.distinctBy { it.item.key }
    }

    /** Upcoming episodes of followed series and unreleased followed movies, soonest first. */
    suspend fun upcoming(): List<CalendarEntry> {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val out = mutableListOf<CalendarEntry>()
        for (item in dao.snapshot()) {
            try {
                val d = if (item.type == TYPE_TV) tmdb.tv(item.tmdbId, tmdbLang(), "external_ids") else tmdb.movie(item.tmdbId, tmdbLang(), "external_ids")
                if (item.type == TYPE_TV) {
                    d.nextEpisodeToAir?.takeIf { !it.airDate.isNullOrBlank() && it.airDate >= today }
                        ?.let { out += CalendarEntry(it.airDate!!, item, "S${it.season}E${it.episode}" + (it.name?.let { n -> " $n" } ?: "")) }
                } else {
                    d.releaseDate?.takeIf { it.isNotBlank() && it >= today }?.let { out += CalendarEntry(it, item, null) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Skip titles TMDB cannot answer for right now.
            }
        }
        return out.sortedBy { it.date }
    }

    private fun watchKey(type: String, id: Int) = "$type:$id"
}
