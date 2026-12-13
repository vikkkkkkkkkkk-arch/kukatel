package sk.kukatel.tv.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url
import java.util.Locale

const val TMDB_HOST = "api.themoviedb.org"
const val TMDB_BASE = "https://$TMDB_HOST/3/"
private const val IMG = "https://image.tmdb.org/t/p/"

const val TYPE_MOVIE = "movie"
const val TYPE_TV = "tv"

/** TMDB accepts BCP-47 tags such as "sk-SK" and falls back to English texts. */
fun tmdbLang(): String = Locale.getDefault().toLanguageTag()

@Serializable
data class TmdbItem(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    val overview: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    @SerialName("media_type") val mediaType: String? = null,
    @SerialName("genre_ids") val genreIds: List<Int> = emptyList(),
    // Set only for items that come from a module catalog: id is -1 until resolved to a TMDB id via [imdbId].
    val imdbId: String? = null,
    val posterOverride: String? = null,
    val backdropOverride: String? = null,
) {
    val displayTitle: String get() = title ?: name.orEmpty()
    val posterUrl: String? get() = posterOverride ?: posterPath?.let { "${IMG}w342$it" }
    val backdropUrl: String? get() = backdropOverride ?: backdropPath?.let { "${IMG}w1280$it" }
}

@Serializable
data class TmdbPage(val results: List<TmdbItem> = emptyList())

@Serializable
data class FindResult(
    @SerialName("movie_results") val movies: List<TmdbItem> = emptyList(),
    @SerialName("tv_results") val tv: List<TmdbItem> = emptyList(),
)

@Serializable data class Genre(val id: Int = 0, val name: String = "")
@Serializable data class GenreList(val genres: List<Genre> = emptyList())
@Serializable data class CastMember(val name: String = "", val character: String? = null)
@Serializable data class Credits(val cast: List<CastMember> = emptyList())
@Serializable data class ExternalIds(@SerialName("imdb_id") val imdbId: String? = null)

@Serializable
data class SeasonInfo(
    @SerialName("season_number") val number: Int,
    val name: String? = null,
    @SerialName("episode_count") val episodeCount: Int = 0,
)

/** Newest aired / next scheduled episode as reported on a series' detail. */
@Serializable
data class EpisodeRef(
    @SerialName("season_number") val season: Int = 0,
    @SerialName("episode_number") val episode: Int = 0,
    val name: String? = null,
    @SerialName("air_date") val airDate: String? = null,
) {
    /** Monotonic code: a later episode always has a bigger value. */
    val code: Int get() = season * 10000 + episode
}

/** Shared by movies and series; the fields that do not apply stay null/empty. */
@Serializable
data class TmdbDetail(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    val overview: String? = null,
    val genres: List<Genre> = emptyList(),
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    val runtime: Int? = null,
    val seasons: List<SeasonInfo> = emptyList(),
    @SerialName("last_episode_to_air") val lastEpisodeToAir: EpisodeRef? = null,
    @SerialName("next_episode_to_air") val nextEpisodeToAir: EpisodeRef? = null,
    val credits: Credits = Credits(),
    @SerialName("external_ids") val externalIds: ExternalIds = ExternalIds(),
) {
    val displayTitle: String get() = title ?: name.orEmpty()
    val year: String? get() = (releaseDate ?: firstAirDate)?.take(4)?.takeIf { it.length == 4 }
    /** "2025 - ?" for a series with another episode scheduled, "2008 - 2013" for a finished one. */
    val years: String? get() {
        val start = year ?: return null
        val end = if (nextEpisodeToAir != null) "?" else lastEpisodeToAir?.airDate?.take(4)
        return if (end == null || end == start) start else "$start - $end"
    }
    val backdropUrl: String? get() = backdropPath?.let { "${IMG}w1280$it" }
    val posterUrl: String? get() = posterPath?.let { "${IMG}w342$it" }
}

@Serializable
data class Episode(
    val id: Int,
    @SerialName("episode_number") val number: Int,
    val name: String? = null,
    val overview: String? = null,
    @SerialName("still_path") val stillPath: String? = null,
    @SerialName("air_date") val airDate: String? = null,
) {
    val stillUrl: String? get() = stillPath?.let { "${IMG}w300$it" }
}

@Serializable
data class TmdbSeason(val episodes: List<Episode> = emptyList())

interface TmdbApi {
    /** The token is passed explicitly so the wizard can verify it before it is stored. */
    @GET("configuration")
    suspend fun configuration(@Header("Authorization") auth: String): Response<ResponseBody>

    /** [path] is relative to [TMDB_BASE], e.g. "movie/popular". */
    @GET
    suspend fun list(@Url path: String, @Query("language") language: String): TmdbPage

    @GET("movie/{id}")
    suspend fun movie(
        @Path("id") id: Int,
        @Query("language") language: String,
        @Query("append_to_response") append: String = "credits,external_ids",
    ): TmdbDetail

    @GET("tv/{id}")
    suspend fun tv(
        @Path("id") id: Int,
        @Query("language") language: String,
        @Query("append_to_response") append: String = "credits,external_ids",
    ): TmdbDetail

    @GET("tv/{id}/season/{season}")
    suspend fun season(
        @Path("id") id: Int,
        @Path("season") season: Int,
        @Query("language") language: String,
    ): TmdbSeason

    @GET("find/{imdb}")
    suspend fun find(
        @Path("imdb") imdb: String,
        @Query("language") language: String,
        @Query("external_source") source: String = "imdb_id",
    ): FindResult

    @GET("search/multi")
    suspend fun search(@Query("query") query: String, @Query("language") language: String): TmdbPage

    @GET("search/movie")
    suspend fun searchMovies(
        @Query("query") query: String,
        @Query("language") language: String,
        @Query("year") year: Int? = null,
    ): TmdbPage

    @GET("search/tv")
    suspend fun searchTv(
        @Query("query") query: String,
        @Query("language") language: String,
        @Query("first_air_date_year") year: Int? = null,
    ): TmdbPage

    @GET("discover/movie")
    suspend fun discoverMovies(
        @Query("language") language: String,
        @Query("with_genres") genre: Int? = null,
        @Query("primary_release_year") year: Int? = null,
        @Query("sort_by") sort: String = "popularity.desc",
    ): TmdbPage

    @GET("discover/tv")
    suspend fun discoverTv(
        @Query("language") language: String,
        @Query("with_genres") genre: Int? = null,
        @Query("first_air_date_year") year: Int? = null,
        @Query("sort_by") sort: String = "popularity.desc",
    ): TmdbPage

    @GET("genre/movie/list")
    suspend fun movieGenres(@Query("language") language: String): GenreList

    @GET("genre/tv/list")
    suspend fun tvGenres(@Query("language") language: String): GenreList
}
