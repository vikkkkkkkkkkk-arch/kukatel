package sk.kukatel.tv.data

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import dagger.hilt.android.qualifiers.ApplicationContext
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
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
                Method.POST to "/import" -> reply(
                    res.getString(if (runBlocking { backup.import(files["postData"].orEmpty()) }) R.string.web_imported else R.string.web_import_failed)
                )
                else -> text(Response.Status.NOT_FOUND, "not found")
            }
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
input,button{width:100%;box-sizing:border-box;padding:14px;margin:6px 0;font-size:1em;border-radius:10px;border:1px solid #444;background:#18181b;color:#fafafa}
button{background:#ff3b3b;border:0;font-weight:bold} a{color:#ff3b3b} #msg{margin-top:20px;color:#ffc107}
</style></head><body>
<h1>KUKATEL</h1>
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
async function imp(){
  const f=document.getElementById('f').files[0]; if(!f) return;
  show(await fetch('/import?k='+K,{method:'POST',headers:{'Content-Type':'text/plain'},body:await f.text()}));
}
</script></body></html>
""".trimIndent()
    }
}
