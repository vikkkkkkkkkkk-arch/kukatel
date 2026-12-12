package sk.kukatel.tv.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android TV "Play Next" row on the system home screen. One entry per title (not per episode),
 * keyed by "<type>:<tmdbId>". Best effort: some TV boxes restrict the provider, which must never break playback.
 */
@Singleton
class WatchNext @Inject constructor(@ApplicationContext private val context: Context) {
    private val resolver get() = context.contentResolver

    fun upsert(p: Progress) {
        runCatching {
            val providerId = "${p.type}:${p.tmdbId}"
            val b = WatchNextProgram.Builder()
                .setType(
                    if (p.type == TYPE_MOVIE) TvContractCompat.WatchNextPrograms.TYPE_MOVIE
                    else TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE
                )
                .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
                .setLastPlaybackPositionMillis(p.positionMs.toInt())
                .setDurationMillis(p.durationMs.toInt())
                .setTitle(p.title)
                .setInternalProviderId(providerId)
                .setIntentUri(Uri.parse("kukatel://detail/${p.type}/${p.tmdbId}"))
            p.posterUrl?.let {
                b.setPosterArtUri(Uri.parse(it)).setPosterArtAspectRatio(TvContractCompat.WatchNextPrograms.ASPECT_RATIO_2_3)
            }
            val values = b.build().toContentValues()
            val existing = findId(providerId)
            if (existing != null) resolver.update(TvContractCompat.buildWatchNextProgramUri(existing), values, null, null)
            else resolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, values)
        }.onFailure { Log.w(TAG, "Could not update Play Next", it) }
    }

    fun remove(type: String, tmdbId: Int) {
        runCatching {
            findId("$type:$tmdbId")?.let { resolver.delete(TvContractCompat.buildWatchNextProgramUri(it), null, null) }
        }.onFailure { Log.w(TAG, "Could not remove Play Next entry", it) }
    }

    private companion object {
        const val TAG = "WatchNext"
    }

    /** Removes every entry this app put into the system "Play Next" row. */
    fun clear() {
        runCatching {
            resolver.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)?.use { c ->
                val ids = buildList { while (c.moveToNext()) add(WatchNextProgram.fromCursor(c).id) }
                ids.forEach { resolver.delete(TvContractCompat.buildWatchNextProgramUri(it), null, null) }
            }
        }.onFailure { Log.w(TAG, "Could not clear Play Next", it) }
    }

    private fun findId(providerId: String): Long? =
        resolver.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val prog = WatchNextProgram.fromCursor(c)
                if (prog.internalProviderId == providerId) return prog.id
            }
            null
        }
}
