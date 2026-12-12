@file:OptIn(ExperimentalTvMaterial3Api::class, FlowPreview::class, ExperimentalCoroutinesApi::class)

package sk.kukatel.tv.ui.search

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sk.kukatel.tv.R
import sk.kukatel.tv.data.ModuleRepository
import sk.kukatel.tv.data.TYPE_MOVIE
import sk.kukatel.tv.data.TYPE_TV
import sk.kukatel.tv.data.TmdbApi
import sk.kukatel.tv.data.TmdbItem
import sk.kukatel.tv.data.tmdbLang
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.KTextField
import sk.kukatel.tv.ui.PosterCard
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val api: TmdbApi,
    private val modules: ModuleRepository,
) : ViewModel() {
    val query = MutableStateFlow("")

    val results: StateFlow<List<TmdbItem>> = query
        .debounce(400)
        .distinctUntilChanged()
        .mapLatest { q ->
            if (q.isBlank()) emptyList() else coroutineScope {
                val tmdb = async {
                    runCatching { api.search(q.trim(), tmdbLang()).results }.getOrDefault(emptyList())
                        .filter { it.mediaType == TYPE_MOVIE || it.mediaType == TYPE_TV }
                }
                val fromModules = async { modules.search(q.trim()) }
                val base = tmdb.await()
                // Cheap de-duplication: a module hit with the same title as a TMDB hit is the same title.
                val seen = base.map { it.displayTitle.lowercase() }.toSet()
                base + fromModules.await().filter { it.displayTitle.lowercase() !in seen }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun open(item: TmdbItem, go: (TmdbItem) -> Unit) {
        viewModelScope.launch { modules.resolve(item)?.let(go) }
    }
}

@Composable
fun SearchScreen(vm: SearchViewModel = hiltViewModel(), onOpen: (TmdbItem) -> Unit) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val voiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    }
    // Many TV boxes ship no speech recogniser; the mic button only appears when one exists.
    val voiceAvailable = remember { ctx.packageManager.resolveActivity(voiceIntent, 0) != null }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.query.value = it }
        }
    }

    Column(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.search_title), style = MaterialTheme.typography.headlineLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            KTextField(query, stringResource(R.string.search_hint), onChange = { vm.query.value = it }, modifier = Modifier.weight(1f), focusOnStart = true)
            if (voiceAvailable) KButton(stringResource(R.string.search_voice), onClick = { voice.launch(voiceIntent) })
        }
        if (query.isNotBlank() && results.isEmpty()) {
            Text(stringResource(R.string.search_empty), color = TextMuted)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(130.dp),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Module hits share id -1, so the IMDb id is part of the key.
            items(results, key = { "${it.mediaType}:${it.id}:${it.imdbId}" }) {
                PosterCard(it, onClick = { vm.open(it, onOpen) })
            }
        }
    }
}
