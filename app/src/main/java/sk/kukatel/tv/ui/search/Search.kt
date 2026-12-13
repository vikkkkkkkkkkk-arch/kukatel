@file:OptIn(ExperimentalTvMaterial3Api::class, FlowPreview::class, ExperimentalCoroutinesApi::class)

package sk.kukatel.tv.ui.search

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import sk.kukatel.tv.ui.Shelves
import kotlinx.coroutines.flow.map
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.data.ItemInfo
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import java.util.Calendar
import sk.kukatel.tv.ui.ChoiceButton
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
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

/** A genre as shown to the user; movie and series genres have different TMDB ids (e.g. "Action" vs "Action & Adventure"). */
data class GenreChoice(val name: String, val movieId: Int?, val tvId: Int?)

enum class SearchType { All, Movies, Series }

data class SearchFilter(val query: String = "", val type: SearchType = SearchType.All, val genre: GenreChoice? = null, val year: Int? = null, val browse: Boolean = false) {
    /** Discover ([browse]) always lists something; Search only once there is a title or a filter. */
    val active: Boolean get() = browse || query.isNotBlank() || genre != null || year != null
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val api: TmdbApi,
    private val modules: ModuleRepository,
    private val itemInfo: ItemInfo,
    settings: SettingsStore,
) : ViewModel() {
    val showRating = settings.settings.map { it.showTmdbRating }
    suspend fun info(item: TmdbItem) = itemInfo.get(item)

    val filter = MutableStateFlow(SearchFilter())

    val genres: StateFlow<List<GenreChoice>> = flow {
        val lang = tmdbLang()
        val m = runCatching { api.movieGenres(lang).genres }.getOrDefault(emptyList())
        val t = runCatching { api.tvGenres(lang).genres }.getOrDefault(emptyList())
        emit((m.map { it.name } + t.map { it.name }).distinct().sorted().map { n ->
            GenreChoice(n, m.firstOrNull { it.name == n }?.id, t.firstOrNull { it.name == n }?.id)
        })
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** Results split by kind; the order inside each list is TMDB's relevance/popularity. */
    val results: StateFlow<Pair<List<TmdbItem>, List<TmdbItem>>> = filter
        .debounce(400)
        .distinctUntilChanged()
        .mapLatest { f -> if (!f.active) emptyList<TmdbItem>() to emptyList() else load(f) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList<TmdbItem>() to emptyList())

    private suspend fun load(f: SearchFilter): Pair<List<TmdbItem>, List<TmdbItem>> = coroutineScope {
        val lang = tmdbLang()
        val q = f.query.trim()
        val g = f.genre
        val movies = async {
            if (f.type == SearchType.Series || (g != null && g.movieId == null)) emptyList() else runCatching {
                if (q.isEmpty()) api.discoverMovies(lang, g?.movieId, f.year).results
                else api.searchMovies(q, lang, f.year).results.filter { g == null || g.movieId in it.genreIds }
            }.getOrDefault(emptyList()).map { it.copy(mediaType = TYPE_MOVIE) }
        }
        val series = async {
            if (f.type == SearchType.Movies || (g != null && g.tvId == null)) emptyList() else runCatching {
                if (q.isEmpty()) api.discoverTv(lang, g?.tvId, f.year).results
                else api.searchTv(q, lang, f.year).results.filter { g == null || g.tvId in it.genreIds }
            }.getOrDefault(emptyList()).map { it.copy(mediaType = TYPE_TV) }
        }
        // Modules know neither genre nor year, so they only take part in a plain title search.
        val fromModules = async { if (q.isEmpty() || g != null || f.year != null) emptyList() else modules.search(q) }
        val m = movies.await()
        val t = series.await()
        // Cheap de-duplication: a module hit with the same title as a TMDB hit is the same title.
        val seen = (m + t).map { it.displayTitle.lowercase() }.toSet()
        val extra = fromModules.await().filter { it.displayTitle.lowercase() !in seen }
        val wantMovies = f.type != SearchType.Series
        val wantSeries = f.type != SearchType.Movies
        (m + extra.filter { wantMovies && it.mediaType == TYPE_MOVIE }) to (t + extra.filter { wantSeries && it.mediaType == TYPE_TV })
    }

    fun open(item: TmdbItem, go: (TmdbItem) -> Unit) {
        viewModelScope.launch { modules.resolve(item)?.let(go) }
    }
}

/** Search and, with [discover], the Discover tab: the same filters without a title field, popular titles by default. */
@Composable
fun SearchScreen(vm: SearchViewModel = hiltViewModel(), discover: Boolean = false, onOpen: (TmdbItem) -> Unit) {
    LaunchedEffect(discover) { vm.filter.update { it.copy(browse = discover) } }
    val f by vm.filter.collectAsStateWithLifecycle()
    val (movies, series) = vm.results.collectAsStateWithLifecycle().value
    val genres by vm.genres.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val voiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    }
    // Many TV boxes ship no speech recogniser; the mic button only appears when one exists.
    val voiceAvailable = remember { ctx.packageManager.resolveActivity(voiceIntent, 0) != null }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { t -> vm.filter.update { it.copy(query = t) } }
        }
    }
    val any = stringResource(R.string.search_any)
    val thisYear = remember { Calendar.getInstance().get(Calendar.YEAR) + 1 }

    val showRating by vm.showRating.collectAsStateWithLifecycle(true)
    val moviesTitle = stringResource(R.string.search_movies)
    val seriesTitle = stringResource(R.string.search_series)
    val rows = remember(movies, series) { listOf(moviesTitle to movies, seriesTitle to series).filter { it.second.isNotEmpty() } }
    // After Back from a title the focus returns to its poster instead of the title field.
    var onPoster by rememberSaveable { mutableStateOf(false) }
    val focusField = remember { !onPoster }

    Column(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!discover) {
                KTextField(f.query, stringResource(R.string.search_hint), onChange = { t -> vm.filter.update { it.copy(query = t) } }, modifier = Modifier.weight(1f), focusOnStart = focusField, keyboardOnOk = true)
                if (voiceAvailable) KButton(stringResource(R.string.search_voice), onClick = { voice.launch(voiceIntent) })
            }
            val types = listOf(SearchType.All to R.string.search_all, SearchType.Movies to R.string.search_movies, SearchType.Series to R.string.search_series)
            ChoiceButton(
                stringResource(R.string.search_type), types.map { it.first to stringResource(it.second) }, f.type,
                { t -> vm.filter.update { it.copy(type = t) } },
            )
            ChoiceButton(
                stringResource(R.string.search_genre),
                listOf<Pair<GenreChoice?, String>>(null to any) + genres.map { it to it.name }, f.genre,
                { g -> vm.filter.update { it.copy(genre = g) } },
            )
            ChoiceButton(
                stringResource(R.string.search_year),
                listOf<Pair<Int?, String>>(null to any) + (thisYear downTo 1900).map { it to it.toString() }, f.year,
                { y -> vm.filter.update { it.copy(year = y) } },
            )
        }
        if (f.active && !discover && rows.isEmpty()) {
            Text(stringResource(R.string.search_empty), color = TextMuted)
        }
        Shelves(
            rows, showRating, vm::info, onOpen = { vm.open(it, onOpen) },
            modifier = Modifier.padding(top = 4.dp), infoHeight = 140.dp, focusFirst = discover || !focusField, onFocused = { onPoster = true },
        )
    }
}
