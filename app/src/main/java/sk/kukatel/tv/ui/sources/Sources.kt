@file:OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)

package sk.kukatel.tv.ui.sources

import sk.kukatel.tv.ui.rememberAutoFocus
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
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
import kotlinx.coroutines.async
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
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.autoFocus
import sk.kukatel.tv.ui.theme.Accent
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
    private val season: Int = checkNotNull(handle["season"])
    private val episode: Int = checkNotNull(handle["episode"])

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
            val modules = repo.enabled.first()
            val prefs = settings.settings.first().playbackPrefs()
            val lang = tmdbLang()
            detail = runCatching {
                if (type == TYPE_MOVIE) api.movie(id, lang, "external_ids") else api.tv(id, lang, "external_ids")
            }.getOrNull()
            val imdb = detail?.externalIds?.imdbId
            if (modules.isEmpty() || imdb == null) {
                _state.value = SourcesState(noModules = modules.isEmpty())
                return@launch
            }
            _state.value = SourcesState(pending = modules.size)
            // Results appear as each module answers, so one slow addon never blocks the list.
            modules.map { m ->
                async {
                    val found = repo.streams(m, type, imdb, season, episode)
                    val cur = _state.value
                    _state.value = cur.copy(pending = cur.pending - 1, streams = StreamParser.sort(cur.streams + found, prefs))
                }
            }
        }
    }
}

@Composable
fun SourcesScreen(vm: SourcesViewModel = hiltViewModel(), onOpenModules: () -> Unit, onPlay: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.sources_title), style = MaterialTheme.typography.headlineLarge)
        when {
            s.noModules -> {
                Text(stringResource(R.string.sources_no_modules), color = TextMuted)
                KButton(stringResource(R.string.home_modules), onClick = onOpenModules, modifier = Modifier.autoFocus())
            }
            s.searching -> Text(stringResource(R.string.sources_searching), color = TextMuted)
            s.streams.isEmpty() -> Text(stringResource(R.string.sources_none_found), color = TextMuted)
        }
        // Created once there is something to focus; the request expires a few frames after creation.
        val first = if (s.streams.isEmpty()) Modifier else rememberAutoFocus()
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(s.streams) { i, stream ->
                StreamRow(
                    stream,
                    onClick = { vm.play(stream, onPlay) },
                    modifier = if (i == 0) first else Modifier,
                )
            }
        }
    }
}

@Composable
private fun StreamRow(s: SourceStream, onClick: () -> Unit, modifier: Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = CardDefaults.shape(CardShape),
        scale = CardDefaults.scale(focusedScale = 1.02f),
        border = CardDefaults.border(focusedBorder = FocusBorder),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s.moduleName, color = Accent, style = MaterialTheme.typography.labelLarge)
                Text(s.title.lineSequence().firstOrNull().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                s.tags.sizeBytes?.let { Text(formatSize(it), color = TextMuted) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                labels(s.tags).forEach { Chip(it) }
            }
        }
    }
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
    addAll(t.audio)
    t.languages.forEach { add(it.uppercase()) }
}

private fun formatSize(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024 * 1024)
    return if (gb >= 1) "%.1f GB".format(gb) else "%d MB".format(bytes / (1024 * 1024))
}
