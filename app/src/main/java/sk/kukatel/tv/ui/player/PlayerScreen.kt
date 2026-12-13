@file:OptIn(ExperimentalTvMaterial3Api::class, UnstableApi::class)

package sk.kukatel.tv.ui.player

import sk.kukatel.tv.ui.rememberAutoFocus
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import sk.kukatel.tv.R
import sk.kukatel.tv.data.PLAYER_VLC
import sk.kukatel.tv.data.PlayRequest
import sk.kukatel.tv.data.PlaybackPrefs
import sk.kukatel.tv.ui.Centered
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.autoFocus
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.Bg
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea

private const val SEEK_STEP_MS = 10_000L
private const val SEEK_STEP_FAST_MS = 60_000L
private const val SEEK_APPLY_DELAY_MS = 700L
private const val OVERLAY_HIDE_MS = 4_000L
private const val SAVE_EVERY_MS = 10_000L
private const val NEXT_PROMPT_MS = 20_000L

@Composable
fun PlayerScreen(vm: PlayerViewModel = hiltViewModel(), onExit: () -> Unit, onNext: () -> Unit) {
    val request = vm.request
    if (request == null) {
        LaunchedEffect(Unit) { onExit() }
        return
    }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val start by vm.startPositionMs.collectAsStateWithLifecycle()
    val s = settings
    val resumeAt = start
    if (s == null || resumeAt == null) {
        Centered { Text(stringResource(R.string.home_loading), color = TextMuted) }
        return
    }
    PlayerContent(vm, request, s.player, s.playbackPrefs(), resumeAt, onExit, onNext)
}

private enum class Menu { Tracks }

@Composable
private fun PlayerContent(
    vm: PlayerViewModel,
    request: PlayRequest,
    initialPlayer: String,
    prefs: PlaybackPrefs,
    startMs: Long,
    onExit: () -> Unit,
    onNext: () -> Unit,
) {
    val ctx = LocalContext.current
    var useVlc by remember { mutableStateOf(initialPlayer == PLAYER_VLC) }
    var resumeAt by remember { mutableLongStateOf(startMs) }
    var failed by remember { mutableStateOf(false) }
    val engine = remember(useVlc) {
        if (useVlc) VlcEngine(ctx) else ExoEngine(ctx, prefs.audioLang, prefs.subtitleLang)
    }
    DisposableEffect(engine) { onDispose { engine.release() } }

    val next by vm.next.collectAsStateWithLifecycle()
    val moduleSubs by vm.moduleSubtitles.collectAsStateWithLifecycle()
    val episodeName by vm.episodeName.collectAsStateWithLifecycle()

    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    var overlay by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<Menu?>(null) }
    var showInfo by remember { mutableStateOf(false) }
    var tracksVersion by remember { mutableIntStateOf(0) }

    val latestNext by rememberUpdatedState(next)
    val latestPos by rememberUpdatedState(pos)
    val latestDur by rememberUpdatedState(dur)

    // (Re)start playback whenever the engine changes. A libVLC fallback resumes where ExoPlayer failed.
    LaunchedEffect(engine) {
        engine.onError = {
            if (!useVlc) {
                if (engine.positionMs > 0) resumeAt = engine.positionMs
                useVlc = true
            } else failed = true
        }
        engine.onEnded = {
            vm.saveProgress(engine.durationMs, engine.durationMs, final = true)
            if (latestNext != null) { vm.startNext(); onNext() } else onExit()
        }
        engine.onTracksChanged = { tracksVersion++ }
        engine.prepare(request.stream.url, resumeAt, request.stream.subtitles)
    }
    LaunchedEffect(engine, moduleSubs) { engine.addSubtitles(moduleSubs) }

    // Poll the position; both engines are plain objects with no flows.
    LaunchedEffect(engine) {
        var sinceSave = 0L
        while (true) {
            pos = engine.positionMs
            dur = engine.durationMs
            playing = engine.isPlaying
            delay(400)
            sinceSave += 400
            if (sinceSave >= SAVE_EVERY_MS) { sinceSave = 0; vm.saveProgress(pos, dur, final = false) }
        }
    }

    // Overlay shows on any key and hides after a pause, but stays while paused.
    LaunchedEffect(interaction) {
        overlay = true
        delay(OVERLAY_HIDE_MS)
        overlay = false
    }

    // Apply the seek once the user stopped pressing, so holding the key scrubs without hammering the decoder.
    LaunchedEffect(pendingSeek) {
        val target = pendingSeek ?: return@LaunchedEffect
        delay(SEEK_APPLY_DELAY_MS)
        engine.seekTo(target)
        pendingSeek = null
    }

    // Pause and save when the app goes to the background; save when leaving the screen.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, engine) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) { engine.pause(); vm.saveProgress(engine.positionMs, engine.durationMs, final = true) }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) { onDispose { vm.saveProgress(latestPos, latestDur, final = true) } }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(menu) { if (menu == null) focus.requestFocus() }
    BackHandler { if (menu != null) menu = null else onExit() }

    val remaining = if (dur > 0) dur - pos else Long.MAX_VALUE
    val showNext = next != null && remaining <= NEXT_PROMPT_MS

    fun seekBy(delta: Long) {
        val base = pendingSeek ?: pos
        pendingSeek = (base + delta).coerceIn(0, if (dur > 0) dur else Long.MAX_VALUE)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (menu != null) return@onPreviewKeyEvent false // the track menu handles its own D-pad
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent e.key in HANDLED_KEYS
                interaction++
                val step = if (e.nativeKeyEvent.repeatCount > 5) SEEK_STEP_FAST_MS else SEEK_STEP_MS
                when (e.key) {
                    Key.DirectionLeft, Key.MediaRewind -> seekBy(-step)
                    Key.DirectionRight, Key.MediaFastForward -> seekBy(step)
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (showNext) { vm.saveProgress(pos, dur, final = true); vm.startNext(); onNext() }
                        else if (playing) engine.pause() else engine.play()
                    }
                    Key.MediaPlayPause -> if (playing) engine.pause() else engine.play()
                    Key.MediaPlay -> engine.play()
                    Key.MediaPause -> engine.pause()
                    Key.DirectionUp -> showInfo = !showInfo
                    Key.DirectionDown -> menu = Menu.Tracks
                    else -> return@onPreviewKeyEvent false
                }
                true
            },
    ) {
        engine.Surface(Modifier.fillMaxSize())

        if (failed) {
            Centered { Text(stringResource(R.string.player_error), style = MaterialTheme.typography.headlineMedium, color = Accent) }
        }

        if (overlay || !playing || pendingSeek != null || menu != null) {
            Controls(request, episodeName, pendingSeek ?: pos, dur, playing, seeking = pendingSeek != null)
        }
        if (showInfo) InfoPanel(request, engine)
        if (showNext) NextBanner(next!!.season, next!!.episode, next!!.name, (remaining / 1000).toInt())
        if (menu != null) TracksMenu(engine, tracksVersion, onChanged = { tracksVersion++ })
    }
}

private val HANDLED_KEYS = setOf(
    Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.DirectionCenter, Key.Enter,
    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.MediaRewind, Key.MediaFastForward,
)

@Composable
private fun Controls(request: PlayRequest, episodeName: String?, pos: Long, dur: Long, playing: Boolean, seeking: Boolean) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Bg.copy(alpha = 0.9f)))) {
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().safeArea(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val heading = if (request.season > 0) {
                "${request.title} · S${request.season}E${request.episode}" + (episodeName?.let { " · $it" } ?: "")
            } else request.title
            Text(heading, style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(if (playing) "▶" else "❚❚", color = Accent)
                Text(fmt(pos), color = if (seeking) Accent else Color.White)
                Box(Modifier.weight(1f).height(6.dp).background(Color(0x55FFFFFF))) {
                    val f = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(Accent))
                }
                Text(fmt(dur), color = TextMuted)
            }
            Text(stringResource(R.string.player_hint), color = TextMuted, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun InfoPanel(request: PlayRequest, engine: PlayerEngine) {
    val t = request.stream.tags
    Column(
        Modifier.padding(48.dp).background(Color(0xCC000000)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.player_info_player, engine.name))
        Text(stringResource(R.string.player_info_source, request.stream.moduleName))
        Text(request.stream.title.lineSequence().firstOrNull().orEmpty(), color = TextMuted, maxLines = 2)
        val tags = listOfNotNull(t.quality?.let { "${it}p" }, t.codec).plus(t.hdr).plus(t.audio).joinToString("  ")
        if (tags.isNotEmpty()) Text(tags)
        engine.technicalInfo().takeIf { it.isNotEmpty() }?.let { Text(it, color = TextMuted) }
    }
}

@Composable
private fun NextBanner(season: Int, episode: Int, name: String?, seconds: Int) {
    Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.BottomEnd) {
        Column(
            Modifier.background(Color(0xDD000000)).padding(16.dp).padding(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.player_next_title, season, episode, name.orEmpty()), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.player_next_countdown, seconds), color = Accent)
        }
    }
}

@Composable
private fun TracksMenu(engine: PlayerEngine, version: Int, onChanged: () -> Unit) {
    // version is only a recomposition trigger: tracks change asynchronously inside the engines.
    val audio = remember(version) { engine.audioTracks() }
    val subs = remember(version) { engine.subtitleTracks() }
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f))
        val first = rememberAutoFocus()
        LazyColumn(
            Modifier.width(520.dp).fillMaxHeight().background(Color(0xE6000000)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Text(stringResource(R.string.player_audio), style = MaterialTheme.typography.titleMedium) }
            if (audio.isEmpty()) item { Text(stringResource(R.string.player_no_tracks), color = TextMuted) }
            itemsIndexed(audio) { i, t ->
                KButton(t.label, onClick = { engine.selectAudio(t.id); onChanged() }, selected = t.selected,
                    modifier = Modifier.fillMaxWidth().then(if (i == 0) first else Modifier))
            }
            item { Text(stringResource(R.string.player_subtitles), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp)) }
            item {
                KButton(stringResource(R.string.player_off), onClick = { engine.selectSubtitle(null); onChanged() },
                    selected = subs.none { it.selected }, modifier = Modifier.fillMaxWidth())
            }
            items(subs) { t ->
                KButton(t.label, onClick = { engine.selectSubtitle(t.id); onChanged() }, selected = t.selected, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private fun fmt(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
