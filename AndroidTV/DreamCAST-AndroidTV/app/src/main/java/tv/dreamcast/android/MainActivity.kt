package tv.dreamcast.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

private val DeepBlue = Color(0xFF061324)
private val Dark = Color(0xFF05070E)
private val Cyan = Color(0xFF22D3D0)
private val Rose = Color(0xFFFA6C72)
private val White = Color(0xFFF5F7FA)
private val Muted = Color(0xFFBAC6D4)

private data class Channel(val name: String, val url: String, val group: String)

private fun parseM3u(text: String): List<Channel> {
    val result = ArrayList<Channel>()
    var name = ""
    var group = "All Channels"
    val groupRegex = Regex("""group-title="([^"]*)"""")
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        if (line.startsWith("#EXTINF", ignoreCase = true)) {
            name = line.substringAfterLast(",", "Channel").trim().ifEmpty { "Channel" }
            group = groupRegex.find(line)?.groupValues?.get(1)?.ifBlank { "All Channels" }
                ?: "All Channels"
        } else if (line.isNotEmpty() && !line.startsWith("#") &&
            (line.startsWith("http://") || line.startsWith("https://"))) {
            result.add(Channel(name.ifBlank { "Channel ${result.size + 1}" }, line, group))
            name = ""
            group = "All Channels"
        }
    }
    return result
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DreamcastApp() }
    }
}

@Composable
private fun DreamcastApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) { onDispose { player.release() } }
    var tab by remember { mutableStateOf("Live TV") }
    var playlistUrl by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Add an M3U playlist to see channels.") }
    val channels = remember { mutableStateListOf<Channel>() }
    var group by remember { mutableStateOf("All Channels") }
    var highlighted by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<Channel?>(null) }
    var fullScreen by remember { mutableStateOf(false) }
    BackHandler(enabled = fullScreen) { fullScreen = false }

    fun tune(channel: Channel) {
        if (playing?.url != channel.url) {
            val builder = MediaItem.Builder().setUri(channel.url)
            if (channel.url.substringBefore("?").endsWith(".m3u8", ignoreCase = true)) {
                builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            player.setMediaItem(builder.build())
            player.prepare()
            player.play()
            playing = channel
        }
    }

    MaterialTheme {
        Box(
            modifier = Modifier.fillMaxSize()
                .background(Brush.linearGradient(listOf(Dark, DeepBlue, Color(0xFF220F20))))
        ) {
            if (fullScreen) {
                PlayerArea(player, Modifier.fillMaxSize())
                Button(
                    onClick = { fullScreen = false },
                    modifier = Modifier.align(Alignment.TopEnd).padding(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Dark)
                ) { Text("Back to mini-player") }
            } else {
                Column(Modifier.fillMaxSize().padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("◖ ▶", color = Cyan, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("DreamCAST", color = White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                            Text("TV", color = Rose, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.weight(1f))
                        Text("ANDROID TV · DEVELOPMENT BUILD", color = Muted, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Live TV", "SportsZone", "Movies", "Series", "Search", "Settings")
                            .forEach { item ->
                                Button(
                                    onClick = { tab = item },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (tab == item) Cyan else Color(0xFF223044),
                                        contentColor = if (tab == item) Dark else White
                                    )
                                ) { Text(item) }
                            }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            if (tab == "Live TV") {
                                Text("LIVE TV", color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = playlistUrl,
                                        onValueChange = { playlistUrl = it },
                                        label = { Text("M3U playlist URL") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Button(
                                        enabled = !loading && playlistUrl.isNotBlank(),
                                        onClick = {
                                            loading = true
                                            status = "Loading playlist..."
                                            scope.launch {
                                                runCatching {
                                                    withContext(Dispatchers.IO) {
                                                        val connection = URL(playlistUrl.trim()).openConnection()
                                                        connection.connectTimeout = 12000
                                                        connection.readTimeout = 18000
                                                        connection.getInputStream().bufferedReader().use { reader ->
                                                            parseM3u(reader.readText())
                                                        }
                                                    }
                                                }.onSuccess {
                                                    channels.clear()
                                                    channels.addAll(it)
                                                    highlighted = null
                                                    group = "All Channels"
                                                    status = "Loaded ${it.size} channels."
                                                }.onFailure {
                                                    status = it.message ?: "Playlist could not load."
                                                }
                                                loading = false
                                            }
                                        }
                                    ) { Text("Load") }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(status, color = Muted, fontSize = 13.sp, maxLines = 2)
                                Spacer(Modifier.height(12.dp))
                                val groups = remember(channels.size) {
                                    listOf("All Channels") + channels.map { it.group }.distinct()
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.width(170.dp).verticalScroll(rememberScrollState())) {
                                        groups.forEach { item ->
                                            Text(
                                                text = item,
                                                modifier = Modifier.fillMaxWidth()
                                                    .background(if (group == item) Color(0xFF164550) else Color.Transparent)
                                                    .clickable { group = item }
                                                    .padding(12.dp),
                                                color = if (group == item) Cyan else White,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                    val filtered = channels.filter { group == "All Channels" || it.group == group }
                                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        itemsIndexed(filtered, key = { index, channel -> "${index}_${channel.url}" }) { _, channel ->
                                            val selected = highlighted == channel.url
                                            Text(
                                                text = channel.name,
                                                color = if (selected) Cyan else White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.fillMaxWidth()
                                                    .border(BorderStroke(1.dp, if (selected) Cyan else Color(0xFF344252)))
                                                    .background(if (selected) Color(0xFF14343D) else Color(0xFF152031))
                                                    .clickable {
                                                        if (selected) tune(channel) else highlighted = channel.url
                                                    }
                                                    .padding(14.dp)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(tab.uppercase(), color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    when (tab) {
                                        "SportsZone" -> "TheSportsDB leagues, live matches and broadcaster matching will be added here."
                                        "Movies" -> "Your movie catalog will use this same shared player."
                                        "Series" -> "Your series catalog will use this same shared player."
                                        "Search" -> "Search across channels, movies, series and sports."
                                        else -> "Appearance, IPTV providers, backup and restore will be added here."
                                    },
                                    color = Muted, fontSize = 18.sp
                                )
                            }
                        }
                        Column(Modifier.width(350.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.fillMaxWidth().height(198.dp).border(2.dp, Cyan)
                                    .background(Color.Black)
                            ) {
                                PlayerArea(player, Modifier.fillMaxSize())
                                if (playing == null) {
                                    Text(
                                        "Select a channel twice to play",
                                        modifier = Modifier.align(Alignment.Center),
                                        color = Muted, fontSize = 15.sp
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    enabled = playing != null,
                                    onClick = { fullScreen = true }
                                ) { Text("Full screen") }
                                Button(
                                    enabled = playing != null,
                                    onClick = {
                                        player.stop()
                                        player.clearMediaItems()
                                        playing = null
                                    }
                                ) { Text("Stop") }
                            }
                        }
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
            PlayerView(context).apply {
                this.player = player
                useController = false
                setKeepContentOnPlayerReset(true)
            }
        },
        update = { view -> view.player = player },
        modifier = modifier
    )
}
