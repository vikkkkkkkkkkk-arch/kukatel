@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import sk.kukatel.tv.data.Info
import sk.kukatel.tv.data.TmdbItem

/**
 * The layout shared by the browsing screens: information about the focused title on top, rows of posters below.
 * [focusFirst] moves the focus to the first poster once rows exist.
 */
@Composable
fun Shelves(
    rows: List<Pair<String, List<TmdbItem>>>,
    showRating: Boolean,
    load: suspend (TmdbItem) -> Info?,
    onOpen: (TmdbItem) -> Unit,
    modifier: Modifier = Modifier,
    infoHeight: Dp = 196.dp,
    focusFirst: Boolean = true,
    onFocused: (TmdbItem) -> Unit = {},
) {
    var picked by remember(rows) { mutableStateOf<TmdbItem?>(null) }
    val shown = picked ?: rows.firstOrNull()?.second?.firstOrNull() ?: return
    InfoPanel(shown, showRating, load, modifier.fillMaxWidth().height(infoHeight))
    val first = if (focusFirst) rememberAutoFocus() else Modifier
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(rows) { r, (title, items) ->
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 8.dp)) {
                itemsIndexed(items) { i, item ->
                    PosterCard(
                        item,
                        onClick = { onOpen(item) },
                        onFocus = { picked = item; onFocused(item) },
                        modifier = if (r == 0 && i == 0) first else Modifier,
                    )
                }
            }
        }
    }
}
