package sk.kukatel.tv.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sk.kukatel.tv.data.AppSettings
import sk.kukatel.tv.data.ModuleRepository
import sk.kukatel.tv.data.PlayRequest
import sk.kukatel.tv.data.PlaybackSession
import sk.kukatel.tv.data.Progress
import sk.kukatel.tv.data.ProgressDao
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.data.SourceStream
import sk.kukatel.tv.data.StreamParser
import sk.kukatel.tv.data.StremioSub
import sk.kukatel.tv.data.TYPE_TV
import sk.kukatel.tv.data.TmdbApi
import sk.kukatel.tv.data.Watched
import sk.kukatel.tv.data.WatchNext
import sk.kukatel.tv.data.WatchedDao
import sk.kukatel.tv.data.tmdbLang
import javax.inject.Inject

data class NextEpisode(val season: Int, val episode: Int, val name: String?, val stream: SourceStream)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val session: PlaybackSession,
    private val progress: ProgressDao,
    private val watched: WatchedDao,
    private val repo: ModuleRepository,
    private val api: TmdbApi,
    private val settingsStore: SettingsStore,
    private val watchNext: WatchNext,
) : ViewModel() {
    val request: PlayRequest? = session.request

    /** Null until DataStore answered. */
    val settings: StateFlow<AppSettings?> = settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _start = MutableStateFlow<Long?>(null)
    /** Resume position in ms; null while it is being read. */
    val startPositionMs: StateFlow<Long?> = _start

    private val _episodeName = MutableStateFlow<String?>(null)
    val episodeName: StateFlow<String?> = _episodeName
    private val _next = MutableStateFlow<NextEpisode?>(null)
    val next: StateFlow<NextEpisode?> = _next
    private val _subs = MutableStateFlow<List<StremioSub>>(emptyList())
    val moduleSubtitles: StateFlow<List<StremioSub>> = _subs

    // Saving must outlive this ViewModel: the last save happens while the screen is being torn down.
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        val r = request
        if (r == null) {
            _start.value = 0
        } else {
            viewModelScope.launch {
                _start.value = progress.get(r.key)?.takeIf { !it.finished }?.positionMs ?: 0
            }
            viewModelScope.launch { _subs.value = repo.subtitles(r.type, r.imdbId, r.season, r.episode) }
            if (r.type == TYPE_TV) viewModelScope.launch { resolveNext(r) }
        }
    }

    /** Finds the following episode and the best stream for it, so the countdown can start the moment the credits roll. */
    private suspend fun resolveNext(r: PlayRequest) {
        val lang = tmdbLang()
        val current = runCatching { api.season(r.tmdbId, r.season, lang).episodes }.getOrDefault(emptyList())
        _episodeName.value = current.firstOrNull { it.number == r.episode }?.name

        val inSeason = current.firstOrNull { it.number > r.episode }
        val target = if (inSeason != null) Triple(r.season, inSeason.number, inSeason.name) else {
            val nextSeason = runCatching { api.season(r.tmdbId, r.season + 1, lang).episodes }.getOrDefault(emptyList())
            nextSeason.firstOrNull()?.let { Triple(r.season + 1, it.number, it.name) }
        } ?: return
        val (season, episode, name) = target

        val found = coroutineScope {
            repo.enabled.first().map { m -> async { repo.streams(m, r.type, r.imdbId, season, episode) } }.awaitAll().flatten()
        }
        val sorted = StreamParser.sort(found, settingsStore.settings.first().playbackPrefs())
        // Prefer the module the user is already watching from: its quality/language is known to suit them.
        val best = sorted.firstOrNull { it.moduleName == r.stream.moduleName } ?: sorted.firstOrNull() ?: return
        _next.value = NextEpisode(season, episode, name, best)
    }

    fun startNext() {
        val r = request ?: return
        val n = _next.value ?: return
        session.request = r.copy(season = n.season, episode = n.episode, stream = n.stream)
    }

    /** [final] = the player is closing or stopping: also refresh the system "Play Next" entry. */
    fun saveProgress(positionMs: Long, durationMs: Long, final: Boolean) {
        val r = request ?: return
        if (positionMs <= 0) return
        val title = if (r.type == TYPE_TV) "${r.title} S${r.season}E${r.episode}" else r.title
        val p = Progress(r.key, r.type, r.tmdbId, r.season, r.episode, title, r.posterUrl, r.backdropUrl, positionMs, durationMs, System.currentTimeMillis())
        saveScope.launch {
            progress.upsert(p)
            if (p.finished) watched.add(Watched(r.key, p.updatedAt))
            if (final) if (p.finished) watchNext.remove(r.type, r.tmdbId) else watchNext.upsert(p)
        }
    }
}
