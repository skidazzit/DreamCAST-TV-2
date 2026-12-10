package tv.dreamcast.android

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

private val youtubeIdPattern = Regex("[A-Za-z0-9_-]{11}")

private data class HighlightVideo(val id: String, val title: String, val channel: String = "", val thumbnail: String? = null)

internal fun youtubeHighlightId(url: String): String? {
    val uri = httpPlaylistUri(url) ?: return null
    val path = uri.path.orEmpty().trim('/').split('/')
    val id = when (uri.host.lowercase()) {
        "youtu.be" -> path.singleOrNull()
        "youtube.com", "www.youtube.com", "m.youtube.com" -> when (path.firstOrNull()) {
            "watch" -> uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
            "embed", "shorts", "live" -> path.getOrNull(1)
            else -> null
        }
        else -> null
    }
    return id?.takeIf(youtubeIdPattern::matches)
}

private class YouTubeSearchUnavailable : IOException()

private suspend fun searchHighlights(query: String, key: String?): List<HighlightVideo> = withContext(Dispatchers.IO) {
    val proxy = BuildConfig.SPORTSDB_PROXY_URL
    if (key == null && proxy.isBlank()) throw YouTubeSearchUnavailable()
    val request = if (key == null) Uri.parse("$proxy/youtube/search").buildUpon()
    else Uri.parse("https://www.googleapis.com/youtube/v3/search").buildUpon()
        .appendQueryParameter("part", "snippet")
        .appendQueryParameter("type", "video")
        .appendQueryParameter("videoEmbeddable", "true")
        .appendQueryParameter("videoSyndicated", "true")
        .appendQueryParameter("maxResults", "12")
        .appendQueryParameter("fields", "items(id/videoId,snippet(title,channelTitle,thumbnails/medium/url))")
    val address = request.appendQueryParameter("q", query).build()
    val connection = URL(address.toString()).openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        if (key != null) connection.setRequestProperty("X-Goog-Api-Key", key)
        val status = connection.responseCode
        if (key == null && status in setOf(404, 503)) throw YouTubeSearchUnavailable()
        if (status != HttpURLConnection.HTTP_OK) throw IOException("YouTube search failed")
        val items = connection.inputStream.bufferedReader().use { input ->
            val text = StringBuilder()
            val buffer = CharArray(2048)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (text.length + count > 128_000) throw IOException("YouTube response too large")
                text.append(buffer, 0, count)
            }
            JSONObject(text.toString()).optJSONArray("items")
        } ?: return@withContext emptyList()
        (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optJSONObject("id")?.optString("videoId")?.takeIf(youtubeIdPattern::matches)
                ?: return@mapNotNull null
            val snippet = item.optJSONObject("snippet") ?: return@mapNotNull null
            fun decoded(value: String) = android.text.Html.fromHtml(value, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
            val thumbnail = snippet.optJSONObject("thumbnails")?.optJSONObject("medium")?.optString("url")
                ?.takeIf { it.startsWith("https://i.ytimg.com/") }
            HighlightVideo(id, decoded(snippet.optString("title")), decoded(snippet.optString("channelTitle")), thumbnail)
        }.distinctBy { it.id }
    } finally {
        connection.disconnect()
    }
}

@Composable
internal fun SportsHighlightsPanel(
    event: SportsEvent,
    date: LocalDate,
    preferences: SportsZonePreferences,
    onBack: () -> Unit,
    onPlayback: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalTvPalette.current
    val keyValue by preferences.youtubeApiKey.collectAsState(initial = null)
    val query = remember(event, date) {
        val match = if (event.homeTeam.isNotBlank() && event.awayTeam.isNotBlank()) {
            "${event.homeTeam} vs ${event.awayTeam}"
        } else event.name
        listOf(match, event.league, date.toString(), "highlights").filter(String::isNotBlank).joinToString(" ")
    }
    val linkedVideo = remember(event.videoUrl, event.name) {
        event.videoUrl?.let(::youtubeHighlightId)?.let { HighlightVideo(it, event.name) }
    }
    var sharedVideos by remember(event.id) { mutableStateOf(emptyList<HighlightVideo>()) }
    var videos by remember(query, keyValue) { mutableStateOf(emptyList<HighlightVideo>()) }
    var error by remember(query, keyValue) { mutableStateOf(false) }
    var searching by remember(query, keyValue) { mutableStateOf(true) }
    var sharedUnavailable by remember(query, keyValue) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<HighlightVideo?>(null) }
    var editKey by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val backFocus = remember { FocusRequester() }
    val currentPlayback by rememberUpdatedState(onPlayback)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) selected = null
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(event.id, event.date, query, keyValue, linkedVideo, retry) {
        searching = true
        error = false
        sharedUnavailable = false
        videos = emptyList()
        try {
            sharedVideos = try {
                SportsSchedule().highlights(event).mapNotNull { url ->
                    youtubeHighlightId(url)?.let { HighlightVideo(it, event.name) }
                }
            } catch (_: IOException) {
                emptyList()
            } catch (_: JSONException) {
                emptyList()
            }
            if (linkedVideo == null && sharedVideos.isEmpty()) {
                videos = searchHighlights(query, keyValue)
            }
        } catch (_: YouTubeSearchUnavailable) {
            sharedUnavailable = true
        } catch (_: IOException) {
            error = true
        } catch (_: JSONException) {
            error = true
        } finally {
            searching = false
        }
    }
    val back = { if (selected != null) selected = null else onBack() }
    AppBackHandler(enabled = !editKey, onBack = back)
    LaunchedEffect(selected?.id) { if (!editKey) backFocus.requestFocus() }
    if (selected != null) {
        DisposableEffect(Unit) {
            currentPlayback(true)
            onDispose { currentPlayback(false) }
        }
    }

    Column(Modifier.fillMaxSize().background(palette.midnight).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.sports_highlights_title), color = TextGrey, fontSize = 13.sp)
                Text(selected?.title ?: event.name, color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            }
            TvActionButton(onClick = back, modifier = Modifier.focusRequester(backFocus)) {
                Text(stringResource(R.string.sports_match_back))
            }
            TvActionButton(onClick = { openOnYouTube(context, query, selected?.id) }) {
                Text(stringResource(if (selected == null) R.string.sports_highlights_search_youtube else R.string.sports_highlights_open))
            }
        }
        val video = selected
        if (video != null) {
            key(video.id) { YouTubeHighlightPlayer(video.id, Modifier.fillMaxWidth().weight(1f)) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvActionButton(onClick = { editKey = true }) { Text(stringResource(R.string.sports_youtube_key)) }
                if (error) TvActionButton(onClick = { retry++ }) { Text(stringResource(R.string.sports_retry)) }
            }
            val results = (listOfNotNull(linkedVideo) + sharedVideos + videos).distinctBy { it.id }
            val status = when {
                searching -> R.string.sports_highlights_loading
                sharedUnavailable && results.isEmpty() -> R.string.sports_youtube_key_needed
                error -> R.string.sports_highlights_search_failed
                results.isEmpty() -> R.string.sports_highlights_empty
                else -> null
            }
            status?.let { Text(stringResource(it), color = TextGrey, fontSize = 13.sp) }
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(results, key = { it.id }) { result ->
                    TvNavigationItem(onClick = { selected = result }, modifier = Modifier.fillMaxWidth(),
                        restingFill = palette.raised, padding = PaddingValues(8.dp)) {
                        ChannelLogo(result.thumbnail, Modifier.size(width = 92.dp, height = 52.dp))
                        Column(Modifier.weight(1f)) {
                            Text(result.title, maxLines = 2)
                            if (result.channel.isNotBlank()) Text(result.channel, color = TextGrey, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
    if (editKey) YoutubeKeyDialog(preferences, keyValue != null) { editKey = false }
}

@Composable
private fun YoutubeKeyDialog(preferences: SportsZonePreferences, hasKey: Boolean, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun save(value: String?) {
        keyboard?.hide()
        busy = true
        scope.launch {
            try {
                preferences.saveYoutubeApiKey(value)
                close()
            } catch (_: IOException) {
                failed = true
            } catch (_: GeneralSecurityException) {
                failed = true
            } catch (_: ProviderException) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = {
            DialogCenterShortcut()
            Text(stringResource(R.string.sports_youtube_key))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(input, { input = it }, singleLine = true, enabled = !busy,
                    label = { Text(stringResource(R.string.sports_youtube_key)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().tvControlFocus())
                if (hasKey) TvActionButton(onClick = { save(null) }, enabled = !busy) {
                    Text(stringResource(R.string.sports_api_remove_key))
                }
                if (failed) Text(stringResource(R.string.sports_save_failed))
            }
        },
        dismissButton = { TvActionButton(onClick = close, enabled = !busy) { Text(stringResource(R.string.clock_cancel)) } },
        confirmButton = {
            TvActionButton(onClick = { save(input) }, enabled = !busy && validYoutubeKey(input)) {
                Text(stringResource(R.string.sports_api_save_key))
            }
        }
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeHighlightPlayer(id: String, modifier: Modifier) {
    var failed by remember { mutableStateOf(false) }
    Box(modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                FrameLayout(context).apply {
                    val web = try {
                        WebView(context)
                    } catch (_: RuntimeException) {
                        failed = true
                        null
                    }
                    if (web != null) {
                        addView(web, FrameLayout.LayoutParams(-1, -1))
                        val embed = "https://www.youtube.com/embed/$id?autoplay=1&playsinline=1"
                        web.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mediaPlaybackRequiresUserGesture = false
                        }
                        web.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                request.isForMainFrame && request.url.toString() != embed

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) failed = true
                            }
                        }
                        web.loadUrl(embed, mapOf("Referer" to "https://${context.packageName}/"))
                    }
                }
            },
            onRelease = { container ->
                val web = container.getChildAt(0) as? WebView
                if (web != null) {
                    web.stopLoading()
                    container.removeView(web)
                    web.destroy()
                }
            }
        )
        if (failed) Text(stringResource(R.string.sports_highlights_embed_failed), Modifier.align(Alignment.Center), color = Color.White)
    }
}

private fun openOnYouTube(context: Context, query: String, id: String?) {
    val uri = if (id != null) Uri.parse("https://www.youtube.com/watch?v=$id")
        else Uri.parse("https://www.youtube.com/results").buildUpon().appendQueryParameter("search_query", query).build()
    for (app in listOf("com.google.android.youtube.tv", "com.google.android.youtube", null)) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(app))
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next YouTube app or browser.
        }
    }
    Toast.makeText(context, R.string.sports_highlights_unavailable, Toast.LENGTH_LONG).show()
}
