package sk.kukatel.tv.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.http.GET
import retrofit2.http.Url

/** Stremio addon protocol, the subset KUKATEL uses: manifest, catalog, stream, subtitles. */

@Serializable
data class ExtraDef(val name: String = "", val isRequired: Boolean = false)

@Serializable
data class CatalogDef(
    val type: String = "",
    val id: String = "",
    val name: String? = null,
    val extra: List<ExtraDef> = emptyList(),
    val extraRequired: List<String> = emptyList(),
    val extraSupported: List<String> = emptyList(),
) {
    /** Catalogs that need an argument (genre, search...) cannot be shown as a plain home row. */
    val needsExtra: Boolean get() = extra.any { it.isRequired } || extraRequired.isNotEmpty()
    val searchable: Boolean get() = extra.any { it.name == "search" } || "search" in extraSupported
}

@Serializable
data class Manifest(
    val id: String = "",
    val name: String = "",
    val version: String? = null,
    val description: String? = null,
    /** Either plain strings ("stream") or objects with their own types / idPrefixes. */
    val resources: List<JsonElement> = emptyList(),
    val types: List<String> = emptyList(),
    val idPrefixes: List<String>? = null,
    val catalogs: List<CatalogDef> = emptyList(),
) {
    fun supports(resource: String, type: String, id: String): Boolean = resources.any { el ->
        val (name, resTypes, resPrefixes) = when (el) {
            is JsonPrimitive -> Triple<String?, List<String>?, List<String>?>(el.contentOrNull, null, null)
            is JsonObject -> Triple<String?, List<String>?, List<String>?>(
                el["name"]?.jsonPrimitive?.contentOrNull,
                el["types"]?.jsonArray?.map { it.jsonPrimitive.content },
                el["idPrefixes"]?.jsonArray?.map { it.jsonPrimitive.content },
            )
            else -> Triple<String?, List<String>?, List<String>?>(null, null, null)
        }
        val types = resTypes ?: this.types
        val prefixes = resPrefixes ?: idPrefixes
        name == resource &&
            (types.isEmpty() || type in types) &&
            (prefixes == null || prefixes.any { id.startsWith(it) })
    }
}

@Serializable
data class StremioMeta(
    val id: String = "",
    val type: String = "",
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val description: String? = null,
    // Addons send this as a string or a number.
    val imdbRating: JsonPrimitive? = null,
)

@Serializable
data class CatalogResponse(val metas: List<StremioMeta> = emptyList())

@Serializable
data class StremioSub(val id: String? = null, val url: String = "", val lang: String? = null)

@Serializable
data class StreamHints(val videoSize: Long? = null, val filename: String? = null)

@Serializable
data class StremioStream(
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val infoHash: String? = null,
    val behaviorHints: StreamHints? = null,
    val subtitles: List<StremioSub> = emptyList(),
)

@Serializable
data class StreamsResponse(val streams: List<StremioStream> = emptyList())

@Serializable
data class SubtitlesResponse(val subtitles: List<StremioSub> = emptyList())

/** All calls take absolute URLs, so one interface serves every module host. */
interface ModuleApi {
    @GET suspend fun manifest(@Url url: String): Manifest
    @GET suspend fun catalog(@Url url: String): CatalogResponse
    @GET suspend fun streams(@Url url: String): StreamsResponse
    @GET suspend fun subtitles(@Url url: String): SubtitlesResponse
}

/** Stremio calls series "series"; TMDB calls them "tv". */
fun stremioType(tmdbType: String) = if (tmdbType == TYPE_TV) "series" else "movie"
