package sk.kukatel.tv.data

import android.content.Context
import org.json.JSONObject
import sk.kukatel.tv.R
import java.util.Locale

private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun langName(r: Context, code: String) = when (code) {
    "en" -> r.getString(R.string.lang_en)
    "cs" -> r.getString(R.string.lang_cs)
    "sk" -> r.getString(R.string.lang_sk)
    else -> Locale(code).let { it.getDisplayLanguage(it).replaceFirstChar(Char::uppercase) }
}

private fun select(id: String, label: String, options: List<Pair<String, String>>, current: String) =
    "<label class=\"field\"><span>${esc(label)}</span><select id=\"$id\">" +
        options.joinToString("") { (v, t) -> "<option value=\"${esc(v)}\"${if (v == current) " selected" else ""}>${esc(t)}</option>" } +
        "</select></label>"

private fun switch(id: String, label: String, on: Boolean) =
    "<label class=\"switch\"><span>${esc(label)}</span><input type=\"checkbox\" role=\"switch\" id=\"$id\"${if (on) " checked" else ""}></label>"

private fun settingsFields(r: Context, s: AppSettings, language: String): String {
    val qualityLabels = listOf(R.string.quality_best, R.string.quality_1080, R.string.quality_1080_low, R.string.quality_720)
    val langs = PREFERRED_LANGUAGES.map { it to langName(r, it) }
    return select("language", r.getString(R.string.settings_language),
        listOf("" to r.getString(R.string.wizard_lang_system)) + listOf("en", "cs", "sk").map { it to langName(r, it) }, language) +
        select("player", r.getString(R.string.settings_player), listOf(PLAYER_EXO to "ExoPlayer", PLAYER_VLC to "libVLC"), s.player) +
        select("quality", r.getString(R.string.settings_quality),
            QUALITY_PRESETS.indices.map { it.toString() to r.getString(qualityLabels[it]) }, QUALITY_PRESETS.indexOf(s.qualityOrder).coerceAtLeast(0).toString()) +
        select("audio", r.getString(R.string.settings_audio_lang), langs, s.audioLang) +
        select("subs", r.getString(R.string.settings_subtitle_lang), listOf("" to r.getString(R.string.web_off)) + langs, s.subtitleLang) +
        switch("tmdbRating", r.getString(R.string.settings_tmdb_rating_label), s.showTmdbRating) +
        switch("csfdRating", r.getString(R.string.settings_csfd_rating_label), s.showCsfdRating) +
        switch("updates", r.getString(R.string.settings_updates_label), s.checkUpdates)
}

/**
 * The page the phone opens. Self-contained (the phone may have no internet). Token and module state is
 * fetched from /state and written with textContent only, because module names come from third parties.
 */
internal fun phonePage(r: Context, key: String, settings: AppSettings, language: String, askToken: Boolean): String {
    fun t(id: Int) = esc(r.getString(id))
    fun js(id: Int) = JSONObject.quote(r.getString(id)) // also escapes "</"
    val tokenSection = """
<section><h2>${t(R.string.wizard_token_title)}</h2>
<form onsubmit="return send(this,'/token','token')"><input placeholder="${t(R.string.wizard_token_hint)}" aria-label="${t(R.string.wizard_token_hint)}" autocapitalize="off" autocomplete="off" required>
<button>${t(R.string.web_save)}</button></form></section>
""".trim()
    return """
<!doctype html><html lang="${esc(r.resources.configuration.locales[0].language)}"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><meta name="color-scheme" content="dark">
<title>KUKATEL</title>
<style>
:root{--ink:#09090b;--panel:#18181b;--line:#2c2c31;--text:#fafafa;--muted:#a1a1aa;--red:#ff3b3b;--ok:#3ddc84}
*{box-sizing:border-box}
body{margin:0 auto;max-width:520px;padding:20px 20px 96px;background:var(--ink);color:var(--text);font:16px/1.45 system-ui,-apple-system,Roboto,sans-serif}
h1{display:flex;align-items:center;gap:10px;margin:0 0 18px;font-size:1.15rem;font-weight:800;letter-spacing:.04em}
h1 i{border-left:16px solid var(--red);border-block:10px solid transparent}
h2{margin:0 0 12px;font-size:1.3rem;letter-spacing:-.01em}
.tv{aspect-ratio:16/9;border:6px solid #26262b;border-radius:14px;background:radial-gradient(120% 90% at 50% 0,#1f1f25,#101013);display:flex;flex-direction:column;justify-content:center;gap:14px;padding:0 24px}
.stand{width:34%;height:8px;margin:0 auto;background:#26262b;border-radius:0 0 8px 8px}
.line{display:flex;align-items:center;gap:12px;font-size:1.1rem;font-weight:600;color:var(--muted)}
.line b{flex:none;width:28px;height:28px;border-radius:50%;border:2px dashed #52525b;display:grid;place-items:center;color:var(--ink)}
.line.done{color:var(--text)} .line.done b{border:0;background:var(--ok)} .line.done b::after{content:"✓"}
section{padding:28px 0;border-bottom:1px solid var(--line)}
input,select,button{width:100%;min-height:50px;padding:12px 14px;font:inherit;color:var(--text);background:var(--panel);border:1px solid #3f3f46;border-radius:10px}
button,.button{margin-top:10px;border:0;background:var(--red);color:#140202;font-weight:700}
button:disabled{opacity:.55}
:focus-visible{outline:3px solid var(--text);outline-offset:2px}
ul{list-style:none;margin:16px 0 0;padding:0}
li{display:flex;gap:12px;align-items:center;padding:12px 0;border-top:1px solid var(--line)}
li b{color:var(--ok)} li.off b{color:var(--muted)} li div{min-width:0} li small{display:block;color:var(--muted);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.empty{margin:14px 0 0;color:var(--muted)}
.field{display:block;margin-bottom:14px} .field span{display:block;margin-bottom:6px;color:var(--muted);font-size:.9rem}
.switch{display:flex;justify-content:space-between;align-items:center;gap:16px;min-height:48px}
.switch input{appearance:none;flex:none;width:52px;min-height:30px;height:30px;padding:0;border-radius:15px;border:0;background:#3f3f46;position:relative}
.switch input::after{content:"";position:absolute;top:3px;left:3px;width:24px;height:24px;border-radius:50%;background:#fff;transition:left .15s}
.switch input:checked{background:var(--ok)} .switch input:checked::after{left:25px}
a{color:var(--text)}
#msg{position:fixed;left:16px;right:16px;bottom:16px;max-width:488px;margin:auto;padding:14px 16px;border-radius:12px;background:var(--text);color:var(--ink);font-weight:600}
#msg:empty{display:none} #msg.bad{background:var(--red)}
@media (prefers-reduced-motion:reduce){*{transition:none!important}}
</style></head><body>
<h1><i></i>KUKATEL</h1>
<div class="tv" aria-live="polite">
${if (askToken) "<div class=\"line\" id=\"st\"><b></b><span>${t(R.string.web_token_none)}</span></div>" else ""}
<div class="line" id="sm"><b></b><span>${t(R.string.modules_title)}: 0</span></div>
</div><div class="stand"></div>

${if (askToken) tokenSection else ""}

<section><h2>${t(R.string.modules_title)}</h2>
<form onsubmit="return send(this,'/module','url')"><input type="url" placeholder="${t(R.string.modules_add_hint)}" aria-label="${t(R.string.modules_add_hint)}" autocapitalize="off" autocomplete="off" required>
<button>${t(R.string.modules_add)}</button></form>
<ul id="mods"></ul><p class="empty" id="none" hidden>${t(R.string.modules_empty)}</p></section>

<section><h2>${t(R.string.web_settings)}</h2>
<form onsubmit="return saveSettings(this)">${settingsFields(r, settings, language)}<button>${t(R.string.web_save)}</button></form></section>

<section><h2>${t(R.string.web_backup)}</h2>
<p><a href="/export?k=$key">${t(R.string.web_export)}</a></p>
<input id="f" type="file" accept="application/json,.json" aria-label="${t(R.string.web_import)}">
<button onclick="imp(this)">${t(R.string.web_import)}</button></section>
<p id="msg" role="status"></p>
<script>
const K="$key",${'$'}=i=>document.getElementById(i);
const TOKEN_OK=${js(R.string.web_token_ok)},TOKEN_NONE=${js(R.string.web_token_none)},MODS=${js(R.string.modules_title)},OFF=${js(R.string.modules_off)},OFFLINE=${js(R.string.web_offline)};
let timer;
function toast(text,ok){const m=${'$'}('msg');m.textContent=text;m.className=ok?'':'bad';clearTimeout(timer);timer=setTimeout(()=>m.textContent='',4000)}
function line(id,done,text){${'$'}(id).classList.toggle('done',done);${'$'}(id).lastElementChild.textContent=text}
function el(tag,text){const e=document.createElement(tag);e.textContent=text;return e}
async function refresh(){
  const s=await(await fetch('/state?k='+K)).json();
  if(${'$'}('st'))line('st',s.token,s.token?TOKEN_OK:TOKEN_NONE);
  line('sm',s.modules.length>0,MODS+': '+s.modules.length);
  ${'$'}('none').hidden=s.modules.length>0;
  ${'$'}('mods').replaceChildren(...s.modules.map(m=>{
    const li=el('li',''),d=el('div','');if(!m.enabled)li.className='off';
    d.append(el('span',m.enabled?m.name:m.name+' ('+OFF+')'),el('small',m.host));li.append(el('b','✓'),d);return li}));
}
async function post(button,path,type,body){
  button.disabled=true;
  try{
    const r=await(await fetch(path+'?k='+K,{method:'POST',headers:{'Content-Type':type},body})).json();
    toast(r.msg,r.ok);await refresh();return r.ok;
  }catch(e){toast(OFFLINE,false);return false}
  finally{button.disabled=false}
}
function send(form,path,name){
  const i=form.querySelector('input');
  post(form.querySelector('button'),path,'application/x-www-form-urlencoded',name+'='+encodeURIComponent(i.value)).then(ok=>{if(ok)i.value=''});
  return false;
}
function saveSettings(form){
  const b={};['language','player','quality','audio','subs'].forEach(i=>b[i]=${'$'}(i).value);
  b.quality=+b.quality;['tmdbRating','csfdRating','updates'].forEach(i=>b[i]=${'$'}(i).checked);
  const changed=b.language!==${'$'}('language').querySelector('[selected]')?.value;
  post(form.querySelector('button'),'/settings','text/plain',JSON.stringify(b)).then(ok=>{if(ok&&changed)setTimeout(()=>location.reload(),800)});
  return false;
}
async function imp(button){
  const f=${'$'}('f').files[0];if(!f)return;
  if(await post(button,'/import','text/plain',await f.text()))setTimeout(()=>location.reload(),800);
}
refresh().catch(()=>toast(OFFLINE,false));
</script></body></html>
""".trimIndent()
}
