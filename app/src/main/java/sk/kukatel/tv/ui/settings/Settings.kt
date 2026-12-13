@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui.settings

import sk.kukatel.tv.ui.UpdateDialog
import android.content.Context
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.saveable.rememberSaveable
import sk.kukatel.tv.data.ProfileDao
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
import sk.kukatel.tv.data.UpdateChecker
import sk.kukatel.tv.data.UpdateResult
import sk.kukatel.tv.ui.rememberQr
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import sk.kukatel.tv.data.WatchNext
import sk.kukatel.tv.data.WatchedDao
import sk.kukatel.tv.data.orderRows
import sk.kukatel.tv.ui.ChoiceButton
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.KTextField
import sk.kukatel.tv.ui.rememberAutoFocus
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
    private val profileDao: ProfileDao,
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

    fun update(t: (AppSettings) -> AppSettings) { viewModelScope.launch { store.update(t) } }

    val profiles = profileDao.all()
    val activeProfile = profileDao.current()

    fun switchProfile(id: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            if (id == profileDao.activeProfile()) return@launch
            profileDao.activate(id)
            // The system "Play Next" row is shared by the whole TV; drop the previous user's entries.
            watchNext.clear()
        }
    }

    fun addProfile(name: String) {
        if (name.isNotEmpty()) viewModelScope.launch { profileDao.add(name) }
    }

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

/** The categories of Settings, in menu order. Phone setup and Modules have screens of their own. */
enum class SettingsPage(val title: Int) {
    Users(R.string.settings_section_users),
    General(R.string.settings_section_general),
    Playback(R.string.settings_section_playback),
    Ratings(R.string.settings_section_ratings),
    Rows(R.string.settings_section_rows),
    Data(R.string.settings_section_data),
    Updates(R.string.settings_section_updates),
    About(R.string.settings_section_about),
}

/** The category menu shown on the Settings tab. */
@Composable
fun SettingsMenu(vm: SettingsViewModel = hiltViewModel(), onPhone: () -> Unit, onModules: () -> Unit, onPage: (SettingsPage) -> Unit) {
    // Kept across Back, so the focus returns to the category that was open.
    var last by rememberSaveable { mutableStateOf("") }
    val first = rememberAutoFocus()
    val pages = SettingsPage.entries.filter { it != SettingsPage.Updates || vm.updatesConfigured }
    val entries = listOf(R.string.settings_phone to onPhone, R.string.home_modules to onModules) +
        pages.map { it.title to { onPage(it) } }
    val focused = entries.indexOfFirst { it.first.toString() == last }.coerceAtLeast(0)
    LazyColumn(Modifier.fillMaxSize().safeArea().padding(horizontal = 64.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineLarge) }
        itemsIndexed(entries) { i, (title, open) ->
            WideButton(stringResource(title), if (i == focused) first else Modifier) { last = title.toString(); open() }
        }
    }
}

@Composable
fun SettingsPageScreen(page: SettingsPage, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val settings = s ?: return
    val on = stringResource(R.string.settings_on)
    val off = stringResource(R.string.settings_off)
    // One quiet check when the updates page opens, if the user did not turn it off.
    if (page == SettingsPage.Updates) {
        LaunchedEffect(settings.checkUpdates) { if (settings.checkUpdates && vm.updatesConfigured) vm.checkUpdates() }
    }
    val profiles by vm.profiles.collectAsStateWithLifecycle(emptyList())
    val activeProfile by vm.activeProfile.collectAsStateWithLifecycle(1)

    val first = rememberAutoFocus()
    LazyColumn(Modifier.fillMaxSize().safeArea().padding(horizontal = 64.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(stringResource(page.title), style = MaterialTheme.typography.headlineLarge) }

        when (page) {
            SettingsPage.Users -> {
                item { Text(stringResource(R.string.users_hint), color = TextMuted) }
                item {
                    KButton(stringResource(R.string.user_default), onClick = { vm.switchProfile(1) }, selected = activeProfile == 1, modifier = first.fillMaxWidth())
                }
                items(profiles, key = { it.id }) { p ->
                    KButton(p.name, onClick = { vm.switchProfile(p.id) }, selected = activeProfile == p.id, modifier = Modifier.fillMaxWidth())
                }
                // Keyed: by position it would be rebuilt, and lose the focus, each time a user is added above it.
                item(key = "add") {
                    var name by remember { mutableStateOf("") }
                    // Button below the field: left and right move the cursor inside it.
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        KTextField(name, stringResource(R.string.user_name_hint), onChange = { name = it.take(24) }, modifier = Modifier.fillMaxWidth(), keyboardOnOk = true)
                        KButton(stringResource(R.string.user_add), onClick = { vm.addProfile(name.trim()); name = "" })
                    }
                }
            }
            SettingsPage.General -> item { LanguageButton(first) }
            SettingsPage.Playback -> {
                item {
                    ChoiceButton(
                        stringResource(R.string.settings_player), listOf(PLAYER_EXO to "ExoPlayer", PLAYER_VLC to "libVLC"),
                        settings.player, { v -> vm.update { it.copy(player = v) } }, first.fillMaxWidth(),
                    )
                }
                item {
                    val labels = listOf(R.string.quality_best, R.string.quality_1080, R.string.quality_1080_low, R.string.quality_720)
                    val options = QUALITY_PRESETS.mapIndexed { i, q -> q to stringResource(labels[i]) }
                    ChoiceButton(stringResource(R.string.settings_quality), options, settings.qualityOrder, { v -> vm.update { it.copy(qualityOrder = v) } }, Modifier.fillMaxWidth())
                }
                item {
                    val options = PREFERRED_LANGUAGES.map { it to languageName(it) }
                    ChoiceButton(stringResource(R.string.settings_audio_lang), options, settings.audioLang, { v -> vm.update { it.copy(audioLang = v) } }, Modifier.fillMaxWidth())
                }
                item {
                    val options = listOf("" to off) + PREFERRED_LANGUAGES.map { it to languageName(it) }
                    ChoiceButton(stringResource(R.string.settings_subtitle_lang), options, settings.subtitleLang, { v -> vm.update { it.copy(subtitleLang = v) } }, Modifier.fillMaxWidth())
                }
            }
            SettingsPage.Ratings -> {
                item {
                    WideButton(stringResource(R.string.settings_tmdb_rating, if (settings.showTmdbRating) on else off), first) {
                        vm.update { it.copy(showTmdbRating = !it.showTmdbRating) }
                    }
                }
                item {
                    WideButton(stringResource(R.string.settings_csfd_rating, if (settings.showCsfdRating) on else off)) {
                        vm.update { it.copy(showCsfdRating = !it.showCsfdRating) }
                    }
                }
            }
            SettingsPage.Rows -> {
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
                            }, selected = !hidden, modifier = if (i == 0) first else Modifier)
                            KButton(stringResource(R.string.modules_up), onClick = { vm.update { moveRow(it, ordered.map(HomeRow::name), i, -1) } })
                            KButton(stringResource(R.string.modules_down), onClick = { vm.update { moveRow(it, ordered.map(HomeRow::name), i, 1) } })
                        }
                    }
                }
            }
            SettingsPage.Data -> {
                item { WideButton(stringResource(R.string.settings_clear_cache), first) { vm.clearImageCache() } }
                item {
                    var confirm by remember { mutableStateOf(false) }
                    WideButton(stringResource(if (confirm) R.string.settings_clear_history_confirm else R.string.settings_clear_history)) {
                        if (confirm) vm.clearHistory()
                        confirm = !confirm
                    }
                }
            }
            SettingsPage.Updates -> {
                item {
                    WideButton(stringResource(R.string.settings_updates, if (settings.checkUpdates) on else off), first) {
                        vm.update { it.copy(checkUpdates = !it.checkUpdates) }
                    }
                }
                item { WideButton(stringResource(R.string.settings_check_now)) { vm.checkUpdates() } }
                item { UpdateStatus(vm) }
            }
            // Focusable, so that Back and the D-pad behave like on the other pages.
            SettingsPage.About -> item { About(vm.version, first) }
        }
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
    val options = listOf("" to stringResource(R.string.wizard_lang_system)) + listOf("en", "cs", "sk").map { it to languageName(it) }
    val current = AppCompatDelegate.getApplicationLocales().get(0)?.language.orEmpty()
    ChoiceButton(stringResource(R.string.settings_language), options, current, {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it))
    }, modifier.fillMaxWidth())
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
                var ask by remember { mutableStateOf(false) }
                r.apkUrl?.let { apk ->
                    KButton(stringResource(R.string.update_now), onClick = { ask = true })
                    if (ask) UpdateDialog(r.version, apk, onDismiss = { ask = false })
                }
                Text(stringResource(R.string.update_howto), color = TextMuted)
                Text(r.url, color = TextMuted)
            }
            Image(rememberQr(r.url), contentDescription = r.url, modifier = Modifier.size(140.dp))
        }
    }
}

@Composable
private fun About(version: String, modifier: Modifier) {
    Column(modifier.focusable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.settings_version, version))
        // Required attribution text; do not translate.
        Text("This product uses the TMDB API but is not endorsed or certified by TMDB.", color = TextMuted)
        Text(stringResource(R.string.wizard_legal), color = TextMuted)
    }
}
