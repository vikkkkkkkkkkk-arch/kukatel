package sk.kukatel.tv.data

import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** What the long-press menu on a poster does. */
@Singleton
class TitleActions @Inject constructor(
    private val progress: ProgressDao,
    private val watched: WatchedDao,
    private val watchlist: WatchlistRepository,
    private val watchNext: WatchNext,
) {
    /** The movie, or for a series the episode being continued. */
    private suspend fun key(type: String, id: Int): String? =
        if (type == TYPE_MOVIE) watchedKey(type, id, 0, 0)
        else progress.unfinished().first().firstOrNull { it.type == type && it.tmdbId == id }?.key

    suspend fun markWatched(type: String, id: Int) {
        key(type, id)?.let { watched.add(Watched(it, System.currentTimeMillis())) }
        removeFromContinue(type, id)
    }

    /** As if it was never played. */
    suspend fun reset(type: String, id: Int) {
        key(type, id)?.let { watched.remove(it) }
        removeFromContinue(type, id)
    }

    /** Forgets the position; watched marks stay. */
    suspend fun removeFromContinue(type: String, id: Int) {
        progress.deleteTitle(type, id)
        watchNext.remove(type, id)
    }

    suspend fun removeFromWatchlist(type: String, id: Int) = watchlist.remove(type, id)
}
