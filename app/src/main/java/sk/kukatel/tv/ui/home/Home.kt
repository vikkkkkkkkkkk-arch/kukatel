@file:OptIn(ExperimentalTvMaterial3Api::class, ExperimentalCoroutinesApi::class)

package sk.kukatel.tv.ui.home

import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import sk.kukatel.tv.R
import sk.kukatel.tv.data.ModuleRepository
import sk.kukatel.tv.data.ProgressDao
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.data.orderRows
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import sk.kukatel.tv.data.TYPE_MOVIE
import sk.kukatel.tv.data.TYPE_TV
import sk.kukatel.tv.data.TmdbApi
import sk.kukatel.tv.data.TmdbItem
import sk.kukatel.tv.data.WatchlistRepository
import sk.kukatel.tv.data.tmdbLang
import sk.kukatel.tv.ui.Centered
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.PosterCard
import sk.kukatel.tv.ui.theme.Bg
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

private const val PREVIEW_DELAY_MS = 150L

/** [type] is the media type of items in the row; null means each item carries its own (trending). */
enum class HomeRow(val path: String, val type: String?, @StringRes val title: Int) {
    Trending("trending/all/week", null, R.string.home_row_trending),
    PopularMovies("movie/popular", TYPE_MOVIE, R.string.home_row_popular_movies),
    PopularSeries("tv/popular", TYPE_TV, R.string.home_row_popular_series),
    TopRated("movie/top_rated", TYPE_MOVIE, R.string.home_row_top_rated),
    Upcoming("movie/upcoming", TYPE_MOVIE, R.string.home_row_upcoming),
}

/** A row on screen: built-in rows carry a string resource, module rows a literal title. */
data class RowData(@StringRes val titleRes: Int?, val title: String?, val items: List<TmdbItem>)

sealed interface HomeState {
    data object Loading : HomeState
    data object Error : HomeState
    data class Ready(val rows: List<RowData>) : HomeState
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val api: TmdbApi,
    private val modules: ModuleRepository,
    progress: ProgressDao,
    watchlist: WatchlistRepository,
    private val settings: SettingsStore,
) : ViewModel() {
    val showRating: StateFlow<Boolean> = settings.settings.map { it.showTmdbRating }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _state = MutableStateFlow<HomeState>(HomeState.Loading)
    val state: StateFlow<HomeState> = _state
    private val retry = MutableStateFlow(0)

    // Rows from TMDB/modules are reloaded rarely; "Continue watching" changes after every playback,
    // so it is merged in separately instead of triggering a full reload.
    private var baseRows: List<RowData>? = null
    private var continueItems: List<TmdbItem> = emptyList()
    private var watchlistItems: List<TmdbItem> = emptyList()

    init {
        viewModelScope.launch {
            watchlist.items.collect { list ->
                watchlistItems = list.map {
                    TmdbItem(id = it.tmdbId, title = it.title, mediaType = it.type, posterOverride = it.posterUrl)
                }
                publish()
            }
        }
        // Reload when the module list changes (added, disabled, reordered), the row layout changes, or on Retry.
        viewModelScope.launch {
            combine(modules.enabled, retry, settings.settings.map { it.rowOrder to it.hiddenRows }.distinctUntilChanged()) { m, r, l -> Triple(m, r, l) }
                .collectLatest { (_, _, layout) -> loadAll(layout.first, layout.second) }
        }
        viewModelScope.launch {
            progress.unfinished().collect { list ->
                // One entry per title (latest episode wins, the list is already newest first).
                continueItems = list.distinctBy { it.type to it.tmdbId }.map {
                    TmdbItem(id = it.tmdbId, title = it.title, mediaType = it.type, posterOverride = it.posterUrl, backdropOverride = it.backdropUrl)
                }
                publish()
            }
        }
    }

    private fun publish() {
        val base = baseRows ?: return
        val personal = listOfNotNull(
            continueItems.takeIf { it.isNotEmpty() }?.let { RowData(R.string.home_row_continue, null, it) },
            watchlistItems.takeIf { it.isNotEmpty() }?.let { RowData(R.string.home_row_watchlist, null, it) },
        )
        val rows = personal + base
        _state.value = if (rows.isEmpty()) HomeState.Error else HomeState.Ready(rows)
    }

    fun load() { retry.value++ }

    fun open(item: TmdbItem, go: (TmdbItem) -> Unit) {
        viewModelScope.launch { modules.resolve(item)?.let(go) }
    }

    private suspend fun loadAll(order: List<String>, hidden: Set<String>) {
        baseRows = null
        _state.value = HomeState.Loading
        val lang = tmdbLang()
        val rows = coroutineScope {
            val tmdb = orderRows(HomeRow.entries, { it.name }, order, hidden).map { row ->
                async {
                    // A failing row must not take the others down: it just comes back empty and is hidden.
                    val items = runCatching { api.list(row.path, lang).results }.getOrDefault(emptyList())
                        .map { it.copy(mediaType = it.mediaType ?: row.type) }
                        .filter { it.mediaType == TYPE_MOVIE || it.mediaType == TYPE_TV } // drops "person" in trending
                    RowData(row.title, null, items)
                }
            }
            val fromModules = async { modules.catalogRows().map { (t, items) -> RowData(null, t, items) } }
            tmdb.awaitAll() + fromModules.await()
        }.filter { it.items.isNotEmpty() }
        baseRows = rows
        publish()
    }
}

@Composable
fun HomeScreen(
    vm: HomeViewModel = hiltViewModel(),
    onOpen: (TmdbItem) -> Unit,
    onSearch: () -> Unit,
    onModules: () -> Unit,
    onCalendar: () -> Unit,
    onSettings: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val showRating by vm.showRating.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            HomeState.Loading -> Centered { Text(stringResource(R.string.home_loading), color = TextMuted) }
            HomeState.Error -> Centered {
                Text(stringResource(R.string.home_error))
                Spacer(Modifier.height(16.dp))
                KButton(stringResource(R.string.action_retry), onClick = vm::load)
            }
            is HomeState.Ready -> Catalog(s.rows, showRating, onOpen = { vm.open(it, onOpen) }, onSearch, onModules, onCalendar, onSettings)
        }
    }
}

@Composable
private fun Catalog(
    rows: List<RowData>,
    showRating: Boolean,
    onOpen: (TmdbItem) -> Unit,
    onSearch: () -> Unit,
    onModules: () -> Unit,
    onCalendar: () -> Unit,
    onSettings: () -> Unit,
) {
    var focused by remember { mutableStateOf(rows.first().items.first()) }
    // Holding the D-pad moves focus many times a second; redrawing the backdrop for each card is too heavy for
    // cheap boxes, so the preview only follows once focus has rested for a moment.
    var pending by remember { mutableStateOf(focused) }
    LaunchedEffect(pending) {
        delay(PREVIEW_DELAY_MS)
        focused = pending
    }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFocus.requestFocus() }

    // Backdrop of the focused title, faded into the page background.
    Crossfade(focused.backdropUrl, label = "backdrop") { url ->
        AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Bg.copy(alpha = 0.55f), 0.45f to Bg.copy(alpha = 0.9f), 1f to Bg)
        )
    )

    Column(Modifier.fillMaxSize().safeArea()) {
        Row(Modifier.fillMaxWidth().height(180.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Preview(focused, showRating, Modifier.weight(1f).padding(end = 24.dp))
            KButton(stringResource(R.string.home_search), onClick = onSearch)
            KButton(stringResource(R.string.home_calendar), onClick = onCalendar)
            KButton(stringResource(R.string.home_modules), onClick = onModules)
            KButton(stringResource(R.string.settings_title), onClick = onSettings)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            itemsIndexed(rows) { rowIdx, row ->
                Text(
                    row.title ?: stringResource(checkNotNull(row.titleRes)),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 8.dp)) {
                    itemsIndexed(row.items) { i, item ->
                        PosterCard(
                            item,
                            onClick = { onOpen(item) },
                            onFocus = { pending = item },
                            modifier = if (rowIdx == 0 && i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Preview(item: TmdbItem, showRating: Boolean, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        Text(item.displayTitle, style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (showRating && item.voteAverage > 0) {
            Text(stringResource(R.string.home_rating, item.voteAverage), color = Color(0xFFFFC107), modifier = Modifier.padding(vertical = 4.dp))
        }
        Text(
            item.overview?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home_no_overview),
            color = TextMuted, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
    }
}
