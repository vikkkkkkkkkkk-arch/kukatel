@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import sk.kukatel.tv.ui.theme.CardShape
import sk.kukatel.tv.ui.theme.SurfaceDark

/** A dropdown for the D-pad: a button showing "[label]: current"; OK opens a list, OK on an entry picks it. */
@Composable
fun <T> ChoiceButton(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second.orEmpty()
    KButton("$label: $current", onClick = { open = true }, modifier = modifier)
    if (open) {
        val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
        val state = rememberLazyListState(index)
        val focus = remember { FocusRequester() }
        // Focus must wait until the selected row is composed (the list may start scrolled).
        LaunchedEffect(Unit) { focus.requestFocus() }
        Dialog(onDismissRequest = { open = false }) {
            androidx.compose.foundation.layout.Column(
                Modifier.width(420.dp).heightIn(max = 480.dp).background(SurfaceDark, CardShape).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(options) { i, (value, text) ->
                        KButton(
                            text,
                            onClick = { onSelect(value); open = false },
                            selected = value == selected,
                            modifier = Modifier.fillMaxWidth().then(if (i == index) Modifier.focusRequester(focus) else Modifier),
                        )
                    }
                }
            }
        }
    }
}
