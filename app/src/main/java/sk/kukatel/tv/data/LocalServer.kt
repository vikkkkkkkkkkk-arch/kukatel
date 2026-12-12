package sk.kukatel.tv.data

import android.content.Context
import android.content.res.Configuration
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

    @Synchronized
    fun start() {
        if (server != null) return
        val key = randomKey()
        val s = Server(key)
        runCatching { s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false) }.onFailure { return }
        server = s
        _url.value = lanAddress()?.let { "http://$it:${s.listeningPort}/?k=$key" }
    }

    @Synchronized
    fun stop() {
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
                Method.GET to "/" -> newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", page(res))
                Method.GET to "/export" -> runBlocking { backup.export() }.let {
                    newFixedLengthResponse(Response.Status.OK, "application/json", it).apply {
                        addHeader("Content-Disposition", "attachment; filename=\"kukatel-backup.json\"")
                    }
                }
                Method.POST to "/token" -> reply(
                    when (runBlocking { auth.verifyAndSave(session.parms["token"].orEmpty()) }) {
                        TokenState.Ok -> res.getString(R.string.web_token_saved)
                        TokenState.NetworkError -> res.getString(R.string.wizard_token_network_error)
                        else -> res.getString(R.string.wizard_token_invalid)
                    }
                )
                Method.POST to "/module" -> reply(
                    when (runBlocking { modules.add(session.parms["url"].orEmpty()) }) {
                        AddResult.Added -> res.getString(R.string.modules_add_ok)
                        AddResult.Exists -> res.getString(R.string.modules_add_exists)
                        AddResult.Network -> res.getString(R.string.modules_add_network)
                        AddResult.Invalid -> res.getString(R.string.modules_add_invalid)
                    }
                )
                Method.POST to "/settings" -> reply(
                    if (runBlocking { applySettings(files["postData"].orEmpty()) }) res.getString(R.string.web_saved_ok) else res.getString(R.string.web_import_failed)
                )
                Method.POST to "/import" -> reply(
                    res.getString(if (runBlocking { backup.import(files["postData"].orEmpty()) }) R.string.web_imported else R.string.web_import_failed)
                )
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

        private fun langName(r: Context, code: String) = when (code) {
            "en" -> r.getString(R.string.lang_en)
            "cs" -> r.getString(R.string.lang_cs)
            "sk" -> r.getString(R.string.lang_sk)
            else -> java.util.Locale(code).let { it.getDisplayLanguage(it).replaceFirstChar(Char::uppercase) }
        }

        private fun select(id: String, label: String, options: List<Pair<String, String>>, current: String) =
            "<label>${esc(label)}</label><select id=\"$id\">" +
                options.joinToString("") { (v, t) -> "<option value=\"${esc(v)}\"${if (v == current) " selected" else ""}>${esc(t)}</option>" } +
                "</select>"

        private fun check(id: String, label: String, on: Boolean) =
            "<label class=\"c\"><input type=\"checkbox\" id=\"$id\"${if (on) " checked" else ""}> ${esc(label)}</label>"

        private fun settingsForm(r: Context): String {
            val s = runBlocking { store.settings.first() }
            val qualityLabels = listOf(R.string.quality_best, R.string.quality_1080, R.string.quality_1080_low, R.string.quality_720)
            val lang = AppCompatDelegate.getApplicationLocales().get(0)?.language.orEmpty()
            val langs = PREFERRED_LANGUAGES.map { it to langName(r, it) }
            return select("language", r.getString(R.string.settings_language),
                listOf("" to r.getString(R.string.wizard_lang_system)) + listOf("en", "cs", "sk").map { it to langName(r, it) }, lang) +
                select("player", r.getString(R.string.settings_player), listOf(PLAYER_EXO to "ExoPlayer", PLAYER_VLC to "libVLC"), s.player) +
                select("quality", r.getString(R.string.settings_quality),
                    QUALITY_PRESETS.mapIndexed { i, _ -> i.toString() to r.getString(qualityLabels[i]) }, QUALITY_PRESETS.indexOf(s.qualityOrder).coerceAtLeast(0).toString()) +
                select("audio", r.getString(R.string.settings_audio_lang), langs, s.audioLang) +
                select("subs", r.getString(R.string.settings_subtitle_lang), listOf("" to r.getString(R.string.web_off)) + langs, s.subtitleLang) +
                check("tmdbRating", r.getString(R.string.settings_tmdb_rating_label), s.showTmdbRating) +
                check("csfdRating", r.getString(R.string.settings_csfd_rating_label), s.showCsfdRating) +
                check("updates", r.getString(R.string.settings_updates_label), s.checkUpdates) +
                "<button onclick=\"saveSettings()\">${esc(r.getString(R.string.web_save))}</button>"
        }

        private fun text(status: Response.IStatus, body: String) = newFixedLengthResponse(status, "text/plain", body)

        private fun reply(message: String) =
            newFixedLengthResponse(Response.Status.OK, "application/json", JSONObject().put("msg", message).toString())

        private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        private fun page(r: Context) = """
<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>KUKATEL</title>
<style>
body{font-family:sans-serif;background:#09090b;color:#fafafa;margin:0;padding:20px;max-width:560px}
h1{color:#ff3b3b} h2{margin-top:28px;font-size:1.1em}
label{display:block;margin-top:10px;color:#a1a1aa} label.c{color:#fafafa} input[type=checkbox]{width:auto;margin-right:8px}
select,input,button{width:100%;box-sizing:border-box;padding:14px;margin:6px 0;font-size:1em;border-radius:10px;border:1px solid #444;background:#18181b;color:#fafafa}
button{background:#ff3b3b;border:0;font-weight:bold} a{color:#ff3b3b} #msg{margin-top:20px;color:#ffc107}
</style></head><body>
<h1>KUKATEL</h1>
<h2>${esc(r.getString(R.string.web_settings))}</h2>
${settingsForm(r)}
<h2>${esc(r.getString(R.string.wizard_token_title))}</h2>
<input id="t" placeholder="${esc(r.getString(R.string.wizard_token_hint))}" autocapitalize="off" autocomplete="off">
<button onclick="send('/token','token','t')">${esc(r.getString(R.string.web_save))}</button>
<h2>${esc(r.getString(R.string.modules_title))}</h2>
<input id="m" placeholder="${esc(r.getString(R.string.modules_add_hint))}" autocapitalize="off" autocomplete="off">
<button onclick="send('/module','url','m')">${esc(r.getString(R.string.modules_add))}</button>
<h2>${esc(r.getString(R.string.web_backup))}</h2>
<a href="/export?k=$key">${esc(r.getString(R.string.web_export))}</a>
<input id="f" type="file" accept="application/json,.json">
<button onclick="imp()">${esc(r.getString(R.string.web_import))}</button>
<p id="msg"></p>
<script>
const K="$key",msg=document.getElementById('msg');
async function show(r){msg.textContent=(await r.json()).msg}
async function send(path,name,id){
  const v=document.getElementById(id).value;
  show(await fetch(path+'?k='+K,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:name+'='+encodeURIComponent(v)}));
}
async function saveSettings(){
  const g=i=>document.getElementById(i),b={};
  ['language','player','quality','audio','subs'].forEach(i=>b[i]=g(i).value);
  b.quality=+b.quality;['tmdbRating','csfdRating','updates'].forEach(i=>b[i]=g(i).checked);
  const r=await fetch('/settings?k='+K,{method:'POST',headers:{'Content-Type':'text/plain'},body:JSON.stringify(b)});
  await show(r); setTimeout(()=>location.reload(),800);
}
async function imp(){
  const f=document.getElementById('f').files[0]; if(!f) return;
  show(await fetch('/import?k='+K,{method:'POST',headers:{'Content-Type':'text/plain'},body:await f.text()}));
}
</script></body></html>
""".trimIndent()
    }
}
