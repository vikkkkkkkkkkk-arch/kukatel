package sk.kukatel.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import sk.kukatel.tv.BuildConfig
import javax.inject.Inject
import javax.inject.Singleton

sealed interface UpdateResult {
    data object UpToDate : UpdateResult
    /** [apkUrl] is null when the release carries no APK; then only the page [url] can be shown. */
    data class Available(val version: String, val url: String, val apkUrl: String? = null) : UpdateResult
    data object Failed : UpdateResult
}

/** "1.10.0" is newer than "1.9.2"; a leading "v" and any "-suffix" are ignored. Non-numeric parts count as 0. */
fun isNewerVersion(latest: String, current: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(latest)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

/**
 * Looks at the latest GitHub Release of the project this build was made from. Optional (can be turned off in
 * Settings) and sends nothing but the request itself. Installing is done by [UpdateInstaller] after the user agrees.
 */
@Singleton
class UpdateChecker @Inject constructor(private val client: OkHttpClient) {
    /** False for builds made without a repository (local builds): the whole feature is hidden then. */
    val configured: Boolean get() = BuildConfig.GITHUB_REPO.isNotBlank()

    suspend fun check(currentVersion: String): UpdateResult = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "KUKATEL")
                .build()
            client.newCall(req).execute().use { r ->
                check(r.isSuccessful) { "HTTP ${r.code}" }
                val json = JSONObject(r.body?.string().orEmpty())
                val tag = json.getString("tag_name")
                if (isNewerVersion(tag, currentVersion)) UpdateResult.Available(tag.removePrefix("v"), json.getString("html_url"), apkUrl(json))
                else UpdateResult.UpToDate
            }
        }.getOrDefault(UpdateResult.Failed)
    }

    private fun apkUrl(release: JSONObject): String? {
        val assets = release.optJSONArray("assets") ?: return null
        return (0 until assets.length()).map { assets.getJSONObject(it).optString("browser_download_url") }
            .firstOrNull { it.endsWith(".apk") }
    }
}
