@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui.detail

import sk.kukatel.tv.ui.Backdrop
import sk.kukatel.tv.ui.autoFocus
import sk.kukatel.tv.ui.sources.SourcePicker
import sk.kukatel.tv.ui.sources.SourcesViewModel
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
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
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sk.kukatel.tv.R
import sk.kukatel.tv.data.Csfd
import sk.kukatel.tv.data.SettingsStore
import kotlinx.coroutines.flow.first
import sk.kukatel.tv.data.Episode
import sk.kukatel.tv.data.WatchlistRepository
import sk.kukatel.tv.data.TYPE_MOVIE
import sk.kukatel.tv.data.TmdbApi
import sk.kukatel.tv.data.TmdbDetail
import sk.kukatel.tv.data.Watched
import sk.kukatel.tv.data.WatchedDao
import sk.kukatel.tv.data.tmdbLang
import sk.kukatel.tv.data.watchedKey
import sk.kukatel.tv.ui.Centered
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.rememberAutoFocus
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.CardShape
import sk.kukatel.tv.ui.theme.FocusBorder
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

sealed interface DetailState {
    data object Loading : DetailState
    data object Error : DetailState
    data class Ready(val detail: TmdbDetail) : DetailState
}

@HiltViewModel
class DetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val api: TmdbApi,
    private val dao: WatchedDao,
    private val watchlist: WatchlistRepository,
    private val csfdRatings: Csfd,
    private val settings: SettingsStore,
) : ViewModel() {
    val showTmdbRating: StateFlow<Boolean> = settings.settings.map { it.showTmdbRating }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val type: String = checkNotNull(handle["type"])
    val id: Int = checkNotNull(handle["id"])

    private val _state = MutableStateFlow<DetailState>(DetailState.Loading)
    val state: StateFlow<DetailState> = _state
    private val _season = MutableStateFlow(1)
    val season: StateFlow<Int> = _season
    private val _episodes = MutableStateFlow<List<Episode>>(emptyList())
    val episodes: StateFlow<List<Episode>> = _episodes

    val watched: StateFlow<Set<String>> = dao.keys("$type:$id:").map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val watching: StateFlow<Boolean> = watchlist.isWatching(type, id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // ČSFD is optional and slow; it fills in later and never blocks the screen.
    private val _csfd = MutableStateFlow<Int?>(null)
    val csfd: StateFlow<Int?> = _csfd

    init { load() }

    fun toggleWatchlist(d: TmdbDetail) {
        viewModelScope.launch { if (watching.value) watchlist.remove(type, id) else watchlist.add(type, d) }
    }

    fun load() {
        _state.value = DetailState.Loading
        viewModelScope.launch {
            val lang = tmdbLang()
            suspend fun fetch(l: String) = if (type == TYPE_MOVIE) api.movie(id, l) else api.tv(id, l)
            runCatching {
                val d = fetch(lang)
                // TMDB often has no Slovak or Czech description; English is better than none.
                if (!d.overview.isNullOrBlank()) d else d.copy(overview = runCatching { fetch("en-US").overview }.getOrNull())
            }
                .onSuccess { d ->
                    _state.value = DetailState.Ready(d)
                    // ČSFD is only asked when the user wants its rating shown (it sends the title to csfd.cz).
                    if (settings.settings.first().showCsfdRating) launch { _csfd.value = csfdRatings.rating(d.displayTitle, d.year) }
                    // Season 0 is "Specials"; start at the first regular season.
                    d.seasons.firstOrNull { it.number >= 1 }?.let { selectSeason(it.number) }
                }
                .onFailure { _state.value = DetailState.Error }
        }
    }

    fun selectSeason(n: Int) {
        _season.value = n
        viewModelScope.launch {
            _episodes.value = runCatching { api.season(id, n, tmdbLang()).episodes }.getOrDefault(emptyList())
        }
    }

    fun toggleWatched(season: Int, episode: Int) {
        val key = watchedKey(type, id, season, episode)
        viewModelScope.launch {
            if (key in watched.value) dao.remove(key) else dao.add(Watched(key, System.currentTimeMillis()))
        }
    }
}

@Composable
fun DetailScreen(
    vm: DetailViewModel = hiltViewModel(),
    onSources: (type: String, id: Int, season: Int, episode: Int) -> Unit,
    onOpenModules: () -> Unit,
    onPlay: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    when (val s = state) {
        DetailState.Loading -> Centered { Text(stringResource(R.string.home_loading), color = TextMuted) }
        DetailState.Error -> Centered {
            Text(stringResource(R.string.detail_error))
            Spacer(Modifier.height(16.dp))
            KButton(stringResource(R.string.action_retry), onClick = vm::load)
        }
        is DetailState.Ready -> DetailContent(vm, s.detail, onSources, onOpenModules, onPlay)
    }
}

@Composable
private fun DetailContent(
    vm: DetailViewModel,
    d: TmdbDetail,
    onSources: (String, Int, Int, Int) -> Unit,
    onOpenModules: () -> Unit,
    onPlay: () -> Unit,
) {
    val watched by vm.watched.collectAsStateWithLifecycle()
    val watching by vm.watching.collectAsStateWithLifecycle()
    val csfd by vm.csfd.collectAsStateWithLifecycle()
    val showTmdb by vm.showTmdbRating.collectAsStateWithLifecycle()
    val episodes by vm.episodes.collectAsStateWithLifecycle()
    val season by vm.season.collectAsStateWithLifecycle()
    val isMovie = vm.type == TYPE_MOVIE
    val watchlistLabel = stringResource(if (watching) R.string.watchlist_remove else R.string.watchlist_add)

    Backdrop(d.backdropUrl)

    val sources: SourcesViewModel? = if (isMovie) hiltViewModel() else null
    val found = sources?.state?.collectAsStateWithLifecycle()?.value
    // Back from the sources page returns to the episode it was opened from.
    var lastEpisode by rememberSaveable { mutableIntStateOf(0) }
    val first = rememberAutoFocus()
    LazyColumn(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Header(d, isMovie, csfd, showTmdb) }
        if (sources != null) {
            item { SourcePicker(sources, onOpenModules, onPlay) }
            item {
                val done = watchedKey(vm.type, vm.id, 0, 0) in watched
                // Normally the first source takes the focus; these buttons only when there is none to take.
                val nothing = found != null && !found.searching && !found.noModules && found.streams.isEmpty()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    KButton(
                        stringResource(if (done) R.string.detail_unmark_watched else R.string.detail_mark_watched),
                        onClick = { vm.toggleWatched(0, 0) },
                        modifier = if (nothing) Modifier.autoFocus() else Modifier,
                    )
                    KButton(watchlistLabel, onClick = { vm.toggleWatchlist(d) }, selected = watching)
                }
            }
        } else {
            item {
                KButton(watchlistLabel, onClick = { vm.toggleWatchlist(d) }, selected = watching, modifier = if (lastEpisode == 0) first else Modifier)
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
                    items(d.seasons.filter { it.number >= 1 }) { s ->
                        KButton(
                            stringResource(R.string.detail_season, s.number),
                            onClick = { vm.selectSeason(s.number) },
                            selected = s.number == season,
                        )
                    }
                }
            }
            item { Text(stringResource(R.string.detail_episode_hint), color = TextMuted) }
            items(episodes, key = { it.id }) { ep ->
                EpisodeRow(
                    ep,
                    watched = watchedKey(vm.type, vm.id, season, ep.number) in watched,
                    modifier = if (ep.number == lastEpisode) first else Modifier,
                    onClick = { lastEpisode = ep.number; onSources(vm.type, vm.id, season, ep.number) },
                    onLongClick = { vm.toggleWatched(season, ep.number) },
                )
            }
        }
    }
}

@Composable
private fun Header(d: TmdbDetail, isMovie: Boolean, csfd: Int?, showTmdb: Boolean) {
    // Same shape as the info panel on the browsing screens: big title, one line of facts, description.
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(0.72f)) {
        Text(d.displayTitle, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val meta = buildList {
            d.years?.let { add(it) }
            if (d.genres.isNotEmpty()) add(d.genres.take(3).joinToString(", ") { it.name })
            add(stringResource(if (isMovie) R.string.info_movie else R.string.info_series))
            if (isMovie) d.runtime?.takeIf { it > 0 }?.let { add(stringResource(R.string.detail_runtime, it)) }
            if (showTmdb && d.voteAverage > 0) add(stringResource(R.string.home_rating, d.voteAverage))
            csfd?.let { add(stringResource(R.string.detail_csfd, it)) }
        }
        Text(meta.joinToString("  •  "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            d.overview?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home_no_overview),
            maxLines = if (isMovie) 3 else 6, overflow = TextOverflow.Ellipsis,
        )
        val cast = d.credits.cast.take(6).joinToString(", ") { it.name }
        if (cast.isNotEmpty()) Text(stringResource(R.string.detail_cast, cast), color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EpisodeRow(ep: Episode, watched: Boolean, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth(),
        shape = CardDefaults.shape(CardShape),
        scale = CardDefaults.scale(focusedScale = 1.02f),
        border = CardDefaults.border(focusedBorder = FocusBorder),
    ) {
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(ep.stillUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.width(160.dp).height(90.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.detail_episode_label, ep.number, ep.name.orEmpty()), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ep.overview.orEmpty(), color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                ep.airDate?.let { Text(it, color = TextMuted) }
            }
            if (watched) Text("✓", color = Accent, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(end = 16.dp))
        }
    }
}
