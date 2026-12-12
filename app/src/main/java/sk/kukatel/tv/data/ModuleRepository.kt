package sk.kukatel.tv.data

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class AddResult { Added, Exists, Invalid, Network }

/** Module = Stremio addon. Everything that talks to addons goes through here. */
@Singleton
class ModuleRepository @Inject constructor(
    private val dao: ModuleDao,
    private val api: ModuleApi,
    private val tmdb: TmdbApi,
    private val json: Json,
) {
    val modules: Flow<List<Module>> = dao.all()
    val enabled: Flow<List<Module>> = dao.all().map { l -> l.filter { it.enabled } }

    private fun Module.parsed(): Manifest = json.decodeFromString(manifestJson)

    /** Null on any failure except cancellation: one broken addon must never break a screen. */
    private suspend fun <T> safe(block: suspend () -> T): T? =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    suspend fun add(raw: String): AddResult {
        val url = normalize(raw) ?: return AddResult.Invalid
        if (dao.get(url) != null) return AddResult.Exists
        val manifest = try {
            api.manifest(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return AddResult.Network
        } catch (e: Exception) {
            return AddResult.Invalid // HTTP error or not a manifest
        }
        if (manifest.id.isBlank() || manifest.name.isBlank() || manifest.resources.isEmpty()) return AddResult.Invalid
        dao.insert(Module(url, manifest.name, true, (dao.maxPosition() ?: -1) + 1, json.encodeToString(Manifest.serializer(), manifest)))
        return AddResult.Added
    }

    suspend fun remove(m: Module) = dao.delete(m.manifestUrl)

    /** Used by import: adds the module if it is not there yet, then applies the saved on/off state. */
    suspend fun restore(manifestUrl: String, enabled: Boolean) {
        if (dao.get(manifestUrl) == null) add(manifestUrl)
        dao.get(manifestUrl)?.let { if (it.enabled != enabled) dao.update(listOf(it.copy(enabled = enabled))) }
    }

    suspend fun setEnabled(m: Module, on: Boolean) = dao.update(listOf(m.copy(enabled = on)))

    /** Moves a module one step; positions are rewritten densely so they never drift. */
    suspend fun move(m: Module, delta: Int) {
        val list = dao.all().first().toMutableList()
        val from = list.indexOfFirst { it.manifestUrl == m.manifestUrl }
        val to = from + delta
        if (from < 0 || to !in list.indices) return
        list.add(to, list.removeAt(from))
        dao.update(list.mapIndexed { i, mod -> mod.copy(position = i) })
    }

    suspend fun isAvailable(m: Module): Boolean = safe { api.manifest(m.manifestUrl) } != null

    /** Rows for the home screen: every plain movie/series catalog of every enabled module. */
    suspend fun catalogRows(): List<Pair<String, List<TmdbItem>>> = coroutineScope {
        enabled.first().flatMap { m ->
            m.parsed().catalogs
                .filter { (it.type == "movie" || it.type == "series") && !it.needsExtra }
                .take(MAX_CATALOGS_PER_MODULE)
                .map { c ->
                    async {
                        val metas = safe { api.catalog("${m.base}/catalog/${c.type}/${c.id}.json").metas }.orEmpty()
                        "${m.name} – ${c.name ?: c.id}" to metas.mapNotNull { it.toItem() }.take(MAX_ITEMS)
                    }
                }
        }.awaitAll().filter { it.second.isNotEmpty() }
    }

    suspend fun search(query: String): List<TmdbItem> = coroutineScope {
        val q = Uri.encode(query)
        enabled.first().flatMap { m ->
            m.parsed().catalogs
                .filter { (it.type == "movie" || it.type == "series") && it.searchable }
                .map { c ->
                    async { safe { api.catalog("${m.base}/catalog/${c.type}/${c.id}/search=$q.json").metas }.orEmpty() }
                }
        }.awaitAll().flatten().mapNotNull { it.toItem() }
    }

    /** Streams of one module for a title. Only directly playable (http) streams are returned; torrents are not supported. */
    suspend fun streams(m: Module, type: String, imdbId: String, season: Int, episode: Int): List<SourceStream> {
        val st = stremioType(type)
        val videoId = if (st == "series") "$imdbId:$season:$episode" else imdbId
        if (!m.parsed().supports("stream", st, videoId)) return emptyList()
        val res = safe { api.streams("${m.base}/stream/$st/$videoId.json") } ?: return emptyList()
        return res.streams.mapNotNull { s ->
            val url = s.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return@mapNotNull null
            val text = listOfNotNull(s.name, s.title, s.description, s.behaviorHints?.filename).joinToString("\n")
            val title = (s.description ?: s.title ?: s.name).orEmpty().trim()
            SourceStream(m.name, title, url, s.subtitles, StreamParser.parse(text, s.behaviorHints?.videoSize))
        }
    }

    /** Subtitles from every enabled module that offers the "subtitles" resource. Used by the player (stage 4). */
    suspend fun subtitles(type: String, imdbId: String, season: Int, episode: Int): List<StremioSub> = coroutineScope {
        val st = stremioType(type)
        val videoId = if (st == "series") "$imdbId:$season:$episode" else imdbId
        enabled.first().filter { it.parsed().supports("subtitles", st, videoId) }
            .map { m -> async { safe { api.subtitles("${m.base}/subtitles/$st/$videoId.json").subtitles }.orEmpty() } }
            .awaitAll().flatten()
    }

    /** Items from module catalogs only know their IMDb id; detail screens need the TMDB id. */
    suspend fun resolve(item: TmdbItem): TmdbItem? {
        if (item.id >= 0) return item
        val imdb = item.imdbId ?: return null
        val found = safe { tmdb.find(imdb, tmdbLang()) } ?: return null
        return if (item.mediaType == TYPE_TV) found.tv.firstOrNull()?.copy(mediaType = TYPE_TV)
        else found.movies.firstOrNull()?.copy(mediaType = TYPE_MOVIE)
    }

    private fun StremioMeta.toItem(): TmdbItem? {
        if (!id.startsWith("tt")) return null // only IMDb ids can be matched to TMDB
        return TmdbItem(
            id = -1,
            title = name,
            overview = description,
            voteAverage = imdbRating?.contentOrNull?.toDoubleOrNull() ?: 0.0,
            mediaType = if (type == "series") TYPE_TV else TYPE_MOVIE,
            imdbId = id,
            posterOverride = poster,
            backdropOverride = background,
        )
    }

    private companion object {
        const val MAX_CATALOGS_PER_MODULE = 6
        const val MAX_ITEMS = 30

        /** Accepts stremio:// links and bare addon URLs; returns the manifest URL or null. */
        fun normalize(raw: String): String? {
            var s = raw.trim().replaceFirst(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
            val url = s.toHttpUrlOrNull() ?: return null
            s = url.toString().substringBefore('?')
            return if (s.endsWith("/manifest.json")) s else s.trimEnd('/') + "/manifest.json"
        }
    }
}
