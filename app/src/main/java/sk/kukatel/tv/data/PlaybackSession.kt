package sk.kukatel.tv.data

import javax.inject.Inject
import javax.inject.Singleton

/** What the player should play. Season/episode are 0 for movies. */
data class PlayRequest(
    val type: String,
    val tmdbId: Int,
    val imdbId: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val stream: SourceStream,
) {
    val key: String get() = watchedKey(type, tmdbId, season, episode)
}

/**
 * Hands the chosen stream from the source picker to the player without encoding a URL into a route.
 * Lives in memory only: if the process dies, the player finds nothing here and simply closes.
 */
@Singleton
class PlaybackSession @Inject constructor() {
    @Volatile var request: PlayRequest? = null
}
