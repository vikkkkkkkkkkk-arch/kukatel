package sk.kukatel.tv.ui.player

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import sk.kukatel.tv.data.StremioSub
import java.util.Locale

/** One selectable audio or subtitle track. [id] is opaque and only meaningful to the engine that made it. */
data class TrackOption(val id: String, val label: String, val selected: Boolean)

/** Common face of ExoPlayer and libVLC so the player screen is written once. */
interface PlayerEngine {
    val name: String
    val isPlaying: Boolean
    val positionMs: Long
    val durationMs: Long

    var onError: () -> Unit
    var onEnded: () -> Unit
    var onTracksChanged: () -> Unit

    fun prepare(url: String, startMs: Long, subtitles: List<StremioSub>)
    fun addSubtitles(subtitles: List<StremioSub>)
    fun play()
    fun pause()
    fun seekTo(ms: Long)

    fun audioTracks(): List<TrackOption>
    fun subtitleTracks(): List<TrackOption>
    fun selectAudio(id: String)
    /** null switches subtitles off. */
    fun selectSubtitle(id: String?)
    fun technicalInfo(): String

    fun release()

    @Composable fun Surface(modifier: Modifier)
}

private fun langName(code: String?): String? =
    code?.takeIf { it.isNotBlank() && it != "und" }?.let { Locale(it).displayLanguage.takeIf { n -> n.isNotBlank() } ?: it }

@UnstableApi
class ExoEngine(context: Context, preferredAudioLang: String, preferredSubtitleLang: String) : PlayerEngine {
    private val exo = ExoPlayer.Builder(context).build().apply {
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(preferredAudioLang)
            // Empty = subtitles stay off until the user picks one.
            .apply { if (preferredSubtitleLang.isNotEmpty()) setPreferredTextLanguage(preferredSubtitleLang) }
            .build()
    }
    private var url = ""
    private var subs: List<StremioSub> = emptyList()

    override val name = "ExoPlayer"
    override val isPlaying get() = exo.isPlaying
    override val positionMs get() = exo.currentPosition
    override val durationMs get() = if (exo.duration == C.TIME_UNSET) 0L else exo.duration
    override var onError: () -> Unit = {}
    override var onEnded: () -> Unit = {}
    override var onTracksChanged: () -> Unit = {}

    init {
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = onError()
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) onEnded() }
            override fun onTracksChanged(tracks: Tracks) {
                // ExoPlayer has no DTS/TrueHD decoder: it would play video silently. Treat that as a failure
                // so the screen falls back to libVLC instead of leaving the user without sound.
                val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                if (audio.isNotEmpty() && audio.none { it.isSupported }) onError()
                val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                if (video.isNotEmpty() && video.none { it.isSupported }) onError()
                this@ExoEngine.onTracksChanged()
            }
        })
    }

    private fun item(url: String, subs: List<StremioSub>) = MediaItem.Builder()
        .setUri(url)
        .setSubtitleConfigurations(subs.filter { it.url.isNotBlank() }.map {
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(it.url))
                // shortcut: assume SRT unless the URL says WebVTT; upgrade if addons serve extensionless VTT.
                .setMimeType(if (it.url.substringBefore('?').endsWith(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                .setLanguage(it.lang)
                .setLabel(langName(it.lang)?.let { n -> "$n (ext)" } ?: "External")
                .build()
        })
        .build()

    override fun prepare(url: String, startMs: Long, subtitles: List<StremioSub>) {
        this.url = url
        subs = subtitles
        exo.setMediaItem(item(url, subs), startMs)
        exo.prepare()
        exo.playWhenReady = true
    }

    /** ExoPlayer binds subtitles to the media item, so late subtitles mean re-setting it at the same position. */
    override fun addSubtitles(subtitles: List<StremioSub>) {
        if (subtitles.isEmpty() || url.isEmpty()) return
        subs = subs + subtitles
        val pos = exo.currentPosition
        val playing = exo.playWhenReady
        exo.setMediaItem(item(url, subs), pos)
        exo.prepare()
        exo.playWhenReady = playing
    }

    override fun play() { exo.play() }
    override fun pause() { exo.pause() }
    override fun seekTo(ms: Long) { exo.seekTo(ms) }

    private fun tracks(type: Int): List<TrackOption> {
        var n = 0
        return exo.currentTracks.groups.withIndex().filter { it.value.type == type }.flatMap { (gi, g) ->
            (0 until g.length).filter { g.isTrackSupported(it) }.map { ti ->
                val f = g.getTrackFormat(ti)
                n++
                val label = listOfNotNull(
                    f.label ?: langName(f.language),
                    if (type == C.TRACK_TYPE_AUDIO) f.sampleMimeType?.substringAfter('/')?.uppercase() else null,
                    if (type == C.TRACK_TYPE_AUDIO && f.channelCount > 0) "${f.channelCount}ch" else null,
                ).joinToString(" · ").ifEmpty { "#$n" }
                TrackOption("$gi:$ti", label, g.isTrackSelected(ti))
            }
        }
    }

    override fun audioTracks() = tracks(C.TRACK_TYPE_AUDIO)
    override fun subtitleTracks() = tracks(C.TRACK_TYPE_TEXT)

    private fun select(type: Int, id: String) {
        val (gi, ti) = id.split(':').map { it.toInt() }
        val group = exo.currentTracks.groups[gi]
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, ti))
            .build()
    }

    override fun selectAudio(id: String) = select(C.TRACK_TYPE_AUDIO, id)

    override fun selectSubtitle(id: String?) {
        if (id == null) {
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        } else select(C.TRACK_TYPE_TEXT, id)
    }

    override fun technicalInfo(): String {
        val v = exo.videoFormat
        val a = exo.audioFormat
        return listOfNotNull(
            v?.let { "${it.width}×${it.height} ${it.sampleMimeType?.substringAfter('/')?.uppercase().orEmpty()}".trim() },
            a?.let { "${it.sampleMimeType?.substringAfter('/')?.uppercase().orEmpty()} ${it.channelCount}ch".trim() },
        ).joinToString(" · ")
    }

    override fun release() = exo.release()

    @Composable
    override fun Surface(modifier: Modifier) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exo
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    // Focus stays with the Compose overlay so the D-pad handler receives every key.
                    isFocusable = false
                    isFocusableInTouchMode = false
                }
            },
        )
    }
}

class VlcEngine(context: Context) : PlayerEngine {
    private val lib = LibVLC(context.applicationContext, arrayListOf("--no-drop-late-frames", "--no-skip-frames"))
    private val mp = MediaPlayer(lib)

    override val name = "libVLC"
    override val isPlaying get() = mp.isPlaying
    override val positionMs get() = mp.time.coerceAtLeast(0)
    override val durationMs get() = mp.length.coerceAtLeast(0)
    override var onError: () -> Unit = {}
    override var onEnded: () -> Unit = {}
    override var onTracksChanged: () -> Unit = {}

    init {
        mp.setEventListener { e ->
            when (e.type) {
                MediaPlayer.Event.EncounteredError -> onError()
                MediaPlayer.Event.EndReached -> onEnded()
                MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESSelected -> onTracksChanged()
            }
        }
    }

    override fun prepare(url: String, startMs: Long, subtitles: List<StremioSub>) {
        val media = Media(lib, Uri.parse(url)).apply {
            setHWDecoderEnabled(true, false)
            if (startMs > 0) addOption(":start-time=${startMs / 1000.0}")
        }
        mp.media = media
        media.release()
        mp.play()
        addSubtitles(subtitles)
    }

    override fun addSubtitles(subtitles: List<StremioSub>) {
        subtitles.filter { it.url.isNotBlank() }.forEach { mp.addSlave(IMedia.Slave.Type.Subtitle, Uri.parse(it.url), false) }
    }

    override fun play() { mp.play() }
    override fun pause() { mp.pause() }
    override fun seekTo(ms: Long) { mp.time = ms }

    override fun audioTracks(): List<TrackOption> =
        mp.audioTracks.orEmpty().filter { it.id >= 0 }.map { TrackOption(it.id.toString(), it.name, it.id == mp.audioTrack) }

    override fun subtitleTracks(): List<TrackOption> =
        mp.spuTracks.orEmpty().filter { it.id >= 0 }.map { TrackOption(it.id.toString(), it.name, it.id == mp.spuTrack) }

    override fun selectAudio(id: String) { mp.audioTrack = id.toInt() }
    override fun selectSubtitle(id: String?) { mp.spuTrack = id?.toInt() ?: -1 }

    override fun technicalInfo(): String {
        val v = mp.currentVideoTrack
        return if (v != null) "${v.width}×${v.height}" else ""
    }

    override fun release() {
        mp.setEventListener(null)
        mp.stop()
        mp.detachViews()
        mp.release()
        lib.release()
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                VLCVideoLayout(ctx).also {
                    it.isFocusable = false
                    it.isFocusableInTouchMode = false
                    mp.attachViews(it, null, false, false)
                }
            },
        )
    }
}
