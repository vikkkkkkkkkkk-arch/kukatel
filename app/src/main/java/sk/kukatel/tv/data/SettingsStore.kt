package sk.kukatel.tv.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore("settings")

const val PLAYER_EXO = "exo"
const val PLAYER_VLC = "vlc"

/** The user-editable settings. Everything here is exported/imported as JSON. The TMDB token and the UI language live elsewhere. */
@Serializable
data class AppSettings(
    /** "exo" (default) or "vlc". ExoPlayer failures always fall back to libVLC regardless. */
    val player: String = PLAYER_EXO,
    val qualityOrder: List<Int> = QUALITY_PRESETS.first(),
    val audioLang: String = "en",
    /** Empty = no preferred subtitle language (subtitles stay off until chosen). */
    val subtitleLang: String = "",
    val showTmdbRating: Boolean = true,
    val showCsfdRating: Boolean = true,
    val checkUpdates: Boolean = true,
    /** HomeRow names in display order; rows missing from the list keep their default place after the listed ones. */
    val rowOrder: List<String> = emptyList(),
    val hiddenRows: Set<String> = emptySet(),
) {
    fun playbackPrefs() = PlaybackPrefs(qualityOrder, audioLang, subtitleLang)
}

val QUALITY_PRESETS = listOf(
    listOf(2160, 1080, 720, 480),
    listOf(1080, 2160, 720, 480),
    listOf(1080, 720, 480, 2160),
    listOf(720, 480, 1080, 2160),
)

/** Languages offered for audio/subtitle preference (ISO 639-1). */
val PREFERRED_LANGUAGES = listOf("en", "cs", "sk", "de", "fr", "es", "it", "pl", "ru", "hu")

/** Applies the user's order and hides hidden rows; unknown keys keep their original relative order at the end. */
fun <T> orderRows(all: List<T>, key: (T) -> String, order: List<String>, hidden: Set<String>): List<T> =
    all.sortedBy { order.indexOf(key(it)).let { i -> if (i < 0) Int.MAX_VALUE else i } }.filter { key(it) !in hidden }

/** Local-only settings. The UI language is persisted by AppCompat, not here. */
@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val tokenKey = stringPreferencesKey("tmdb_token")
    private val setupKey = booleanPreferencesKey("setup_done")
    private val playerKey = stringPreferencesKey("player")
    private val qualityKey = stringPreferencesKey("quality_order")
    private val audioKey = stringPreferencesKey("audio_lang")
    private val subKey = stringPreferencesKey("subtitle_lang")
    private val tmdbRatingKey = booleanPreferencesKey("show_tmdb_rating")
    private val csfdRatingKey = booleanPreferencesKey("show_csfd_rating")
    private val updatesKey = booleanPreferencesKey("check_updates")
    private val rowOrderKey = stringPreferencesKey("row_order")
    private val hiddenRowsKey = stringSetPreferencesKey("hidden_rows")

    val token: Flow<String?> = context.dataStore.data.map { it[tokenKey] }
    val setupDone: Flow<Boolean> = context.dataStore.data.map { it[setupKey] ?: false }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            player = p[playerKey] ?: d.player,
            qualityOrder = p[qualityKey]?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.isNotEmpty() } ?: d.qualityOrder,
            audioLang = p[audioKey] ?: d.audioLang,
            subtitleLang = p[subKey] ?: d.subtitleLang,
            showTmdbRating = p[tmdbRatingKey] ?: d.showTmdbRating,
            showCsfdRating = p[csfdRatingKey] ?: d.showCsfdRating,
            checkUpdates = p[updatesKey] ?: d.checkUpdates,
            rowOrder = p[rowOrderKey]?.split(',')?.filter { it.isNotBlank() } ?: d.rowOrder,
            hiddenRows = p[hiddenRowsKey] ?: d.hiddenRows,
        )
    }

    val player: Flow<String> = settings.map { it.player }

    suspend fun update(transform: (AppSettings) -> AppSettings) = write(transform(settings.first()))

    suspend fun write(s: AppSettings) {
        context.dataStore.edit {
            it[playerKey] = s.player
            it[qualityKey] = s.qualityOrder.joinToString(",")
            it[audioKey] = s.audioLang
            it[subKey] = s.subtitleLang
            it[tmdbRatingKey] = s.showTmdbRating
            it[csfdRatingKey] = s.showCsfdRating
            it[updatesKey] = s.checkUpdates
            it[rowOrderKey] = s.rowOrder.joinToString(",")
            it[hiddenRowsKey] = s.hiddenRows
        }
    }

    suspend fun setToken(value: String) {
        context.dataStore.edit { it[tokenKey] = value.trim() }
    }

    suspend fun setSetupDone() {
        context.dataStore.edit { it[setupKey] = true }
    }
}
