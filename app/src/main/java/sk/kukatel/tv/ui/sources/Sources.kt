@file:OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)

package sk.kukatel.tv.ui.sources

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import sk.kukatel.tv.data.Episode
import sk.kukatel.tv.data.Module
import sk.kukatel.tv.ui.Backdrop
import sk.kukatel.tv.ui.rememberAutoFocus
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import sk.kukatel.tv.R
import sk.kukatel.tv.data.ModuleRepository
import sk.kukatel.tv.data.PlayRequest
import sk.kukatel.tv.data.PlaybackSession
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.data.SourceStream
import sk.kukatel.tv.data.TYPE_MOVIE
import sk.kukatel.tv.data.TmdbApi
import sk.kukatel.tv.data.TmdbDetail
import sk.kukatel.tv.data.tmdbLang
import sk.kukatel.tv.data.StreamParser
import sk.kukatel.tv.data.StreamTags
import sk.kukatel.tv.data.languageLabel
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.autoFocus
import sk.kukatel.tv.ui.theme.CardShape
import sk.kukatel.tv.ui.theme.FocusBorder
import sk.kukatel.tv.ui.theme.SurfaceDark
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

/** Slightly lighter than the card (SurfaceDark) so tags stay visible on it. */
private val ChipBg = androidx.compose.ui.graphics.Color(0xFF2E2E33)

data class SourcesState(
    val pending: Int = 0,
    val noModules: Boolean = false,
    val streams: List<SourceStream> = emptyList(),
    val detail: TmdbDetail? = null,
    /** Set for a series: the episode the sources belong to. */
    val episode: Episode? = null,
    /** From the subtitle addons; they are offered in the player for every source. */
    val addonSubtitles: List<String> = emptyList(),
) {
    val searching: Boolean get() = pending > 0
}

@HiltViewModel
class SourcesViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: ModuleRepository,
    private val api: TmdbApi,
    private val session: PlaybackSession,
    private val settings: SettingsStore,
) : ViewModel() {
    private val type: String = checkNotNull(handle["type"])
    private val id: Int = checkNotNull(handle["id"])
    // A movie's detail page has no season/episode in its route.
    val season: Int = handle["season"] ?: 0
    private val episode: Int = handle["episode"] ?: 0

    private val _state = MutableStateFlow(SourcesState(pending = 1))
    val state: StateFlow<SourcesState> = _state
    private var detail: TmdbDetail? = null

    /** Hands the chosen stream to the player; [go] then navigates. */
    fun play(stream: SourceStream, go: () -> Unit) {
        val d = detail ?: return
        val imdb = d.externalIds.imdbId ?: return
        session.request = PlayRequest(type, id, imdb, season, episode, d.displayTitle, d.posterUrl, d.backdropUrl, stream)
        go()
    }

    init {
        viewModelScope.launch {
            // Starts over when a module is added or switched on/off, e.g. on the way back from the Modules screen.
            repo.enabled.distinctUntilChangedBy { list -> list.map { it.manifestUrl } }.collectLatest { load(it) }
        }
    }

    private suspend fun load(modules: List<Module>) = coroutineScope {
        _state.value = SourcesState(pending = 1)
        val prefs = settings.settings.first().playbackPrefs()
        val lang = tmdbLang()
        detail = runCatching {
            if (type == TYPE_MOVIE) api.movie(id, lang, "external_ids") else api.tv(id, lang, "external_ids")
        }.getOrNull()
        val ep = if (episode == 0) null else runCatching { api.season(id, season, lang).episodes.firstOrNull { it.number == episode } }.getOrNull()
        val imdb = detail?.externalIds?.imdbId
        if (modules.isEmpty() || imdb == null) {
            _state.value = SourcesState(noModules = modules.isEmpty(), detail = detail, episode = ep)
            return@coroutineScope
        }
        _state.value = SourcesState(pending = modules.size, detail = detail, episode = ep)
        launch {
            val found = repo.subtitles(type, imdb, season, episode).mapNotNull { it.lang?.let(::languageLabel) }.distinct()
            _state.value = _state.value.copy(addonSubtitles = found.sortedByLanguage())
        }
        // Results appear as each module answers, so one slow addon never blocks the list.
        modules.forEach { m ->
            launch {
                val found = repo.streams(m, type, imdb, season, episode)
                val cur = _state.value
                _state.value = cur.copy(pending = cur.pending - 1, streams = StreamParser.sort(cur.streams + found, prefs))
            }
        }
    }
}

/** The sources page of one episode. A movie shows the same [SourcePicker] right on its detail page. */
@Composable
fun SourcesScreen(vm: SourcesViewModel = hiltViewModel(), onOpenModules: () -> Unit, onPlay: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val d = s.detail
    Box(Modifier.fillMaxSize()) {
        Backdrop(d?.backdropUrl)
        Column(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (d != null) {
                Text(
                    d.years?.let { "${d.displayTitle} ($it)" } ?: d.displayTitle,
                    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                s.episode?.let { e ->
                    Text(listOfNotNull("S%02dE%02d".format(vm.season, e.number), e.airDate, e.name).joinToString("  •  "))
                }
                Text(
                    (s.episode?.overview?.takeIf { it.isNotBlank() } ?: d.overview).orEmpty(),
                    maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(0.72f),
                )
            }
            SourcePicker(vm, onOpenModules, onPlay, Modifier.padding(top = 8.dp))
        }
    }
}

/** Tabs per module, the streams as a row of cards, and everything known about the focused one underneath. */
@Composable
fun SourcePicker(vm: SourcesViewModel, onOpenModules: () -> Unit, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    val s by vm.state.collectAsStateWithLifecycle()
    var module by rememberSaveable { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<SourceStream?>(null) }
    val modules = s.streams.map { it.moduleName }.distinct()
    val shown = s.streams.filter { module == null || it.moduleName == module }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            s.noModules -> {
                Text(stringResource(R.string.sources_no_modules), color = TextMuted)
                KButton(stringResource(R.string.home_modules), onClick = onOpenModules, modifier = Modifier.autoFocus())
            }
            s.searching -> Text(stringResource(R.string.sources_searching), color = TextMuted)
            s.streams.isEmpty() -> Text(stringResource(R.string.sources_none_found), color = TextMuted)
        }
        if (s.streams.isEmpty()) return@Column
        if (modules.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                items(listOf<String?>(null) + modules) { m ->
                    KButton(m ?: stringResource(R.string.search_all), onClick = { module = m }, selected = m == module)
                }
            }
        }
        // Created once there is something to focus; the request expires a few frames after creation.
        val first = rememberAutoFocus()
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(8.dp)) {
            itemsIndexed(shown) { i, stream ->
                Card(
                    onClick = { vm.play(stream, onPlay) },
                    modifier = (if (i == 0) first else Modifier).width(220.dp).onFocusChanged { if (it.isFocused) picked = stream },
                    shape = CardDefaults.shape(CardShape),
                    scale = CardDefaults.scale(focusedScale = 1.05f),
                    border = CardDefaults.border(focusedBorder = FocusBorder),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(headline(stream.tags), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val line = listOfNotNull(stream.tags.sizeBytes?.let(::formatSize), stream.tags.codec, stream.moduleName)
                        Text(line.joinToString("  •  "), style = MaterialTheme.typography.labelMedium, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // Always two lines, so cards keep one height.
                        Text("🔊 " + audioLabels(stream).joinToString(" ").ifEmpty { "?" }, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("💬 " + subtitleLabels(stream).joinToString(" ").ifEmpty { "–" }, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        (picked?.takeIf { it in shown } ?: shown.firstOrNull())?.let { SourceDetails(it) }
        if (s.addonSubtitles.isNotEmpty()) Text(stringResource(R.string.sources_addon_subs, s.addonSubtitles.joinToString(" ")), color = TextMuted)
    }
}

@Composable
private fun SourceDetails(s: SourceStream) {
    Column(
        Modifier.fillMaxWidth().background(SurfaceDark, CardShape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(s.title, maxLines = 4, overflow = TextOverflow.Ellipsis)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            labels(s.tags).forEach { Chip(it) }
        }
        val audio = audioLabels(s) + s.tags.audio
        if (audio.isNotEmpty()) Text("🔊 " + audio.joinToString("  •  "), color = TextMuted, maxLines = 1)
        val subs = subtitleLabels(s)
        if (subs.isNotEmpty()) Text("💬 " + subs.joinToString("  •  "), color = TextMuted, maxLines = 1)
    }
}

/** CZ, SK and EN first, the rest as found. */
private fun List<String>.sortedByLanguage() = sortedBy { listOf("CZ", "SK", "EN").indexOf(it).let { i -> if (i < 0) 3 else i } }

private fun audioLabels(s: SourceStream) = s.tags.languages.map { if (it == "multi") "MULTI" else languageLabel(it) }.distinct().sortedByLanguage()

private fun subtitleLabels(s: SourceStream) =
    (s.tags.subLanguages.map(::languageLabel) + s.subtitles.mapNotNull { it.lang?.let(::languageLabel) }).distinct().sortedByLanguage()

/** "4K  DV • HDR", or the first line of the name when the stream says nothing about its quality. */
private fun headline(t: StreamTags): String {
    val q = when (t.quality) { 2160 -> "4K"; 1080 -> "Full HD"; 720 -> "HD"; 480 -> "SD"; else -> "?" }
    return (listOf(q) + t.hdr).joinToString("  •  ")
}

@Composable
private fun Chip(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.background(ChipBg, CardShape).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

private fun labels(t: StreamTags): List<String> = buildList {
    t.quality?.let { add("${it}p") }
    addAll(t.hdr)
    t.codec?.let { add(it) }
    t.sizeBytes?.let { add(formatSize(it)) }
}

private fun formatSize(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024 * 1024)
    return if (gb >= 1) "%.1f GB".format(gb) else "%d MB".format(bytes / (1024 * 1024))
}
