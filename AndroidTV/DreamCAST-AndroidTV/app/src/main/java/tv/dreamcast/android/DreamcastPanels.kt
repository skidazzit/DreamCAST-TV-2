package tv.dreamcast.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The layout is based on the supplied DreamCAST UI references.
// The guide deliberately does not invent EPG events.
internal val Panel = Color(0xFF17191F)
internal val PanelRaised = Color(0xFF22252B)
internal val Canvas = Color(0xFF090B10)
internal val TextWhite = Color(0xFFF4F5F8)
internal val TextGrey = Color(0xFFB0B1BA)
internal val Focus = Color(0xFFF4F5F8)
internal val Line = Color(0xFF373943)

internal data class GuideChannel(val name: String, val id: String, val group: String)

@Composable
internal fun LiveGuidePanel(
    channels: List<GuideChannel>,
    selectedGroup: String,
    selectedChannel: String?,
    onGroup: (String) -> Unit,
    onChannel: (GuideChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    val groups = remember(channels) { listOf("Recently Watched", "All Channels") + channels.map { it.group }.distinct() }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(
            Modifier.width(208.dp).fillMaxHeight()
                .background(Panel, RoundedCornerShape(20.dp))
                .padding(12.dp),
        ) {
            Text("◴  Recently Watched", color = TextWhite, fontSize = 15.sp, modifier = Modifier.padding(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(groups) { group ->
                    val selected = selectedGroup == group
                    Box(
                        Modifier.fillMaxWidth()
                            .background(if (selected) Color(0xFF3C4046) else Color.Transparent, RoundedCornerShape(12.dp))
                            .border(
                                if (selected) BorderStroke(1.dp, Color(0xFF74767A)) else BorderStroke(0.dp, Color.Transparent),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onGroup(group) }.focusable().padding(12.dp)
                    ) {
                        Text(group, color = TextWhite, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val date = remember { SimpleDateFormat("EEE, MMM d", Locale.US).format(Date()) }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Today · $date", color = TextGrey, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                Text("TV GUIDE", color = TextGrey, fontSize = 12.sp, letterSpacing = 1.sp)
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.width(220.dp)) { Text("CHANNEL", color = TextGrey, fontSize = 12.sp) }
                Text("PROGRAMMES", color = TextGrey, fontSize = 12.sp)
            }
            val filtered = remember(channels, selectedGroup) {
                if (selectedGroup == "All Channels" || selectedGroup == "Recently Watched") channels
                else channels.filter { it.group == selectedGroup }
            }
            if (filtered.isEmpty()) {
                Box(Modifier.fillMaxSize().background(Panel, RoundedCornerShape(16.dp)).padding(24.dp)) {
                    Text("Import a playlist to display channels. EPG events will appear when guide sources are added.",
                        color = TextGrey, fontSize = 15.sp)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(filtered, key = { it.id }) { channel ->
                        val selected = selectedChannel == channel.id
                        Row(Modifier.fillMaxWidth().height(53.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier.width(220.dp).fillMaxHeight()
                                    .background(if (selected) Color(0xFF44464B) else Panel, RoundedCornerShape(11.dp))
                                    .border(
                                        if (selected) BorderStroke(1.dp, Focus) else BorderStroke(1.dp, Line),
                                        RoundedCornerShape(11.dp)
                                    )
                                    .clickable { onChannel(channel) }.focusable().padding(horizontal = 12.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(channel.name, color = TextWhite, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                            }
                            Box(
                                Modifier.weight(1f).fillMaxHeight()
                                    .background(PanelRaised, RoundedCornerShape(11.dp))
                                    .border(1.dp, Line, RoundedCornerShape(11.dp))
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text("No guide information", color = TextGrey, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val settingsCategories = listOf(
    "Profiles", "Playlists", "TV Guide", "Library", "Live TV",
    "SportsZone", "Player", "Appearance", "Remote Control",
    "Storage & Cache", "Help & Feedback", "About"
)

@Composable
internal fun DreamcastSettings(
    modifier: Modifier = Modifier,
    playlistCount: Int
) {
    var selected by remember { mutableStateOf("Profiles") }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        Column(
            Modifier.width(235.dp).fillMaxHeight()
                .background(Panel, RoundedCornerShape(22.dp)).padding(10.dp)
        ) {
            Text("SETTINGS", color = TextGrey, fontSize = 12.sp, letterSpacing = 1.sp,
                modifier = Modifier.padding(14.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(settingsCategories) { section ->
                    Box(
                        Modifier.fillMaxWidth()
                            .background(if (section == selected) Focus else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable { selected = section }.focusable().padding(13.dp)
                    ) {
                        Text(section, color = if (section == selected) Canvas else TextWhite,
                            fontSize = 16.sp, maxLines = 1)
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 15.dp)) {
            Text(selected.uppercase(), color = TextGrey, fontSize = 13.sp, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(17.dp))
            when (selected) {
                "Profiles" -> {
                    SettingRow("Default Profile", "Active")
                    Text("Profile data is stored on this device.", color = TextGrey, fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp))
                    Spacer(Modifier.height(24.dp))
                    Text("STARTUP", color = TextGrey, fontSize = 13.sp, letterSpacing = 1.sp)
                    Spacer(Modifier.height(14.dp))
                    SettingRow("Launch screen", "Live TV")
                    Spacer(Modifier.height(23.dp))
                    Text("PARENTAL CONTROLS", color = TextGrey, fontSize = 13.sp, letterSpacing = 1.sp)
                    Spacer(Modifier.height(14.dp))
                    SettingRow("Set a PIN", "Not yet available")
                }
                "Playlists" -> {
                    SettingRow("Imported channels", "$playlistCount")
                    Text("Use Live TV to load an M3U playlist.", color = TextGrey, fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp))
                }
                "Appearance" -> {
                    SettingRow("Current style", "Charcoal")
                    SettingRow("Guide cards", "Dark")
                    Text("Additional tvOS themes and transparency controls are planned.",
                        color = TextGrey, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
                }
                "About" -> {
                    SettingRow("Application", "DreamCAST TV")
                    SettingRow("Android version", "0.1.0")
                    Text("Original Android TV development build.", color = TextGrey, fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp))
                }
                else -> {
                    SettingRow(selected, "Planned")
                    Text("This panel will be enabled as the matching tvOS feature is ported.",
                        color = TextGrey, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingRow(title: String, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            .background(Panel, RoundedCornerShape(12.dp)).padding(17.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = TextWhite, fontSize = 16.sp)
        Spacer(Modifier.weight(1f))
        Text(detail, color = TextGrey, fontSize = 13.sp)
    }
}
