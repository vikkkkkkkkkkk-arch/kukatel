@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import sk.kukatel.tv.R
import sk.kukatel.tv.data.TYPE_MOVIE
import sk.kukatel.tv.data.TitleActions
import sk.kukatel.tv.data.TmdbItem
import sk.kukatel.tv.ui.theme.CardShape
import sk.kukatel.tv.ui.theme.SurfaceDark

/** The rows whose posters have a long-press menu. */
enum class Shelf { Continue, Saved }

enum class TitleAction { Watched, Reset, Remove }

suspend fun TitleActions.run(action: TitleAction, shelf: Shelf, item: TmdbItem) {
    val type = item.mediaType ?: return
    when (action) {
        TitleAction.Watched -> markWatched(type, item.id)
        TitleAction.Reset -> reset(type, item.id)
        TitleAction.Remove -> if (shelf == Shelf.Continue) removeFromContinue(type, item.id) else removeFromWatchlist(type, item.id)
    }
}

@Composable
fun TitleMenu(item: TmdbItem, shelf: Shelf, onPick: (TitleAction) -> Unit, onDismiss: () -> Unit) {
    // A saved series has no particular episode to mark.
    val actions = if (shelf == Shelf.Continue || item.mediaType == TYPE_MOVIE) TitleAction.entries else listOf(TitleAction.Remove)
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(420.dp).background(SurfaceDark, CardShape).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.displayTitle, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            actions.forEachIndexed { i, a ->
                val label = when (a) {
                    TitleAction.Watched -> R.string.detail_mark_watched
                    TitleAction.Reset -> R.string.menu_reset
                    TitleAction.Remove -> R.string.menu_remove
                }
                KButton(
                    stringResource(label),
                    onClick = { onPick(a); onDismiss() },
                    modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.autoFocus() else Modifier),
                )
            }
        }
    }
}
