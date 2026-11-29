package tv.dreamcast.android

import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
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
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    private val centerShortcut = RemoteCenterShortcut { super.dispatchKeyEvent(it) }
    private var openMiniGuide: () -> Boolean = { false }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DreamcastApp(lifecycle, centerShortcut, onExit = ::finish, setMiniGuideShortcut = { openMiniGuide = it })
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && event.action == KeyEvent.ACTION_UP &&
            !event.isCanceled && openMiniGuide()
        ) return true
        return centerShortcut.dispatch(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) centerShortcut.reset()
    }
}

private fun isPlaylistStorageFailure(failure: Exception): Boolean =
    failure is IOException || failure is GeneralSecurityException ||
        failure is IllegalArgumentException || failure is java.security.ProviderException

@Composable
private fun DreamcastApp(
    lifecycle: Lifecycle,
    centerShortcut: RemoteCenterShortcut,
    onExit: () -> Unit,
    setMiniGuideShortcut: (() -> Boolean) -> Unit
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
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) { onDispose { player.release() } }
    var tab by remember { mutableStateOf("Live TV") }
    var startupTab by remember { mutableStateOf(StartupPage.Live) }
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
    var recentlyWatched by remember { mutableStateOf(emptyList<String>()) }
    var fullScreen by remember { mutableStateOf(false) }
    var showMiniGuide by remember { mutableStateOf(false) }
    DisposableEffect(centerShortcut) {
        centerShortcut.available = { playing != null && !fullScreen }
        centerShortcut.openFullScreen = {
            playlistSetupOpen = false
            fullScreen = true
        }
        onDispose {
            centerShortcut.available = { false }
            centerShortcut.openFullScreen = {}
            centerShortcut.reset()
        }
    }
    val doubleBackWindow = 500L
    var lastBackAt by remember { mutableStateOf<Long?>(null) }
    var pendingMinimize by remember { mutableStateOf<Job?>(null) }
    var showExitConfirmation by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        setMiniGuideShortcut {
            if (!fullScreen || showMiniGuide || showExitConfirmation) {
                false
            } else {
                pendingMinimize?.cancel()
                pendingMinimize = null
                lastBackAt = null
                showMiniGuide = true
                true
            }
        }
        onDispose { setMiniGuideShortcut { false } }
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
        else handleBack {
            if (showMiniGuide) {
                showMiniGuide = false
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

    fun tune(channel: Channel, record: Boolean = true) {
        if (playing?.url == channel.url) return
        val builder = MediaItem.Builder().setUri(channel.url)
        if (channel.url.substringBefore("?").endsWith(".m3u8", ignoreCase = true)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        player.setMediaItem(builder.build())
        player.prepare()
        player.play()
        playing = channel
        val live = channel.kind == MediaKind.Live
        if (live) {
            recentlyWatched = (listOf(channel.url) + recentlyWatched.filterNot { it == channel.url }).take(50)
        }
        if (record) recordLivePlayback(if (live) playbackId(channel.url) else null)
    }

    fun applyCatalog(entries: List<Channel>, advertisedGuide: URL?, preserveSelection: Boolean) {
        if (!preserveSelection || advertisedGuide?.toExternalForm() != guideUrl?.toExternalForm()) programmes = emptyMap()
        catalog = entries
        guideUrl = advertisedGuide

        if (!preserveSelection || entries.none { it.kind == MediaKind.Live && it.url == highlighted }) highlighted = null
        if (!preserveSelection || entries.none { it.kind == MediaKind.Live && it.group == group }) group = defaultGroup
    }

    suspend fun resumeSavedLive(entries: List<Channel>) {
        val id = pendingLiveId ?: return
        val match = withContext(Dispatchers.Default) {
            entries.firstOrNull { it.kind == MediaKind.Live && playbackId(it.url) == id }
        }
        if (match != null && pendingLiveId == id && playing == null) {
            pendingLiveId = null
            if (tab == startupTab.tab) tab = StartupPage.Live.tab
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
                        val text = reader.readText()
                        val guide = (m3uGuideUrl(text) ?: xtreamGuideAddress(address))?.let { path ->
                            try {
                                URL(connection.url, path)
                            } catch (_: IOException) {
                                null
                            }
                        }
                        parseM3u(text, defaultGroup, untitled) to CachedPlaylist(text, guide?.toExternalForm())
                    }
                } finally {
                    connection.disconnect()
                }
            }
            if (entries.isEmpty()) throw IOException()
            applyCatalog(entries, snapshot.guideAddress?.let(::URL), preserveSelection = refresh)
            if (save && loadedPlaylist?.address != source.address) {
                player.stop()
                player.clearMediaItems()
                playing = null
                recentlyWatched = emptyList()
                pendingLiveId = null
            }
            loadedPlaylist = source
            nextRefreshAt = SystemClock.elapsedRealtime() + TimeUnit.HOURS.toMillis(6)
            status = context.resources.getQuantityString(R.plurals.playlist_loaded, entries.size, entries.size)
            var canCache = true
            if (save) {
                try {
                    playlistPreferences.save(source)
                } catch (failure: Exception) {
                    if (!isPlaylistStorageFailure(failure)) throw failure
                    canCache = false
                    status = context.getString(R.string.playlist_save_failed)
                }
                playlistSetupOpen = false
            }
            resumeSavedLive(entries)
            if (canCache) {
                try {
                    playlistPreferences.saveCatalog(source, snapshot)
                } catch (failure: Exception) {
                    if (!isPlaylistStorageFailure(failure)) throw failure
                }
            }
        } catch (_: IOException) {
            if (refresh) nextRefreshAt = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(15)
            status = context.getString(if (refresh) R.string.playlist_refresh_failed else R.string.playlist_load_failed)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(guideUrl?.toExternalForm(), guideVersion, tvSettings.guideRefresh) {
        val source = guideUrl ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                val ids = catalog.asSequence().filter { it.kind == MediaKind.Live }.mapNotNull { it.guideId }.toSet()
                try {
                    programmes = withContext(Dispatchers.IO) { readProgrammeGuide(source, ids) }
                } catch (_: IOException) {
                    // Keep the last available schedule.
                } catch (_: org.xmlpull.v1.XmlPullParserException) {
                    // Keep the last available schedule.
                }
                val interval = tvSettings.guideRefresh.hours
                if (interval == 0L) break
                delay(TimeUnit.HOURS.toMillis(interval))
            } while (isActive)
        }
    }

    LaunchedEffect(playlistPreferences) {
        val startup = settingsPreferences.settings.first()
        startupTab = startup.startup
        tab = startupTab.tab
        val saved = try {
            playlistPreferences.read()
        } catch (failure: Exception) {
            if (!isPlaylistStorageFailure(failure)) throw failure
            status = context.getString(R.string.playlist_restore_failed)
            null
        }
        if (saved == null) {
            restoring = false
            return@LaunchedEffect
        }

        // Route from the saved configuration before waiting for the provider.
        pendingLiveId = saved.lastLiveId.takeIf { startup.autoResume && StartupPage.Live !in startup.hiddenTabs }
        nextRefreshAt = Long.MAX_VALUE
        loadedPlaylist = saved.source
        status = context.getString(R.string.playlist_startup_loading)
        loading = true
        restoring = false
        val cached = try {
            playlistPreferences.readCatalog(saved.source)
        } catch (failure: Exception) {
            if (!isPlaylistStorageFailure(failure)) throw failure
            null
        }
        if (cached != null) {
            val entries = withContext(Dispatchers.Default) { parseM3u(cached.m3u, defaultGroup, untitled) }
            if (entries.isNotEmpty()) {
                val guide = try { cached.guideAddress?.let(::URL) } catch (_: IOException) { null }
                applyCatalog(entries, guide, preserveSelection = false)
                resumeSavedLive(entries)
            }
        }
        loading = false
        loadPlaylist(saved.source, refresh = true)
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

    val videoSurface = remember(player) {
        movableContentOf<Modifier> { modifier -> PlayerArea(player, modifier) }
    }

    CompositionLocalProvider(LocalAppBack provides handleBack) {
    DreamcastTvTheme(visualSettings) {
        if (showExitConfirmation) {
            ExitConfirmation(onCancel = { showExitConfirmation = false }, onExit = onExit)
        }
        val palette = LocalTvPalette.current
        val preview: @Composable () -> Unit = {
            SharedPreview(
                playing = playing != null,
                video = videoSurface,
                onFullScreen = { fullScreen = true },
                onRestart = {
                    player.seekToDefaultPosition()
                    player.prepare()
                    player.play()
                },
                onStop = {
                    player.stop()
                    player.clearMediaItems()
                    playing = null
                    recordLivePlayback(null)
                }
            )
        }
        if (restoring) {
            Box(Modifier.fillMaxSize().tvWallpaper(palette), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@DreamcastTvTheme
        }
        if (loadedPlaylist == null || playlistSetupOpen) {
            PlaylistSetup(
                directory = providerDirectory,
                restoring = false,
                loading = loading,
                status = status,
                onDismiss = if (loadedPlaylist != null) ({ playlistSetupOpen = false }) else null,
                onLoad = { source -> scope.launch { loadPlaylist(source, refresh = false, save = true) } }
            )
            return@DreamcastTvTheme
        }
        Box(
            modifier = Modifier.fillMaxSize()
                .then(if (fullScreen) Modifier.background(Color.Black) else Modifier.tvWallpaper(palette))
        ) {
            if (fullScreen) {
                videoSurface(Modifier.fillMaxSize())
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
                            selectedGroup = group,
                            selectedChannel = highlighted,
                            playingChannel = playing,
                            onGroup = { group = it },
                            onChannel = {
                                if (highlighted == it.url) tune(it) else highlighted = it.url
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
                            playing = playing != null,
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
                            video = videoSurface,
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
                    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(
                            Modifier.weight(1f).fillMaxHeight().then(
                                if (palette.lightWallpaper) Modifier.tvSurface(palette, RoundedCornerShape(20.dp))
                                    .padding(12.dp) else Modifier
                            )
                        ) {
                            if (tab == "SportsZone") {
                                SportsZonePanel(lifecycle, channels, playing?.url) { tune(it) }
                            } else {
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
                        }
                        Box(Modifier.width(290.dp)) { preview() }
                    }
                }
            }
        }
    }
    }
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

@Composable
private fun PlayerArea(player: ExoPlayer, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context ->
            (android.view.LayoutInflater.from(context)
                .inflate(R.layout.dreamcast_video_player, null) as PlayerView).apply {
                this.player = player
            }
        },
        update = { view -> view.player = player },
        onRelease = { view -> view.player = null },
        modifier = modifier
    )
}
