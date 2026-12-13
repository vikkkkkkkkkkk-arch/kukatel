@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import kotlinx.coroutines.launch
import sk.kukatel.tv.R
import sk.kukatel.tv.data.CalendarEntry
import sk.kukatel.tv.data.TmdbItem
import sk.kukatel.tv.data.WatchlistRepository
import sk.kukatel.tv.ui.Centered
import sk.kukatel.tv.ui.rememberAutoFocus
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.CardShape
import sk.kukatel.tv.ui.theme.FocusBorder
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

/** null = still loading. */
@HiltViewModel
class CalendarViewModel @Inject constructor(private val watchlist: WatchlistRepository) : ViewModel() {
    private val _entries = MutableStateFlow<List<CalendarEntry>?>(null)
    val entries: StateFlow<List<CalendarEntry>?> = _entries

    init { viewModelScope.launch { _entries.value = watchlist.upcoming() } }
}

@Composable
fun CalendarScreen(vm: CalendarViewModel = hiltViewModel(), onOpen: (TmdbItem) -> Unit) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.calendar_title), style = MaterialTheme.typography.headlineLarge)
        val list = entries
        when {
            list == null -> Centered { Text(stringResource(R.string.home_loading), color = TextMuted) }
            list.isEmpty() -> Text(stringResource(R.string.calendar_empty), color = TextMuted)
            else -> {
              val first = rememberAutoFocus()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(list) { i, e ->
                        Card(
                            onClick = { onOpen(TmdbItem(id = e.item.tmdbId, mediaType = e.item.type, title = e.item.title)) },
                            modifier = Modifier.fillMaxWidth().then(if (i == 0) first else Modifier),
                            shape = CardDefaults.shape(CardShape),
                            scale = CardDefaults.scale(focusedScale = 1.02f),
                            border = CardDefaults.border(focusedBorder = FocusBorder),
                        ) {
                            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(e.date, color = Accent, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(140.dp))
                                Text(e.item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(e.label ?: stringResource(R.string.calendar_release), color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
