package tv.dreamcast.android

import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalMovies
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.ui.AspectRatioFrameLayout
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.ExoPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.GeneralSecurityException
import java.util.concurrent.TimeUnit


class MainActivity : ComponentActivity() {
    private var remoteActivity by mutableIntStateOf(0)
    private var windowFocused by mutableStateOf(false)
    private val centerShortcut = RemoteCenterShortcut { super.dispatchKeyEvent(it) }
    private var moveMultiViewInset: (KeyEvent) -> Boolean = { false }
    private var openMiniGuide: () -> Boolean = { false }
    private var channelInfoShortcut: (Boolean) -> Boolean = { false }
    private var playbackDiagnosticsShortcut: (Boolean) -> Boolean = { false }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LaunchedEffect(Unit) {
                SportsZonePreferences(applicationContext).removeLegacySportsCredential()
            }
            DreamcastApp(
                lifecycle, window, centerShortcut, onExit = ::finishAndRemoveTask,
                setMiniGuideShortcut = { openMiniGuide = it },
                setChannelInfoShortcut = { channelInfoShortcut = it },
                setDiagnosticsShortcut = { playbackDiagnosticsShortcut = it },
                setMultiViewInsetShortcut = { moveMultiViewInset = it },
                remoteActivity = { remoteActivity },
                windowFocused = { windowFocused }
            )
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        remoteActivity++
        if (moveMultiViewInset(event)) {
            if (event.action == KeyEvent.ACTION_DOWN) centerShortcut.reset()
            return true
        }
        if ((event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || event.keyCode == KeyEvent.KEYCODE_BUTTON_A) &&
            channelInfoShortcut(event.action == KeyEvent.ACTION_UP && !event.isCanceled)
        ) return true
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && event.action == KeyEvent.ACTION_UP &&
            !event.isCanceled && openMiniGuide()
        ) return true
        if ((event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_INFO) &&
            playbackDiagnosticsShortcut(event.action == KeyEvent.ACTION_UP && !event.isCanceled)
        ) return true
        return centerShortcut.dispatch(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        windowFocused = hasFocus
        if (!hasFocus) centerShortcut.reset()
    }
}

private fun isPlaylistStorageFailure(failure: Exception): Boolean =
    failure is IOException || failure is GeneralSecurityException ||
        failure is IllegalArgumentException || failure is java.security.ProviderException

@Composable
private fun DreamcastApp(
    lifecycle: Lifecycle,
    window: Window,
    centerShortcut: RemoteCenterShortcut,
    onExit: () -> Unit,
    setMiniGuideShortcut: (() -> Boolean) -> Unit,
    setChannelInfoShortcut: ((Boolean) -> Boolean) -> Unit,
    setDiagnosticsShortcut: ((Boolean) -> Boolean) -> Unit,
    setMultiViewInsetShortcut: ((KeyEvent) -> Boolean) -> Unit,
    remoteActivity: () -> Int,
    windowFocused: () -> Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalogState = rememberSaveableStateHolder()
    val clockPreferences = remember(context) { ClockPreferences(context.applicationContext) }
    val clockSettings by clockPreferences.settings.collectAsState(initial = ClockSettings())
    val settingsPreferences = remember(context) { TvSettingsPreferences(context.applicationContext) }
    val tvSettings by settingsPreferences.settings.collectAsState(initial = TvSettings())
    val appearance = remember(context) { AppearancePreferences(context.applicationContext) }
    val visualSettings by appearance.appearance.collectAsState(initial = TvAppearance())
    val loadControl = remember(context) { PlaybackBufferControl(tvSettings.bufferSize) }
    androidx.compose.runtime.SideEffect { loadControl.bufferSize = tvSettings.bufferSize }
    val softwareVideo = remember { AtomicBoolean(tvSettings.videoDecoding == VideoDecoding.Software) }
    val renderers = remember(context, softwareVideo) {
        DefaultRenderersFactory(context).setMediaCodecSelector { mimeType, secure, tunneling ->
            val codecs = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
            if (softwareVideo.get() && MimeTypes.isVideo(mimeType)) codecs.filter { it.softwareOnly } else codecs
        }
    }
    val player = remember(context, loadControl, renderers) {
        ExoPlayer.Builder(context, renderers).setLoadControl(loadControl).build()
    }
    val vlc = remember(context) { VlcPlayback(context.applicationContext) }
    DisposableEffect(vlc) { onDispose { vlc.release() } }
    var engine by remember { mutableStateOf(tvSettings.playbackEngine) }
    val lastVideoFrame = remember(player) { AtomicLong() }
    DisposableEffect(player) {
        val frames = VideoFrameMetadataListener { _, _, _, _ -> lastVideoFrame.set(SystemClock.elapsedRealtime()) }
        player.setVideoFrameMetadataListener(frames)
        onDispose { player.release() }
    }
    var tab by rememberSaveable { mutableStateOf("Live TV") }
    var startupTabApplied by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tvSettings.hiddenTabs, tab) {
        if (tvSettings.hiddenTabs.any { it.tab == tab }) {
            tab = StartupPage.entries.first { it !in tvSettings.hiddenTabs }.tab
        }
    }
    LaunchedEffect(player, tvSettings.audioLanguage, tvSettings.subtitles) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(tvSettings.audioLanguage.ifBlank { null })
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !tvSettings.subtitles)
            .build()
    }
    val playlistPreferences = remember(context) { PlaylistPreferences(context.applicationContext) }
    val providerDirectory = remember(context) { XtreamProviders(context.applicationContext) }
    var playlistSetupOpen by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(true) }
    var playlistReadFailed by remember { mutableStateOf(false) }
    var playlistReadAttempt by remember { mutableIntStateOf(0) }
    var startupPlaylistReady by remember { mutableStateOf(false) }
    var pendingLiveId by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadedPlaylist by remember { mutableStateOf<PlaylistSource?>(null) }
    var nextRefreshAt by remember { mutableStateOf(0L) }
    var status by remember { mutableStateOf(context.getString(R.string.playlist_add_prompt)) }
    var catalog by remember { mutableStateOf(emptyList<Channel>()) }
    var guideUrl by remember { mutableStateOf<URL?>(null) }
    var programmes by remember { mutableStateOf(emptyMap<String, List<Programme>>()) }
    var guideVersion by remember { mutableStateOf(0) }
    val availableMedia = remember(catalog) { catalog.groupBy { it.kind } }
    val allLiveChannels = availableMedia[MediaKind.Live].orEmpty()
    val playlistContentId = remember(loadedPlaylist?.address) { loadedPlaylist?.address?.let(::playbackId) }
    val guideContentFlow = remember(playlistContentId) {
        playlistContentId?.let(settingsPreferences::guideContent) ?: flowOf(GuideContentSettings())
    }
    val guideContent by guideContentFlow.collectAsState(initial = GuideContentSettings())
    val favoriteFlow = remember(loadedPlaylist?.address) {
        loadedPlaylist?.address?.let(playlistPreferences::favorites) ?: flowOf(emptySet())
    }
    val favoriteIds by favoriteFlow.collectAsState(initial = emptySet())
    val filteredLiveChannels by produceState(allLiveChannels, allLiveChannels, guideContent) {
        value = withContext(Dispatchers.Default) { applyGuideContent(allLiveChannels, guideContent) }
    }
    val channels = if (guideContent == GuideContentSettings()) allLiveChannels else filteredLiveChannels
    val searchableCatalog = remember(catalog, guideContent, channels) {
        if (guideContent == GuideContentSettings()) catalog else channels + catalog.filter { it.kind != MediaKind.Live }
    }
    val untitled = stringResource(R.string.catalog_untitled)
    val defaultGroup = stringResource(R.string.catalog_all_channels)
    var group by remember { mutableStateOf("All Channels") }
    LaunchedEffect(guideContent, group) {
        if (group in guideContent.hiddenGroups) group = defaultGroup
    }
    var highlighted by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<Channel?>(null) }
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var lastLiveChannel by remember { mutableStateOf<Channel?>(null) }
    var videoGeneration by remember { mutableIntStateOf(0) }
    val autoResume by rememberUpdatedState(tvSettings.autoResume)
    var recentlyWatched by remember { mutableStateOf(emptyList<String>()) }
    var fullScreen by remember { mutableStateOf(false) }
    var channelActions by remember { mutableStateOf<Channel?>(null) }
    var focusedGuideChannel by remember { mutableStateOf<Channel?>(null) }
    var multiViewSeed by remember { mutableStateOf<Channel?>(null) }
    var multiViewExtras by remember { mutableStateOf(emptyList<Channel>()) }
    var multiViewAudioPane by remember { mutableIntStateOf(0) }
    var multiViewLayout by rememberSaveable { mutableStateOf(MultiViewLayout.Two) }
    var multiViewCorner by rememberSaveable { mutableStateOf(MultiViewCorner.TopRight) }
    var multiViewOrder by remember { mutableStateOf((0..3).toList()) }
    val multiViewCount = minOf(multiViewExtras.size + 1, multiViewLayout.slots)
    val multiViewFirstPane = multiViewOrder.first { it < multiViewCount }
    var multiViewExpanded by remember { mutableStateOf(false) }
    var showMiniGuide by remember { mutableStateOf(false) }
    var showPlaybackDiagnostics by remember { mutableStateOf(false) }
    var showExitConfirmation by remember { mutableStateOf(false) }
    val swapMultiView = {
        val count = minOf(multiViewExtras.size + 1, multiViewLayout.slots)
        val visible = multiViewOrder.filter { it < count }
        val rotated = visible.drop(1) + visible.first()
        multiViewOrder = rotated + multiViewOrder.filter { it >= count }
        multiViewAudioPane = rotated.first()
    }
    DisposableEffect(centerShortcut) {
        centerShortcut.available = {
            playing != null && (!fullScreen || multiViewExtras.isNotEmpty()) && multiViewSeed == null
        }
        centerShortcut.holdAction = {
            val channel = focusedGuideChannel
            if (channel != null && tab == "Live TV" && !fullScreen && !playlistSetupOpen &&
                !showExitConfirmation && channelActions == null && multiViewSeed == null && multiViewExtras.isEmpty()
            ) {
                { if (focusedGuideChannel?.url == channel.url) channelActions = channel }
            } else null
        }
        centerShortcut.openFullScreen = open@{
            if (multiViewExtras.isNotEmpty()) {
                if (multiViewExpanded) {
                    swapMultiView()
                } else {
                    val count = minOf(multiViewExtras.size + 1, multiViewLayout.slots)
                    multiViewAudioPane = multiViewOrder.first { it < count }
                    multiViewExpanded = true
                }
                return@open
            }
            playlistSetupOpen = false
            channelActions = null
            multiViewSeed = null
            showExitConfirmation = false
            fullScreen = true
        }
        onDispose {
            centerShortcut.available = { false }
            centerShortcut.holdAction = { null }
            centerShortcut.openFullScreen = {}
            centerShortcut.reset()
        }
    }
    val doubleBackWindow = 500L
    var lastBackAt by remember { mutableStateOf<Long?>(null) }
    var pendingMinimize by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) {
        setMultiViewInsetShortcut { event ->
            if (multiViewExpanded && multiViewExtras.isNotEmpty() && multiViewLayout == MultiViewLayout.PictureInPicture) {
                val nextCorner = multiViewCorner.move(event.keyCode)
                if (nextCorner != null && event.action == KeyEvent.ACTION_DOWN) multiViewCorner = nextCorner
                nextCorner != null
            } else {
                false
            }
        }
        setMiniGuideShortcut {
            if (!fullScreen || multiViewExtras.isNotEmpty() || showMiniGuide || showExitConfirmation || multiViewSeed != null) {
                false
            } else {
                pendingMinimize?.cancel()
                pendingMinimize = null
                lastBackAt = null
                showPlaybackDiagnostics = false
                showMiniGuide = true
                true
            }
        }
        setChannelInfoShortcut { open ->
            if (!fullScreen || multiViewExtras.isNotEmpty() || playing?.kind != MediaKind.Live || showPlaybackDiagnostics ||
                showMiniGuide || showExitConfirmation || multiViewSeed != null
            ) {
                false
            } else {
                if (open) {
                    pendingMinimize?.cancel()
                    pendingMinimize = null
                    lastBackAt = null
                    showPlaybackDiagnostics = true
                }
                true
            }
        }
        setDiagnosticsShortcut { toggle ->
            if (!fullScreen || multiViewExtras.isNotEmpty() || playing == null || showMiniGuide || showExitConfirmation || multiViewSeed != null) {
                false
            } else {
                if (toggle) {
                    pendingMinimize?.cancel()
                    pendingMinimize = null
                    lastBackAt = null
                    showPlaybackDiagnostics = !showPlaybackDiagnostics
                }
                true
            }
        }
        onDispose {
            setMultiViewInsetShortcut { false }
            setMiniGuideShortcut { false }
            setChannelInfoShortcut { false }
            setDiagnosticsShortcut { false }
        }
    }
    val handleBack: (() -> Unit) -> Unit = { navigateBack ->
        val now = SystemClock.elapsedRealtime()
        val previous = lastBackAt
        if (previous != null && now - previous <= doubleBackWindow) {
            pendingMinimize?.cancel()
            pendingMinimize = null
            lastBackAt = null
            if (tvSettings.confirmExit) showExitConfirmation = true else onExit()
        } else {
            lastBackAt = now
            navigateBack()
        }
    }
    BackHandler {
        if (showExitConfirmation) showExitConfirmation = false
        else if (multiViewExtras.isNotEmpty()) {
            lastBackAt = null
            multiViewExpanded = !multiViewExpanded
        } else handleBack {
            if (showMiniGuide) {
                showMiniGuide = false
            } else if (showPlaybackDiagnostics) {
                showPlaybackDiagnostics = false
            } else if (fullScreen) {
                // Keep the video surface in place while a second Back press can still arrive.
                pendingMinimize?.cancel()
                pendingMinimize = scope.launch {
                    delay(doubleBackWindow)
                    fullScreen = false
                    pendingMinimize = null
                }
            }
        }
    }

    fun recordLivePlayback(id: String?) {
        pendingLiveId = null
        val address = loadedPlaylist?.address ?: return
        scope.launch {
            try {
                playlistPreferences.recordPlayback(address, id)
            } catch (_: IOException) {
                status = context.getString(R.string.playlist_save_failed)
            }
        }
    }

    fun stopPlayback() {
        if (engine.usesVlc) {
            vlc.stop()
        } else {
            player.stop()
            player.clearMediaItems()
        }
    }

    fun playbackPosition(): Long =
        if (engine.usesVlc) vlc.position else player.currentPosition

    fun startPlayback(channel: Channel, position: Long = 0) {
        if (!foreground) return
        lastVideoFrame.set(0)
        if (engine.usesVlc) {
            vlc.play(channel, position, tvSettings)
            return
        }
        player.stop()
        player.setMediaItem(channel.mediaItem(), if (position > 0) position else C.TIME_UNSET)
        player.prepare()
        player.play()
    }

    fun tune(channel: Channel, record: Boolean = true) {
        if (playing?.url == channel.url) return
        if (channel.kind == MediaKind.Live) lastLiveChannel = channel
        if (!foreground) return
        startPlayback(channel)
        playing = channel
        val live = channel.kind == MediaKind.Live
        if (live) {
            recentlyWatched = (listOf(channel.url) + recentlyWatched.filterNot { it == channel.url }).take(50)
        }
        if (record && live) recordLivePlayback(playbackId(channel.url))
    }

    fun restartPlayback() {
        val channel = playing ?: return
        val position = if (channel.kind == MediaKind.Live) 0 else playbackPosition()
        videoGeneration++
        startPlayback(channel, position)
    }

    LaunchedEffect(tvSettings.playbackEngine, tvSettings.videoDecoding) {
        val useSoftware = tvSettings.videoDecoding == VideoDecoding.Software
        val decodingChanged = softwareVideo.getAndSet(useSoftware) != useSoftware
        if (engine != tvSettings.playbackEngine || decodingChanged) {
            val channel = playing
            val position = if (channel?.kind == MediaKind.Live) 0 else playbackPosition()
            stopPlayback()
            engine = tvSettings.playbackEngine
            if (foreground && channel != null) startPlayback(channel, position)
        }
    }

    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    foreground = true
                    if (autoResume && playing == null) {
                        lastLiveChannel?.let { tune(it, record = false) }
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    // Leaving for Home stops the stream while the Activity stays in its task.
                    foreground = false
                    multiViewExtras = emptyList()
                    multiViewExpanded = false
                    channelActions = null
                    multiViewSeed = null
                    stopPlayback()
                    playing = null
                    pendingMinimize?.cancel()
                    pendingMinimize = null
                    lastBackAt = null
                    showMiniGuide = false
                    showPlaybackDiagnostics = false
                    fullScreen = false
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(player, engine, playing?.url, foreground, tvSettings.autoReconnect) {
        if (!foreground || !tvSettings.autoReconnect || playing?.kind != MediaKind.Live) return@LaunchedEffect
        var position = playbackPosition()
        var lastProgress = SystemClock.elapsedRealtime()
        var stableSince = lastProgress
        var retries = 0
        while (isActive) {
            delay(2_000)
            val now = SystemClock.elapsedRealtime()
            val nextPosition = playbackPosition()
            val usingVlc = engine.usesVlc
            val frame = lastVideoFrame.get()
            val progressing = nextPosition != position && if (usingVlc) {
                vlc.isPlaying
            } else {
                player.isPlaying &&
                    (!player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) || (frame > 0 && now - frame < 12_000))
            }
            position = nextPosition
            if (!usingVlc && !player.playWhenReady && player.playerError == null) {
                lastProgress = now
                stableSince = now
            } else if (progressing) {
                lastProgress = now
                if (now - stableSince >= 30_000) retries = 0
            } else {
                stableSince = now
                val failed = if (usingVlc) {
                    vlc.state == R.string.player_diagnostics_error || vlc.state == R.string.player_diagnostics_ended
                } else {
                    player.playerError != null || player.playbackState == Player.STATE_ENDED
                }
                val timeout = if (failed) 4_000L else 16_000L
                if (retries < 3 && now - lastProgress >= timeout) {
                    retries++
                    lastProgress = now
                    restartPlayback()
                }
            }
        }
    }

    fun applyCatalog(entries: List<Channel>, advertisedGuide: URL?, preserveSelection: Boolean) {
        if (!preserveSelection || advertisedGuide?.toExternalForm() != guideUrl?.toExternalForm()) programmes = emptyMap()
        catalog = entries
        guideUrl = advertisedGuide

        if (!preserveSelection || entries.none { it.kind == MediaKind.Live && it.url == highlighted }) highlighted = null
        if (!preserveSelection ||
            (group != favoritesGroup && entries.none { it.kind == MediaKind.Live && it.group == group })
        ) group = defaultGroup
    }

    suspend fun resumeSavedLive(entries: List<Channel>) {
        val id = pendingLiveId ?: return
        val match = withContext(Dispatchers.Default) {
            entries.firstOrNull { it.kind == MediaKind.Live && playbackId(it.url) == id }
        }
        if (match != null && pendingLiveId == id && playing == null) {
            pendingLiveId = null
            group = match.group
            highlighted = match.url
            tune(match, record = false)
        }
    }

    suspend fun loadPlaylist(source: PlaylistSource, refresh: Boolean, save: Boolean = false) {
        if (loading) return
        loading = true
        if (!refresh) status = context.getString(R.string.playlist_loading)
        try {
            val address = providerDirectory.address(source)
            val (entries, snapshot) = withContext(Dispatchers.IO) {
                val url = URL(address)
                if (url.protocol !in setOf("http", "https")) throw IOException()
                val connection = url.openConnection() as HttpURLConnection
                try {
                    connection.useCaches = false
                    connection.connectTimeout = 12_000
                    connection.readTimeout = 18_000
                    connection.inputStream.bufferedReader().use { reader ->
                        parseAndCompressPlaylist(reader.lineSequence(), defaultGroup, untitled) { advertisedGuide ->
                            (advertisedGuide ?: xtreamGuideAddress(address))?.let { path ->
                                try {
                                    URL(connection.url, path).toExternalForm()
                                } catch (_: IOException) {
                                    null
                                }
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }
            }
            if (entries.isEmpty()) throw IOException()
            if (save) {
                try {
                    playlistPreferences.save(source)
                } catch (failure: Exception) {
                    if (!isPlaylistStorageFailure(failure)) throw failure
                    android.util.Log.w(
                        "DreamcastStartup",
                        "Playlist save failed: ${failure.javaClass.simpleName} (${failure.cause?.javaClass?.simpleName})"
                    )
                    status = context.getString(R.string.playlist_save_failed)
                    return
                }
            }
            applyCatalog(entries, snapshot.guideAddress?.let(::URL), preserveSelection = refresh)
            if (save && loadedPlaylist?.address != source.address) {
                stopPlayback()
                playing = null
                recentlyWatched = emptyList()
                pendingLiveId = null
                lastLiveChannel = null
            }
            loadedPlaylist = source
            nextRefreshAt = SystemClock.elapsedRealtime() + TimeUnit.HOURS.toMillis(6)
            status = context.resources.getQuantityString(R.plurals.playlist_loaded, entries.size, entries.size)
            if (save) playlistSetupOpen = false
            try {
                playlistPreferences.matchAppleFavorites(source, entries)
            } catch (_: IOException) {
                // The pending favorite IDs can be matched on the next refresh.
            }
            if (!restoring) resumeSavedLive(entries)
            try {
                playlistPreferences.saveCatalog(source, snapshot)
            } catch (failure: Exception) {
                if (!isPlaylistStorageFailure(failure)) throw failure
            }
        } catch (_: IOException) {
            if (refresh) nextRefreshAt = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(15)
            status = context.getString(if (refresh) R.string.playlist_refresh_failed else R.string.playlist_load_failed)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(startupPlaylistReady, loadedPlaylist?.address, guideUrl?.toExternalForm(), guideVersion, tvSettings.guideRefresh) {
        if (!startupPlaylistReady) return@LaunchedEffect
        val source = guideUrl
        if (source == null) return@LaunchedEffect
        val playlist = loadedPlaylist ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                val ids = catalog.asSequence().filter { it.kind == MediaKind.Live }.mapNotNull { it.guideId }.toSet()
                var guideAvailable = false
                try {
                    val startedAt = SystemClock.elapsedRealtime()
                    val freshGuide = withContext(Dispatchers.IO) { readProgrammeGuide(source, ids) }
                    guideAvailable = freshGuide.isNotEmpty()
                    android.util.Log.d(
                        "DreamcastStartup",
                        "Guide loaded for ${freshGuide.size} channels in ${SystemClock.elapsedRealtime() - startedAt} ms"
                    )
                    if (guideAvailable) {
                        programmes = freshGuide
                        playlistPreferences.saveGuide(playlist, source.toExternalForm(), freshGuide)
                    }
                } catch (failure: IOException) {
                    android.util.Log.d("DreamcastStartup", "Guide update failed: ${failure.javaClass.simpleName}")
                } catch (_: org.xmlpull.v1.XmlPullParserException) {
                    android.util.Log.d("DreamcastStartup", "Guide provider returned invalid XML")
                }
                val interval = tvSettings.guideRefresh.hours
                if (interval == 0L) break
                delay(if (guideAvailable) TimeUnit.HOURS.toMillis(interval) else TimeUnit.MINUTES.toMillis(5))
            } while (isActive)
        }
    }

    LaunchedEffect(settingsPreferences) {
        settingsPreferences.restoredPlaylists.collect { source ->
            snapshotFlow { loading }.first { !it }
            if (loadedPlaylist == null) tab = settingsPreferences.settings.first().startup.tab
            val changed = loadedPlaylist?.address != source.address
            if (changed) {
                stopPlayback()
                playing = null
                recentlyWatched = emptyList()
                pendingLiveId = null
                lastLiveChannel = null
                applyCatalog(emptyList(), null, preserveSelection = false)
            }
            loadedPlaylist = source
            playlistSetupOpen = false
            loadPlaylist(source, refresh = !changed)
        }
    }

    LaunchedEffect(playlistPreferences, playlistReadAttempt) {
        val startedAt = SystemClock.elapsedRealtime()
        val startup = settingsPreferences.settings.first()
        if (!startupTabApplied) {
            tab = startup.startup.tab
            startupTabApplied = true
        }
        val saved = try {
            playlistPreferences.read()
        } catch (failure: Exception) {
            if (!isPlaylistStorageFailure(failure)) throw failure
            android.util.Log.w("DreamcastStartup", "Saved playlist read failed: ${failure.javaClass.simpleName}")
            playlistReadFailed = true
            restoring = false
            return@LaunchedEffect
        }
        if (saved == null) {
            startupPlaylistReady = true
            restoring = false
            return@LaunchedEffect
        }

        // Restore the local channel list and listings before showing the first guide frame.
        pendingLiveId = saved.lastLiveId.takeIf { startup.autoResume }
        nextRefreshAt = Long.MAX_VALUE
        loadedPlaylist = saved.source
        status = context.getString(R.string.playlist_startup_loading)
        loading = true
        val cached = try {
            playlistPreferences.readCatalog(saved.source, defaultGroup, untitled)
        } catch (failure: Exception) {
            if (!isPlaylistStorageFailure(failure)) throw failure
            null
        }
        if (cached != null) {
            val (entries, guideAddress) = cached
            if (entries.isNotEmpty()) {
                val guide = try { guideAddress?.let(::URL) } catch (_: IOException) { null }
                val savedGuide = if (guide == null) emptyMap() else {
                    val listings = playlistPreferences.readGuide(saved.source, guide.toExternalForm())
                    withContext(Dispatchers.Default) {
                        val ids = entries.asSequence()
                            .filter { it.kind == MediaKind.Live }
                            .mapNotNull { it.guideId }
                            .toSet()
                        listings.filterKeys { it in ids }
                    }
                }
                applyCatalog(entries, guide, preserveSelection = false)
                programmes = savedGuide
            }
        }
        restoring = false
        android.util.Log.d(
            "DreamcastStartup",
            "Local startup ready in ${SystemClock.elapsedRealtime() - startedAt} ms with guide data for ${programmes.size} channels"
        )
        resumeSavedLive(catalog)
        loading = false
        val refreshStartedAt = SystemClock.elapsedRealtime()
        loadPlaylist(saved.source, refresh = true)
        android.util.Log.d("DreamcastStartup", "Playlist refresh finished in ${SystemClock.elapsedRealtime() - refreshStartedAt} ms")
        startupPlaylistReady = true
    }

    LaunchedEffect(lifecycle, loadedPlaylist) {
        val source = loadedPlaylist ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val remaining = nextRefreshAt - SystemClock.elapsedRealtime()
                if (remaining <= 0 && !loading) loadPlaylist(source, refresh = true)
                delay((nextRefreshAt - SystemClock.elapsedRealtime()).coerceIn(1_000, TimeUnit.MINUTES.toMillis(1)))
            }
        }
    }

    val videoFit by rememberUpdatedState(tvSettings.videoFit)
    val keepScreenOn = foreground && playing != null
    DisposableEffect(window, keepScreenOn) {
        if (keepScreenOn) window.addFlags(FLAG_KEEP_SCREEN_ON)
        onDispose { if (keepScreenOn) window.clearFlags(FLAG_KEEP_SCREEN_ON) }
    }
    val movableVideo = remember(player) {
        movableContentOf<Modifier, String?, Int> { modifier, stream, generation ->
            // Recreate the player view for a new stream or an explicit restart.
            val useTexture = multiViewExtras.isNotEmpty() &&
                multiViewLayout == MultiViewLayout.PictureInPicture && multiViewOrder.first { it < 2 } != 0
            key(stream, generation, useTexture) { PlayerArea(player, videoFit, modifier, useTexture) }
        }
    }
    var vlcAnchor by remember { mutableStateOf<Pair<Any, Rect>?>(null) }
    val videoSurface: @Composable (Modifier) -> Unit = { modifier ->
        if (engine.usesVlc) {
            val anchor = remember { Any() }
            DisposableEffect(anchor) {
                onDispose { if (vlcAnchor?.first === anchor) vlcAnchor = null }
            }
            Box(modifier.onGloballyPositioned { coordinates ->
                vlcAnchor = anchor to coordinates.boundsInRoot()
            })
        } else {
            movableVideo(modifier, playing?.url, videoGeneration)
        }
    }

    CompositionLocalProvider(LocalAppBack provides handleBack, LocalRemoteCenterShortcut provides centerShortcut) {
    DreamcastTvTheme(visualSettings) {
        if (showExitConfirmation) {
            ExitConfirmation(onCancel = { showExitConfirmation = false }, onExit = onExit)
        }
        val palette = LocalTvPalette.current
        channelActions?.let { channel ->
            GuideChannelActions(
                channel = channel,
                favorite = playbackId(channel.url) in favoriteIds,
                multiViewAvailable = channels.size > 1,
                onFavorite = {
                    channelActions = null
                    loadedPlaylist?.let { source ->
                        scope.launch {
                            try {
                                playlistPreferences.toggleFavorite(source.address, playbackId(channel.url))
                            } catch (_: IOException) {
                                android.widget.Toast.makeText(context, R.string.settings_file_error, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                },
                onMultiView = {
                    channelActions = null
                    multiViewSeed = channel
                },
                onDismiss = { channelActions = null }
            )
        }
        multiViewSeed?.let { first ->
            MultiViewChannelPicker(
                first = first,
                channels = channels.filterNot { candidate -> multiViewExtras.any { it.url == candidate.url } },
                onChannel = { channel ->
                    multiViewSeed = null
                    if (foreground) {
                        if (multiViewExtras.isEmpty()) {
                            highlighted = first.url
                            tune(first)
                            multiViewAudioPane = 0
                            multiViewOrder = (0..3).toList()
                            multiViewExpanded = false
                        }
                        multiViewExtras = multiViewExtras + channel
                        if (multiViewExtras.size + 1 > multiViewLayout.slots) {
                            multiViewLayout = if (multiViewExtras.size == 2) MultiViewLayout.Three else MultiViewLayout.Four
                        }
                    }
                },
                onDismiss = { multiViewSeed = null }
            )
        }
        val preview: @Composable () -> Unit = {
            LaunchedEffect(Unit) {
                fun idleSession(): Pair<String, Int>? {
                    val channel = playing ?: return null
                    return if (foreground && windowFocused() && !fullScreen && !playlistSetupOpen &&
                        !showExitConfirmation && channelActions == null && multiViewSeed == null && multiViewExtras.isEmpty()
                    ) {
                        channel.url to remoteActivity()
                    } else null
                }

                snapshotFlow { idleSession() }.collectLatest { session ->
                    if (session != null) {
                        delay(60_000L)
                        if (session == idleSession()) fullScreen = true
                    }
                }
            }
            SharedPreview(
                playing = playing != null,
                video = videoSurface,
                onFullScreen = { fullScreen = true },
                onRestart = ::restartPlayback,
                onStop = {
                    stopPlayback()
                    playing = null
                }
            )
        }
        if (restoring) {
            Box(Modifier.fillMaxSize().tvWallpaper(palette), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Image(
                        painterResource(R.drawable.dreamcast_header_logo),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier.width(180.dp).height(90.dp)
                    )
                    CircularProgressIndicator()
                    Text(stringResource(R.string.startup_opening))
                }
            }
            return@DreamcastTvTheme
        }
        if (playlistReadFailed && loadedPlaylist == null) {
            Box(Modifier.fillMaxSize().tvWallpaper(palette), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(stringResource(R.string.playlist_restore_failed))
                    TvActionButton(onClick = {
                        playlistReadFailed = false
                        restoring = true
                        playlistReadAttempt++
                    }) { Text(stringResource(R.string.playlist_retry_saved)) }
                    TvActionButton(onClick = {
                        playlistReadFailed = false
                        startupPlaylistReady = true
                    }) { Text(stringResource(R.string.setup_add_playlist)) }
                }
            }
            return@DreamcastTvTheme
        }
        if (loadedPlaylist == null || playlistSetupOpen) {
            PlaylistSetup(
                directory = providerDirectory,
                restoring = false,
                loading = loading,
                status = status,
                backupPreferences = settingsPreferences,
                onSettingsRestored = { if (loadedPlaylist == null) tab = it.startup.tab },
                onDismiss = if (loadedPlaylist != null) ({ playlistSetupOpen = false }) else null,
                onLoad = { source -> scope.launch { loadPlaylist(source, refresh = false, save = true) } }
            )
            return@DreamcastTvTheme
        }
        val primary = playing
        val multiViewActive = foreground && primary != null && multiViewExtras.isNotEmpty()
        val primaryIsInset = multiViewActive && multiViewLayout == MultiViewLayout.PictureInPicture && multiViewFirstPane != 0
        Box(
            modifier = Modifier.fillMaxSize()
                .then(if (fullScreen || multiViewActive) Modifier.background(Color.Black) else Modifier.tvWallpaper(palette))
        ) {
            if (engine.usesVlc) {
                val bounds = vlcAnchor?.second
                val density = LocalDensity.current
                // Keep the TextureView attached while tab content is laid out or scrolled away.
                val placement = if (fullScreen && !multiViewActive) {
                    Modifier.fillMaxSize()
                } else if (bounds != null && bounds.width > 0 && bounds.height > 0) {
                    val inset = with(density) { 1.dp.toPx() }
                    Modifier.offset {
                        IntOffset((bounds.left + inset).roundToInt(), (bounds.top + inset).roundToInt())
                    }.requiredSize(
                        with(density) { (bounds.width - 2 * inset).coerceAtLeast(1f).toDp() },
                        with(density) { (bounds.height - 2 * inset).coerceAtLeast(1f).toDp() }
                    )
                } else {
                    Modifier.size(width = 160.dp, height = 90.dp).alpha(0f)
                }
                AndroidView(
                    factory = ::VLCVideoLayout,
                    update = { vlc.attach(it, tvSettings) },
                    onRelease = vlc::detach,
                    modifier = placement.zIndex(if (primaryIsInset) 2f else 1f)
                        .alpha(if (playing != null) 1f else 0f)
                )
            }
            if (multiViewActive && primary != null) {
                DisposableEffect(player, vlc) {
                    onDispose {
                        player.volume = 1f
                        vlc.setMuted(false)
                    }
                }
                androidx.compose.runtime.SideEffect {
                    player.volume = if (multiViewAudioPane == 0) 1f else 0f
                    vlc.setMuted(multiViewAudioPane != 0)
                }
                val activeChannels = listOf(primary) + multiViewExtras
                MultiViewPanel(
                    channels = activeChannels,
                    layout = multiViewLayout,
                    order = multiViewOrder.filter { it < multiViewCount },
                    audioPane = multiViewAudioPane,
                    expanded = multiViewExpanded,
                    corner = multiViewCorner,
                    canAdd = activeChannels.size < 4 && channels.any { candidate ->
                        activeChannels.none { it.url == candidate.url }
                    },
                    onCornerChanged = { multiViewCorner = it },
                    onLayoutChanged = { layout ->
                        if (layout != multiViewLayout) {
                            val count = minOf(activeChannels.size, layout.slots)
                            multiViewAudioPane = multiViewOrder.first { it < count }
                            multiViewLayout = layout
                        }
                    },
                    onSwapAndExpand = {
                        swapMultiView()
                        multiViewExpanded = true
                    },
                    modifier = Modifier.zIndex(if (primaryIsInset) 1f else 2f),
                    onAudioChanged = { multiViewAudioPane = it },
                    onPromote = { index ->
                        val main = multiViewFirstPane
                        multiViewOrder = multiViewOrder.map {
                            when (it) {
                                main -> index
                                index -> main
                                else -> it
                            }
                        }
                        multiViewAudioPane = index
                    },
                    onAdd = { multiViewSeed = primary },
                    onClose = {
                        multiViewExpanded = false
                        multiViewExtras = emptyList()
                        showPlaybackDiagnostics = false
                        showMiniGuide = false
                        lastBackAt = null
                    },
                    video = { index, placement ->
                        if (index == 0) videoSurface(placement)
                        else MultiViewSecondaryVideo(activeChannels[index], tvSettings, renderers, multiViewAudioPane == index, placement)
                    }
                )
            } else if (fullScreen) {
                if (!engine.usesVlc) videoSurface(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().zIndex(2f)) {
                    if (showPlaybackDiagnostics && !showMiniGuide) {
                        PlaybackDiagnostics(
                            player, lastVideoFrame, Modifier.align(Alignment.TopEnd).padding(24.dp),
                            vlc = vlc.takeIf { engine.usesVlc }
                        )
                        // Use the same channel picker as Live TV. Opening the
                        // picker never retunes the primary stream.
                        primary?.takeIf { it.kind == MediaKind.Live }?.let { current ->
                            val canAdd = channels.any { it.url != current.url }
                            FullScreenLiveInfoActions(
                                channel = current,
                                programme = programmes[current.guideId].orEmpty().firstOrNull {
                                    val now = java.time.Instant.now()
                                    now >= it.start && now < it.end
                                }?.title,
                                favorite = playbackId(current.url) in favoriteIds,
                                onFavorite = loadedPlaylist?.let { source ->
                                    {
                                        scope.launch {
                                            try {
                                                playlistPreferences.toggleFavorite(source.address, playbackId(current.url))
                                            } catch (_: IOException) {
                                                android.widget.Toast.makeText(context, R.string.settings_file_error, android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        Unit
                                    }
                                },
                                onGuide = {
                                    showPlaybackDiagnostics = false
                                    showMiniGuide = true
                                },
                                onRestart = ::restartPlayback,
                                multiViewAvailable = canAdd,
                                modifier = Modifier.align(Alignment.BottomCenter),
                                onMultiView = {
                                    pendingMinimize?.cancel()
                                    pendingMinimize = null
                                    lastBackAt = null
                                    showPlaybackDiagnostics = false
                                    multiViewSeed = current
                                }
                            )
                        }
                    }
                    if (showMiniGuide) {
                        FullScreenMiniGuide(
                            channels = channels,
                            programmes = programmes,
                            recentlyWatched = recentlyWatched,
                            playing = playing,
                            initialGroup = playing?.takeIf { it.kind == MediaKind.Live }?.group ?: group,
                            onTune = { channel ->
                                group = channel.group
                                highlighted = channel.url
                                tune(channel)
                                showMiniGuide = false
                            }
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(20.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.dreamcast_header_logo),
                            contentDescription = "DreamCAST TV",
                            modifier = Modifier.width(145.dp).height(55.dp).padding(start = 16.dp),
                            alignment = Alignment.CenterStart,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit
                        )
                        Row(
                            Modifier.tvSurface(palette, CircleShape).padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                        listOf(
                            "Live TV" to Icons.Default.LiveTv,
                            "SportsZone" to Icons.Default.EmojiEvents,
                            "Movies" to Icons.Default.LocalMovies,
                            "Series" to Icons.Default.Layers,
                            "Search" to Icons.Default.Search,
                            "Settings" to Icons.Default.Settings
                        ).filterNot { (item, _) -> tvSettings.hiddenTabs.any { it.tab == item } }
                            .forEach { (item, icon) ->
                                TvNavigationItem(
                                    onClick = { tab = item },
                                    selected = tab == item,
                                    shape = CircleShape,
                                    role = Role.Tab,
                                    padding = PaddingValues(horizontal = 10.dp),
                                    arrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 4.dp).height(40.dp)
                                ) {
                                    val iconOnly = item == "Search" || item == "Settings"
                                    Icon(icon, contentDescription = if (iconOnly) item else null, modifier = Modifier.size(15.dp))
                                    if (!iconOnly) {
                                        Text(item, maxLines = 1, fontSize = 12.sp)
                                    }
                                }
                            }
                            MenuClock(clockSettings)
                        }
                    }
                    Spacer(Modifier.height(15.dp))
                    if (tab == "Live TV") {
                        if (catalog.isEmpty()) {
                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(status, Modifier.weight(1f), color = TextGrey)
                                TvActionButton(enabled = !loading, onClick = {
                                    loadedPlaylist?.let { source -> scope.launch { loadPlaylist(source, refresh = true) } }
                                }) { Text(stringResource(R.string.playlist_retry)) }
                            }
                        }
                        LiveGuidePanel(
                            channels = channels,
                            programmes = programmes,
                            recentlyWatched = recentlyWatched,
                            favoriteIds = favoriteIds,
                            onChannelActions = { channelActions = it },
                            onChannelFocus = { channel, focused ->
                                if (focused) focusedGuideChannel = channel
                                else if (focusedGuideChannel?.url == channel.url) focusedGuideChannel = null
                            },
                            selectedGroup = group,
                            selectedChannel = highlighted,
                            playingChannel = playing,
                            onGroup = { group = it },
                            onChannel = {
                                highlighted = it.url
                                tune(it)
                            },
                            preview = preview
                        )
                    } else if (tab == "Settings") {
                        DreamcastSettings(
                            settings = tvSettings,
                            preferences = settingsPreferences,
                            playlistCount = catalog.size,
                            playlistName = loadedPlaylist?.name,
                            busy = loading || restoring,
                            onPlaylistSetup = { playlistSetupOpen = true },
                            onRefresh = {
                                loadedPlaylist?.let { source ->
                                    scope.launch {
                                        loadPlaylist(source, refresh = true)
                                        guideVersion++
                                    }
                                }
                            },
                            onClearCache = {
                                val cleared = playlistPreferences.clearCatalog()
                                if (cleared) {
                                    programmes = emptyMap()
                                    clearChannelLogoCache()
                                }
                                cleared
                            },
                            preview = preview,
                            appearanceSettings = {
                                AppearanceDashboard(
                                    settings = tvSettings,
                                    channels = allLiveChannels,
                                    guideContent = guideContent,
                                    onTabVisibility = { page ->
                                        scope.launch {
                                            settingsPreferences.update { state ->
                                                val hidden = state.hiddenTabs
                                                state.copy(hiddenTabs = if (page in hidden) hidden - page else hidden + page)
                                            }
                                        }
                                    },
                                    onGuideContent = { transform ->
                                        playlistContentId?.let { id ->
                                            scope.launch { settingsPreferences.updateGuideContent(id, transform) }
                                        }
                                    }
                                ) {
                                    AppearanceSettings(
                                        appearance = visualSettings,
                                        onAccent = { scope.launch { appearance.setAccent(it) } },
                                        onDisplayMode = { scope.launch { appearance.setDisplayMode(it) } },
                                        onGlass = { scope.launch { appearance.setGlass(it) } },
                                        onTransparency = { scope.launch { appearance.setTransparency(it) } }
                                    )
                                }
                            },
                            clockSettings = {
                                MenuClockSettings(
                                    settings = clockSettings,
                                    onVisible = { scope.launch { clockPreferences.setVisible(it) } },
                                    onFormat = { scope.launch { clockPreferences.setFormat(it) } },
                                    onZone = { scope.launch { clockPreferences.setZone(it) } },
                                    onSeconds = { scope.launch { clockPreferences.setSeconds(it) } }
                                )
                            }
                        )
                    } else if (tab == "SportsZone") {
                        SportsZonePanel(
                            lifecycle, channels, programmes, playing?.url, preview,
                            onPlay = { tune(it) },
                            onHighlightsPlayback = { active ->
                                player.volume = if (active) 0f else 1f
                                vlc.setMuted(active)
                            }
                        )
                    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(
                            Modifier.weight(1f).fillMaxHeight().then(
                                if (palette.lightWallpaper) Modifier.tvSurface(palette, RoundedCornerShape(20.dp))
                                    .padding(12.dp) else Modifier
                            )
                        ) {
                            val title = when (tab) {
                                "Movies" -> R.string.catalog_movies
                                "Series" -> R.string.catalog_series
                                else -> R.string.catalog_search
                            }
                            val entries = when (tab) {
                                "Movies" -> availableMedia[MediaKind.Movie].orEmpty()
                                "Series" -> availableMedia[MediaKind.Series].orEmpty()
                                else -> searchableCatalog
                            }
                            catalogState.SaveableStateProvider(title) {
                                CatalogPanel(title, entries, playing?.url) { tune(it) }
                            }
                        }
                        Box(Modifier.width(290.dp)) { preview() }
                    }
                }
            }
        }
    }
    }
}

/** Full-screen live info controls, shared by Media3 and VLC playback. */
@Composable
private fun FullScreenLiveInfoActions(
    channel: Channel,
    programme: String?,
    favorite: Boolean,
    onFavorite: (() -> Unit)?,
    onGuide: () -> Unit,
    onRestart: () -> Unit,
    multiViewAvailable: Boolean,
    modifier: Modifier = Modifier,
    onMultiView: () -> Unit
) {
    val focus = remember(channel.url) { FocusRequester() }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp)
            .background(Color.Black.copy(alpha = .85f), shape)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChannelLogo(channel.logoUrl, Modifier.size(40.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.player_live_info), color = TextGrey, fontSize = 12.sp)
            Text(channel.name, color = Color.White, fontSize = 20.sp,
                fontWeight = FontWeight.Bold, maxLines = 1)
            programme?.let { Text(it, color = TextGrey, fontSize = 13.sp, maxLines = 1) }
        }
        TvActionButton(onClick = onGuide, modifier = Modifier.focusRequester(focus)) {
            Text(stringResource(R.string.mini_guide_schedule))
        }
        TvActionButton(onClick = onRestart) { Text(stringResource(R.string.player_restart)) }
        if (onFavorite != null) {
            TvActionButton(onClick = onFavorite) {
                Text(stringResource(if (favorite) R.string.guide_remove_favorite_action else R.string.guide_add_favorite_action))
            }
        }
        TvActionButton(
            onClick = onMultiView,
            enabled = multiViewAvailable
        ) {
            Icon(Icons.Default.Dashboard, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.multiview_title))
        }
    }
    LaunchedEffect(channel.url) { focus.requestFocus() }
}

@Composable
private fun SharedPreview(
    playing: Boolean,
    video: @Composable (Modifier) -> Unit,
    onFullScreen: () -> Unit,
    onRestart: () -> Unit,
    onStop: () -> Unit
) {
    val palette = LocalTvPalette.current
    val controlsHeight = 29.dp
    val controlsGap = 4.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val videoRatio = 16f / 9f
        val availableVideoHeight = (maxHeight - controlsHeight - controlsGap).coerceAtLeast(0.dp)
        val videoWidth = minOf(maxWidth, availableVideoHeight * videoRatio)
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End
        ) {
            Box(Modifier.size(videoWidth, videoWidth / videoRatio).background(Color.Black)) {
                video(Modifier.fillMaxSize())
                Box(Modifier.matchParentSize().border(1.dp, palette.accent.copy(alpha = .75f)))
                if (!playing) {
                    Text(
                        stringResource(R.string.catalog_select_to_play),
                        modifier = Modifier.align(Alignment.Center),
                        color = TextGrey, fontSize = 13.sp, maxLines = 1
                    )
                }
            }
            Spacer(Modifier.height(controlsGap))
            val stripShape = RoundedCornerShape(6.dp)
            Row(
                Modifier.width(videoWidth).height(controlsHeight).clip(stripShape)
                    .background(palette.raised).border(1.dp, palette.outline, stripShape),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val controls = listOf(
                    Triple(R.string.player_full_screen, Icons.Default.Fullscreen, onFullScreen),
                    Triple(R.string.player_restart, Icons.Default.Refresh, onRestart),
                    Triple(R.string.player_stop, Icons.Default.Stop, onStop)
                )
                controls.forEachIndexed { index, (label, icon, action) ->
                    if (index != 0) {
                        Spacer(Modifier.width(1.dp).height(17.dp).background(TextWhite.copy(alpha = .24f)))
                    }
                    TvNavigationItem(
                        onClick = action,
                        enabled = playing,
                        modifier = Modifier.weight(if (index == 0) 1.24f else 1f).fillMaxHeight(),
                        shape = RoundedCornerShape(3.dp),
                        padding = PaddingValues(horizontal = 3.dp),
                        arrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                    ) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp))
                        Text(stringResource(label), maxLines = 1, fontSize = 10.sp, lineHeight = 13.sp)
                    }
                }
            }
        }
    }
}

private fun Channel.mediaItem(): MediaItem {
    val builder = MediaItem.Builder().setUri(url)
    if (url.substringBefore("?").endsWith(".m3u8", ignoreCase = true)) {
        builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    }
    return builder.build()
}

@Composable
private fun MultiViewSecondaryVideo(
    channel: Channel,
    settings: TvSettings,
    renderers: DefaultRenderersFactory,
    hasAudio: Boolean,
    modifier: Modifier
) {
    val context = LocalContext.current
    if (settings.playbackEngine.usesVlc) {
        val secondary = remember(context) { VlcPlayback(context.applicationContext) }
        DisposableEffect(secondary) { onDispose { secondary.release() } }
        androidx.compose.runtime.SideEffect { secondary.setMuted(!hasAudio) }
        LaunchedEffect(secondary, channel.url, settings.videoDecoding) {
            secondary.play(channel, 0, settings)
        }
        AndroidView(
            factory = ::VLCVideoLayout,
            update = { secondary.attach(it, settings) },
            onRelease = secondary::detach,
            modifier = modifier
        )
    } else {
        val loadControl = remember { PlaybackBufferControl(settings.bufferSize) }
        val secondary = remember(context, renderers) {
            ExoPlayer.Builder(context, renderers).setLoadControl(loadControl).build()
        }
        DisposableEffect(secondary) { onDispose { secondary.release() } }
        androidx.compose.runtime.SideEffect {
            loadControl.bufferSize = settings.bufferSize
            secondary.volume = if (hasAudio) 1f else 0f
        }
        LaunchedEffect(secondary, channel.url, settings.videoDecoding) {
            secondary.setMediaItem(channel.mediaItem())
            secondary.prepare()
            secondary.play()
        }
        PlayerArea(secondary, settings.videoFit, modifier, useTexture = true)
    }
}

@Composable
private fun PlayerArea(
    player: ExoPlayer,
    videoFit: VideoFit,
    modifier: Modifier = Modifier,
    useTexture: Boolean = false
) {
    AndroidView(
        factory = { context ->
            val layout = if (useTexture) R.layout.dreamcast_multiview_video else R.layout.dreamcast_video_player
            (android.view.LayoutInflater.from(context).inflate(layout, null) as PlayerView).apply {
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                this.player = player
            }
        },
        update = { view ->
            view.player = player
            view.resizeMode = when (videoFit) {
                VideoFit.Fit -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                VideoFit.Fill -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                VideoFit.Zoom -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
        },
        onRelease = { view -> view.player = null },
        modifier = modifier
    )
}
