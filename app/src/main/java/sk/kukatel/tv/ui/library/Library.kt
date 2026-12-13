@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import sk.kukatel.tv.R
import sk.kukatel.tv.data.ItemInfo
import sk.kukatel.tv.data.ProgressDao
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.data.TmdbItem
import sk.kukatel.tv.data.WatchlistRepository
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.Shelves
import sk.kukatel.tv.ui.autoFocus
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(
    progress: ProgressDao,
    watchlist: WatchlistRepository,
    settings: SettingsStore,
    private val itemInfo: ItemInfo,
) : ViewModel() {
    val showRating = settings.settings.map { it.showTmdbRating }

    /** One entry per title; the newest episode wins, the list is already newest first. */
    val continueWatching = progress.unfinished().map { list ->
        list.distinctBy { it.type to it.tmdbId }.map {
            TmdbItem(id = it.tmdbId, title = it.title, mediaType = it.type, posterOverride = it.posterUrl, backdropOverride = it.backdropUrl)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val saved = watchlist.items.map { list ->
        list.map { TmdbItem(id = it.tmdbId, title = it.title, mediaType = it.type, posterOverride = it.posterUrl) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    suspend fun info(item: TmdbItem) = itemInfo.get(item)
}

@Composable
fun LibraryScreen(vm: LibraryViewModel = hiltViewModel(), onOpen: (TmdbItem) -> Unit, onCalendar: () -> Unit) {
    val going by vm.continueWatching.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val showRating by vm.showRating.collectAsStateWithLifecycle(true)
    val rows = listOf(stringResource(R.string.home_row_continue) to going, stringResource(R.string.home_row_watchlist) to saved)
        .filter { it.second.isNotEmpty() }
    Column(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.nav_library), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            // With nothing saved yet the button is the only thing to focus.
            KButton(stringResource(R.string.home_calendar), onClick = onCalendar, modifier = if (rows.isEmpty()) Modifier.autoFocus() else Modifier)
        }
        if (rows.isEmpty()) Text(stringResource(R.string.library_empty), color = TextMuted)
        Shelves(rows, showRating, vm::info, onOpen, infoHeight = 150.dp)
    }
}
