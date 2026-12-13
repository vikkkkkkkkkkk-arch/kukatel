@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import sk.kukatel.tv.R
import sk.kukatel.tv.data.Info
import sk.kukatel.tv.data.TYPE_TV
import sk.kukatel.tv.data.TmdbItem

/** Title, kind, year, rating, genres and description of the focused poster. */
@Composable
fun InfoPanel(item: TmdbItem, showRating: Boolean, load: suspend (TmdbItem) -> Info?, modifier: Modifier = Modifier) {
    var info by remember(item) { mutableStateOf<Info?>(null) }
    // The delay is cancelled while focus keeps moving, so only a resting title is looked up.
    LaunchedEffect(item) { delay(200); info = load(item) }
    val rating = info?.rating ?: item.voteAverage
    val kind = stringResource(if (item.mediaType == TYPE_TV) R.string.info_series else R.string.info_movie)
    val stars = if (showRating && rating > 0) stringResource(R.string.home_rating, rating) else null
    val meta = listOfNotNull(info?.year, info?.genres?.takeIf { it.isNotEmpty() }, kind, info?.runtime?.let { "$it min" }, stars)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val title = MaterialTheme.typography.displaySmall
        Text(item.displayTitle, style = title.copy(fontSize = title.fontSize * 0.8f, lineHeight = title.lineHeight * 0.8f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(meta.joinToString("  •  "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        // Takes what is left of the panel; the last line that fits ends with an ellipsis.
        Text(
            (info?.overview ?: item.overview)?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home_no_overview),
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
    }
}
