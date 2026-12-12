package sk.kukatel.tv.data

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupModule(val url: String, val enabled: Boolean = true)

/** The exported file. Contains the TMDB token, so it should be treated like a password. */
@Serializable
data class Backup(
    val version: Int = 1,
    val language: String = "",
    val settings: AppSettings = AppSettings(),
    val tmdbToken: String? = null,
    /** In display order. */
    val modules: List<BackupModule> = emptyList(),
)

@Singleton
class BackupService @Inject constructor(
    private val store: SettingsStore,
    private val modules: ModuleRepository,
    private val json: Json,
) {
    private val pretty = Json { prettyPrint = true; encodeDefaults = true }

    suspend fun export(): String {
        val b = Backup(
            language = AppCompatDelegate.getApplicationLocales().toLanguageTags(),
            settings = store.settings.first(),
            tmdbToken = store.token.first(),
            modules = modules.modules.first().map { BackupModule(it.manifestUrl, it.enabled) },
        )
        return pretty.encodeToString(Backup.serializer(), b)
    }

    /** Returns false when [text] is not a valid backup; nothing is changed in that case. */
    suspend fun import(text: String): Boolean {
        val b = try { json.decodeFromString(Backup.serializer(), text) } catch (e: Exception) { return false }
        if (b.version != 1) return false
        store.write(b.settings)
        b.tmdbToken?.takeIf { it.isNotBlank() }?.let { store.setToken(it) }
        // Sequential on purpose: modules are appended in the order of the file.
        b.modules.forEach { modules.restore(it.url, it.enabled) }
        withContext(Dispatchers.Main) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(b.language))
        }
        return true
    }
}
