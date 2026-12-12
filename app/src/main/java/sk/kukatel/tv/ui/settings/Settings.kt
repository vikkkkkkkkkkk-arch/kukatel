@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui.settings

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.imageLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sk.kukatel.tv.R
import sk.kukatel.tv.data.AppSettings
import sk.kukatel.tv.data.PLAYER_EXO
import sk.kukatel.tv.data.PLAYER_VLC
import sk.kukatel.tv.data.PREFERRED_LANGUAGES
import sk.kukatel.tv.data.ProgressDao
import sk.kukatel.tv.data.QUALITY_PRESETS
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.data.TmdbAuth
import sk.kukatel.tv.data.TokenState
import sk.kukatel.tv.data.UpdateChecker
import sk.kukatel.tv.data.UpdateResult
import sk.kukatel.tv.ui.rememberQr
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import sk.kukatel.tv.data.WatchNext
import sk.kukatel.tv.data.WatchedDao
import sk.kukatel.tv.data.orderRows
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.KTextField
import sk.kukatel.tv.ui.autoFocus
import sk.kukatel.tv.ui.home.HomeRow
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.CardShape
import sk.kukatel.tv.ui.theme.SurfaceDark
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val store: SettingsStore,
    private val auth: TmdbAuth,
    private val progress: ProgressDao,
    private val watched: WatchedDao,
    private val watchNext: WatchNext,
    private val updates: UpdateChecker,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val updatesConfigured: Boolean get() = updates.configured
    val version: String = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    private val _update = MutableStateFlow<UpdateResult?>(null)
    /** Null = not checked yet (or a check is running). */
    val update: StateFlow<UpdateResult?> = _update

    fun checkUpdates() {
        _update.value = null
        viewModelScope.launch { _update.value = updates.check(version) }
    }

    /** Null until DataStore answered. */
    val settings: StateFlow<AppSettings?> = store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _token = MutableStateFlow(TokenState.Idle)
    val tokenState: StateFlow<TokenState> = _token

    fun update(t: (AppSettings) -> AppSettings) { viewModelScope.launch { store.update(t) } }

    fun verifyToken(token: String) {
        _token.value = TokenState.Checking
        viewModelScope.launch { _token.value = auth.verifyAndSave(token) }
    }

    fun resetToken() { _token.value = TokenState.Idle }

    fun clearImageCache() {
        context.imageLoader.memoryCache?.clear()
        viewModelScope.launch(Dispatchers.IO) { context.imageLoader.diskCache?.clear() }
    }

    /** Watched marks, playback positions and the system "Play Next" entries. The watchlist is kept. */
    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            progress.clear()
            watched.clear()
            watchNext.clear()
        }
    }
}

/** Next element of [list] after [current], wrapping around; the first one if [current] is not in the list. */
private fun <T> cycle(list: List<T>, current: T): T = list[(list.indexOf(current) + 1) % list.size]

@Composable
fun SettingsScreen(vm: SettingsViewModel = hiltViewModel(), onPhone: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val settings = s ?: return
    val on = stringResource(R.string.settings_on)
    val off = stringResource(R.string.settings_off)
    // One quiet check when the screen opens, if the user did not turn it off.
    LaunchedEffect(settings.checkUpdates) { if (settings.checkUpdates && vm.updatesConfigured) vm.checkUpdates() }

    LazyColumn(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineLarge) }

        item { Section(R.string.settings_section_general) }
        item { LanguageButton(Modifier.autoFocus()) }

        item { Section(R.string.settings_section_playback) }
        item {
            val name = stringResource(if (settings.player == PLAYER_VLC) R.string.settings_player_vlc else R.string.settings_player_exo)
            WideButton(stringResource(R.string.settings_player, name)) {
                vm.update { it.copy(player = cycle(listOf(PLAYER_EXO, PLAYER_VLC), it.player)) }
            }
        }
        item {
            val labels = listOf(R.string.quality_best, R.string.quality_1080, R.string.quality_1080_low, R.string.quality_720)
            val i = QUALITY_PRESETS.indexOf(settings.qualityOrder).coerceAtLeast(0)
            WideButton(stringResource(R.string.settings_quality, stringResource(labels[i]))) {
                vm.update { it.copy(qualityOrder = cycle(QUALITY_PRESETS, it.qualityOrder)) }
            }
        }
        item {
            WideButton(stringResource(R.string.settings_audio_lang, languageName(settings.audioLang))) {
                vm.update { it.copy(audioLang = cycle(PREFERRED_LANGUAGES, it.audioLang)) }
            }
        }
        item {
            val subs = listOf("") + PREFERRED_LANGUAGES
            val label = if (settings.subtitleLang.isEmpty()) off else languageName(settings.subtitleLang)
            WideButton(stringResource(R.string.settings_subtitle_lang, label)) {
                vm.update { it.copy(subtitleLang = cycle(subs, it.subtitleLang)) }
            }
        }

        item { Section(R.string.settings_section_ratings) }
        item {
            WideButton(stringResource(R.string.settings_tmdb_rating, if (settings.showTmdbRating) on else off)) {
                vm.update { it.copy(showTmdbRating = !it.showTmdbRating) }
            }
        }
        item {
            WideButton(stringResource(R.string.settings_csfd_rating, if (settings.showCsfdRating) on else off)) {
                vm.update { it.copy(showCsfdRating = !it.showCsfdRating) }
            }
        }

        item { Section(R.string.settings_section_rows) }
        val ordered = orderRows(HomeRow.entries, { it.name }, settings.rowOrder, emptySet())
        ordered.forEachIndexed { i, row ->
            item(key = row.name) {
                val hidden = row.name in settings.hiddenRows
                Row(
                    Modifier.fillMaxWidth().background(SurfaceDark, CardShape).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(row.title), color = if (hidden) TextMuted else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    KButton(stringResource(if (hidden) R.string.settings_row_show else R.string.settings_row_hide), onClick = {
                        vm.update { it.copy(hiddenRows = if (hidden) it.hiddenRows - row.name else it.hiddenRows + row.name) }
                    }, selected = !hidden)
                    KButton(stringResource(R.string.modules_up), onClick = { vm.update { moveRow(it, ordered.map(HomeRow::name), i, -1) } })
                    KButton(stringResource(R.string.modules_down), onClick = { vm.update { moveRow(it, ordered.map(HomeRow::name), i, 1) } })
                }
            }
        }

        item { Section(R.string.settings_section_tmdb) }
        item { TokenEditor(vm) }

        item { Section(R.string.settings_section_data) }
        item { WideButton(stringResource(R.string.settings_phone)) { onPhone() } }
        item { WideButton(stringResource(R.string.settings_clear_cache)) { vm.clearImageCache() } }
        item {
            var confirm by remember { mutableStateOf(false) }
            WideButton(stringResource(if (confirm) R.string.settings_clear_history_confirm else R.string.settings_clear_history)) {
                if (confirm) vm.clearHistory()
                confirm = !confirm
            }
        }

        if (vm.updatesConfigured) {
            item { Section(R.string.settings_section_updates) }
            item {
                WideButton(stringResource(R.string.settings_updates, if (settings.checkUpdates) on else off)) {
                    vm.update { it.copy(checkUpdates = !it.checkUpdates) }
                }
            }
            item { WideButton(stringResource(R.string.settings_check_now)) { vm.checkUpdates() } }
            item { UpdateStatus(vm) }
        }

        item { Section(R.string.settings_section_about) }
        item { About(vm.version) }
    }
}

/** Moves the row at [index] by [delta] in the visible order and stores the full order. */
private fun moveRow(s: AppSettings, names: List<String>, index: Int, delta: Int): AppSettings {
    val to = index + delta
    if (to !in names.indices) return s
    val l = names.toMutableList()
    l.add(to, l.removeAt(index))
    return s.copy(rowOrder = l)
}

@Composable
private fun Section(title: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = Accent, modifier = Modifier.padding(top = 18.dp))
}

@Composable
private fun WideButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    KButton(text, onClick = onClick, modifier = modifier.fillMaxWidth())
}

@Composable
private fun languageName(code: String): String = when (code) {
    "en" -> stringResource(R.string.lang_en)
    "cs" -> stringResource(R.string.lang_cs)
    "sk" -> stringResource(R.string.lang_sk)
    else -> Locale(code).let { it.getDisplayLanguage(it).replaceFirstChar(Char::uppercase) }
}

@Composable
private fun LanguageButton(modifier: Modifier) {
    // "" = follow the system language (AppCompat persists the choice).
    val options = listOf("", "en", "cs", "sk")
    val current = AppCompatDelegate.getApplicationLocales().get(0)?.language.orEmpty()
    val label = if (current.isEmpty()) stringResource(R.string.wizard_lang_system) else languageName(current)
    WideButton(stringResource(R.string.settings_language, label), modifier) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(cycle(options, current)))
    }
}

@Composable
private fun TokenEditor(vm: SettingsViewModel) {
    val state by vm.tokenState.collectAsStateWithLifecycle()
    var token by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KTextField(
            token, stringResource(R.string.wizard_token_hint),
            onChange = { token = it; if (state != TokenState.Idle && state != TokenState.Checking) vm.resetToken() },
            modifier = Modifier.fillMaxWidth(), keyboardType = KeyboardType.Ascii,
        )
        when (state) {
            TokenState.Ok -> Text(stringResource(R.string.web_token_saved), color = TextMuted)
            TokenState.Invalid -> Text(stringResource(R.string.wizard_token_invalid), color = Accent)
            TokenState.NetworkError -> Text(stringResource(R.string.wizard_token_network_error), color = Accent)
            TokenState.Checking -> Text(stringResource(R.string.wizard_token_checking), color = TextMuted)
            TokenState.Idle -> {}
        }
        KButton(stringResource(R.string.settings_token_save), onClick = { vm.verifyToken(token) }, enabled = state != TokenState.Checking)
    }
}

@Composable
private fun UpdateStatus(vm: SettingsViewModel) {
    val result by vm.update.collectAsStateWithLifecycle()
    when (val r = result) {
        null -> {}
        UpdateResult.UpToDate -> Text(stringResource(R.string.update_latest), color = TextMuted)
        UpdateResult.Failed -> Text(stringResource(R.string.update_failed), color = TextMuted)
        is UpdateResult.Available -> Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.update_available, r.version), color = Accent)
                Text(stringResource(R.string.update_howto), color = TextMuted)
                Text(r.url, color = TextMuted)
            }
            Image(rememberQr(r.url), contentDescription = r.url, modifier = Modifier.size(140.dp))
        }
    }
}

@Composable
private fun About(version: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.settings_version, version))
        // Required attribution text; do not translate.
        Text("This product uses the TMDB API but is not endorsed or certified by TMDB.", color = TextMuted)
        Text(stringResource(R.string.wizard_legal), color = TextMuted)
    }
}
