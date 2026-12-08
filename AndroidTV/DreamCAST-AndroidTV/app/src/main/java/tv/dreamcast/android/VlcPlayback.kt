package tv.dreamcast.android

import android.content.Context
import android.net.Uri
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

internal enum class PlaybackEngine(val label: Int, val usesVlc: Boolean = false) {
    ExoPlayer(R.string.player_engine_exoplayer),
    Vlc(R.string.player_engine_vlc, usesVlc = true);

    companion object {
        fun fromName(name: String?): PlaybackEngine =
            if (name == "VlcSoftware") Vlc else entries.firstOrNull { it.name == name } ?: ExoPlayer
    }
}

internal class VlcPlayback(private val context: Context) {
    private var library: LibVLC? = null
    private var player: MediaPlayer? = null
    private var layout: VLCVideoLayout? = null
    private var muted = false

    fun setMuted(value: Boolean) {
        muted = value
        player?.setVolume(if (value) 0 else 100)
    }
    private var fit = VideoFit.Fit
    private var resumeAt = 0L
    private var pendingStart = false
    private var channel: Channel? = null

    var state = R.string.player_diagnostics_idle
        private set
    var bufferingPercent: Float? = null
        private set
    val position: Long get() = player?.time?.coerceAtLeast(0) ?: 0
    val isPlaying: Boolean get() = player?.isPlaying == true

    fun play(channel: Channel, position: Long, settings: TvSettings) {
        stop()
        this.channel = channel
        state = R.string.player_diagnostics_buffering
        resumeAt = position
        try {
            val engine = library ?: LibVLC(context).also { library = it }
            val nativePlayer = MediaPlayer(engine).also { player = it }
            if (muted) nativePlayer.setVolume(0)
            layout?.let { nativePlayer.attachViews(it, null, false, true) }
            applyVideoFit()
            val media = Media(engine, Uri.parse(channel.url))
            try {
                media.setHWDecoderEnabled(settings.videoDecoding == VideoDecoding.Hardware, false)
                val cachingMs = when (settings.bufferSize) {
                    PlayerBufferSize.None -> 250
                    PlayerBufferSize.Small -> 750
                    PlayerBufferSize.Medium -> 1_500
                    PlayerBufferSize.Large -> 3_000
                    PlayerBufferSize.VeryLarge -> 6_000
                }
                media.addOption(":network-caching=$cachingMs")
                settings.audioLanguage.takeIf { it.isNotBlank() }?.let { media.addOption(":audio-language=$it") }
                if (!settings.subtitles) media.addOption(":no-spu")
                nativePlayer.media = media
            } finally {
                media.release()
            }
            nativePlayer.setEventListener { event ->
                if (player === nativePlayer) handleEvent(nativePlayer, event)
            }
            pendingStart = true
            startWhenAttached()
        } catch (_: RuntimeException) {
            stop()
            state = R.string.player_diagnostics_error
        } catch (_: LinkageError) {
            stop()
            state = R.string.player_diagnostics_error
        }
    }

    private fun handleEvent(nativePlayer: MediaPlayer, event: MediaPlayer.Event) {
        when (event.type) {
            MediaPlayer.Event.Buffering -> {
                bufferingPercent = event.buffering.takeIf { it < 100f }
                state = if (event.buffering < 100f) R.string.player_diagnostics_buffering
                    else if (nativePlayer.isPlaying) R.string.player_diagnostics_playing
                    else R.string.player_diagnostics_ready
            }
            MediaPlayer.Event.Playing -> {
                bufferingPercent = null
                state = R.string.player_diagnostics_playing
                if (resumeAt > 0 && nativePlayer.isSeekable) {
                    nativePlayer.time = resumeAt
                    resumeAt = 0
                }
            }
            MediaPlayer.Event.EndReached -> state = R.string.player_diagnostics_ended
            MediaPlayer.Event.EncounteredError -> state = R.string.player_diagnostics_error
        }
    }

    fun attach(view: VLCVideoLayout, settings: TvSettings) {
        fit = settings.videoFit
        if (view !== layout) {
            player?.detachViews()
            layout = view
            val currentChannel = channel
            if (player != null && currentChannel != null && !pendingStart) {
                // A replaced TextureView gets a new decoder output. Carry the position for VOD.
                play(currentChannel, if (currentChannel.kind == MediaKind.Live) 0 else position, settings)
                return
            }
            player?.attachViews(view, null, false, true)
        }
        applyVideoFit()
        startWhenAttached()
    }

    private fun startWhenAttached() {
        if (pendingStart && layout != null) {
            pendingStart = false
            player?.play()
        }
    }

    fun detach(view: VLCVideoLayout) {
        if (view === layout) {
            player?.detachViews()
            layout = null
        }
    }

    private fun applyVideoFit() {
        player?.videoScale = when (fit) {
            VideoFit.Fit -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
            VideoFit.Fill -> MediaPlayer.ScaleType.SURFACE_FILL
            VideoFit.Zoom -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
        }
    }

    fun stop() {
        pendingStart = false
        channel = null
        val current = player
        player = null
        if (current != null) {
            current.setEventListener(null)
            current.detachViews()
            current.stop()
            current.release()
        }
        state = R.string.player_diagnostics_idle
        bufferingPercent = null
    }

    fun release() {
        stop()
        library?.release()
        library = null
    }
}
