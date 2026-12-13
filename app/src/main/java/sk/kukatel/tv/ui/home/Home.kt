@file:OptIn(ExperimentalTvMaterial3Api::class, ExperimentalCoroutinesApi::class)

package sk.kukatel.tv.ui.home

import sk.kukatel.tv.ui.UpdateDialog
import sk.kukatel.tv.data.TitleActions
import sk.kukatel.tv.ui.Shelf
import sk.kukatel.tv.ui.TitleAction
import sk.kukatel.tv.ui.TitleMenu
import sk.kukatel.tv.ui.run
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import sk.kukatel.tv.data.UpdateChecker
import sk.kukatel.tv.data.UpdateResult
import sk.kukatel.tv.ui.Shelves
import sk.kukatel.tv.data.Info
import sk.kukatel.tv.data.ItemInfo
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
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
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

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
    private val info: ItemInfo,
    private val actions: TitleActions,
    updates: UpdateChecker,
    @ApplicationContext context: Context,
) : ViewModel() {
    /** Newer version on GitHub, checked once when the app starts (unless switched off in Settings). */
    val update: StateFlow<UpdateResult.Available?> = flow {
        if (!updates.configured || !settings.settings.first().checkUpdates) return@flow
        val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        (updates.check(current) as? UpdateResult.Available)?.let { emit(it) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    suspend fun info(item: TmdbItem) = info.get(item)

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

    /** "Later" holds until the app is started again. */
    var asked by mutableStateOf(false)

    fun load() { retry.value++ }

    fun act(action: TitleAction, shelf: Shelf, item: TmdbItem) {
        viewModelScope.launch { actions.run(action, shelf, item) }
    }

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
fun HomeScreen(vm: HomeViewModel = hiltViewModel(), onOpen: (TmdbItem) -> Unit, onUpdate: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val showRating by vm.showRating.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    when (val s = state) {
        HomeState.Loading -> Centered { Text(stringResource(R.string.home_loading), color = TextMuted) }
        HomeState.Error -> Centered {
            Text(stringResource(R.string.home_error))
            Spacer(Modifier.height(16.dp))
            KButton(stringResource(R.string.action_retry), onClick = vm::load)
        }
        is HomeState.Ready -> Column(Modifier.fillMaxSize().safeArea()) {
            update?.let { u ->
                KButton(stringResource(R.string.update_available, u.version), onClick = onUpdate)
                if (u.apkUrl != null && !vm.asked) UpdateDialog(u.version, u.apkUrl, onDismiss = { vm.asked = true })
            }
            val rows = s.rows.map { (it.title ?: stringResource(checkNotNull(it.titleRes))) to it.items }
            var menu by remember { mutableStateOf<Pair<Shelf, TmdbItem>?>(null) }
            Shelves(
                rows, showRating, vm::info, onOpen = { vm.open(it, onOpen) }, infoHeight = if (update == null) 196.dp else 150.dp,
                onLongClick = { r, item ->
                    when (s.rows[r].titleRes) {
                        R.string.home_row_continue -> menu = Shelf.Continue to item
                        R.string.home_row_watchlist -> menu = Shelf.Saved to item
                    }
                },
            )
            menu?.let { (shelf, item) -> TitleMenu(item, shelf, onPick = { vm.act(it, shelf, item) }, onDismiss = { menu = null }) }
        }
    }
}
