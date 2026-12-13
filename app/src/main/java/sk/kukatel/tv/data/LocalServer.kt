package sk.kukatel.tv.data

import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatDelegate
import dagger.hilt.android.qualifiers.ApplicationContext
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import androidx.core.os.LocaleListCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import sk.kukatel.tv.R
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A tiny web server on the local network so the user can type the TMDB token / module URLs on a phone
 * and move settings in and out as a JSON file.
 *
 * It runs only while a screen that shows its QR code is open, and every request must carry a random key
 * that is part of the QR address, so another device on the network cannot guess its way in.
 */
private const val STOP_DELAY_MS = 2000L

@Singleton
class LocalServer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: TmdbAuth,
    private val modules: ModuleRepository,
    private val backup: BackupService,
    private val store: SettingsStore,
) {
    private var server: Server? = null
    private val _url = MutableStateFlow<String?>(null)
    /** Address to open on the phone (with the key), or null when stopped or when there is no LAN address. */
    val url: StateFlow<String?> = _url

    private val main = Handler(Looper.getMainLooper())
    private val shutdown = Runnable { shutDown() }

    @Synchronized
    fun start() {
        main.removeCallbacks(shutdown)
        if (server != null) return
        val key = randomKey()
        val s = Server(key)
        runCatching { s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false) }.onFailure { return }
        server = s
        _url.value = lanAddress()?.let { "http://$it:${s.listeningPort}/?k=$key" }
    }

    /** Delayed, so that moving to another screen with the QR code keeps the same address and the open phone page. */
    fun stop() {
        main.postDelayed(shutdown, STOP_DELAY_MS)
    }

    @Synchronized
    private fun shutDown() {
        server?.stop()
        server = null
        _url.value = null
    }

    private fun randomKey(): String {
        val chars = "abcdefghijkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        return (1..10).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }

    /** First private IPv4 address of this device (192.168.x.x, 10.x.x.x, 172.16-31.x.x). */
    private fun lanAddress(): String? = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }?.hostAddress

    /** Resources in the app's own language, not the system one. */
    private fun localized(): Context {
        val locale = AppCompatDelegate.getApplicationLocales().get(0) ?: return context
        val cfg = Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(cfg)
    }

    private inner class Server(private val key: String) : NanoHTTPD(0) {
        override fun serve(session: IHTTPSession): Response {
            val files = HashMap<String, String>()
            if (session.method == Method.POST) {
                try { session.parseBody(files) } catch (e: Exception) { return text(Response.Status.BAD_REQUEST, "bad request") }
            }
            if (session.parms["k"] != key) return text(Response.Status.FORBIDDEN, "forbidden")
            val res = localized()
            return when (session.method to session.uri) {
                Method.GET to "/" -> newFixedLengthResponse(
                    Response.Status.OK, "text/html; charset=utf-8",
                    phonePage(res, key, runBlocking { store.settings.first() }, AppCompatDelegate.getApplicationLocales().get(0)?.language.orEmpty(),
                        askToken = !runBlocking { store.setupDone.first() }),
                )
                Method.GET to "/state" -> json(state())
                Method.GET to "/export" -> runBlocking { backup.export() }.let {
                    newFixedLengthResponse(Response.Status.OK, "application/json", it).apply {
                        addHeader("Content-Disposition", "attachment; filename=\"kukatel-backup.json\"")
                    }
                }
                Method.POST to "/token" -> if (runBlocking { store.setupDone.first() }) text(Response.Status.FORBIDDEN, "forbidden") else {
                    val r = runBlocking { auth.verifyAndSave(session.parms["token"].orEmpty()) }
                    reply(res, r == TokenState.Ok, when (r) {
                        TokenState.Ok -> R.string.web_token_saved
                        TokenState.NetworkError -> R.string.wizard_token_network_error
                        else -> R.string.wizard_token_invalid
                    })
                }
                Method.POST to "/module" -> {
                    val r = runBlocking { modules.add(session.parms["url"].orEmpty()) }
                    reply(res, r == AddResult.Added, when (r) {
                        AddResult.Added -> R.string.modules_add_ok
                        AddResult.Exists -> R.string.modules_add_exists
                        AddResult.Network -> R.string.modules_add_network
                        AddResult.Invalid -> R.string.modules_add_invalid
                    })
                }
                Method.POST to "/settings" -> {
                    val ok = runBlocking { applySettings(files["postData"].orEmpty()) }
                    reply(res, ok, if (ok) R.string.web_saved_ok else R.string.web_import_failed)
                }
                Method.POST to "/import" -> {
                    val ok = runBlocking { backup.import(files["postData"].orEmpty()) }
                    reply(res, ok, if (ok) R.string.web_imported else R.string.web_import_failed)
                }
                else -> text(Response.Status.NOT_FOUND, "not found")
            }
        }

        /** Body: {"language","player","quality","audio","subs","tmdbRating","csfdRating","updates"}. */
        private suspend fun applySettings(body: String): Boolean {
            val j = try { JSONObject(body) } catch (e: Exception) { return false }
            val quality = QUALITY_PRESETS.getOrNull(j.optInt("quality", -1)) ?: return false
            val audio = j.optString("audio")
            val subs = j.optString("subs")
            val player = j.optString("player")
            if (player != PLAYER_EXO && player != PLAYER_VLC) return false
            if (audio !in PREFERRED_LANGUAGES || (subs.isNotEmpty() && subs !in PREFERRED_LANGUAGES)) return false
            store.update {
                it.copy(
                    player = player, qualityOrder = quality, audioLang = audio, subtitleLang = subs,
                    showTmdbRating = j.optBoolean("tmdbRating"), showCsfdRating = j.optBoolean("csfdRating"), checkUpdates = j.optBoolean("updates"),
                )
            }
            withContext(Dispatchers.Main) { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(j.optString("language"))) }
            return true
        }

        private fun state(): String = runBlocking {
            val list = JSONArray()
            modules.modules.first().forEach {
                // Host only: addon URLs can carry the user's API keys in their path.
                list.put(JSONObject().put("name", it.name).put("enabled", it.enabled).put("host", it.manifestUrl.toHttpUrlOrNull()?.host.orEmpty()))
            }
            JSONObject().put("token", !store.token.first().isNullOrBlank()).put("modules", list).toString()
        }

        private fun text(status: Response.IStatus, body: String) = newFixedLengthResponse(status, "text/plain", body)

        private fun json(body: String) = newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", body)

        private fun reply(res: Context, ok: Boolean, message: Int) = json(JSONObject().put("ok", ok).put("msg", res.getString(message)).toString())
    }
}
