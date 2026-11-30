package tv.dreamcast.android

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val Context.clockDataStore by preferencesDataStore("menu_clock")

internal enum class ClockFormat(val label: Int) {
    Device(R.string.clock_device_default),
    TwelveHour(R.string.clock_12_hour),
    TwentyFourHour(R.string.clock_24_hour)
}

internal data class ClockSettings(
    val visible: Boolean = true,
    val format: ClockFormat = ClockFormat.Device,
    val zone: String = "",
    val seconds: Boolean = false
)

internal class ClockPreferences(private val context: Context) {
    private val visible = booleanPreferencesKey("visible")
    private val format = stringPreferencesKey("format")
    private val zone = stringPreferencesKey("zone")
    private val seconds = booleanPreferencesKey("seconds")

    val settings = context.clockDataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { preferences ->
        ClockSettings(
            visible = preferences[visible] ?: true,
            format = ClockFormat.entries.firstOrNull { it.name == preferences[format] } ?: ClockFormat.Device,
            zone = preferences[zone].orEmpty(),
            seconds = preferences[seconds] ?: false
        )
    }

    suspend fun setVisible(value: Boolean) { update(visible, value) }
    suspend fun setFormat(value: ClockFormat) { update(format, value.name) }
    suspend fun setZone(value: String) { update(zone, value) }
    suspend fun setSeconds(value: Boolean) { update(seconds, value) }

    private suspend fun <T> update(key: Preferences.Key<T>, value: T) {
        context.clockDataStore.edit { it[key] = value }
    }
}

private val clockZones = ZoneId.getAvailableZoneIds().sorted()
private fun zoneTitle(id: String) = id.replace('_', ' ')

@Composable
internal fun MenuClock(settings: ClockSettings) {
    if (!settings.visible) return

    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val now by produceState(Instant.now(), settings.seconds) {
        val interval = if (settings.seconds) 1_000L else 60_000L
        while (true) {
            val milliseconds = System.currentTimeMillis()
            value = Instant.ofEpochMilli(milliseconds)
            delay(interval - Math.floorMod(milliseconds, interval))
        }
    }
    val use24Hour = when (settings.format) {
        ClockFormat.Device -> DateFormat.is24HourFormat(context)
        ClockFormat.TwelveHour -> false
        ClockFormat.TwentyFourHour -> true
    }
    val formatter = remember(locale, use24Hour, settings.seconds) {
        val skeleton = if (use24Hour) "Hm" else "hm"
        DateTimeFormatter.ofPattern(
            DateFormat.getBestDateTimePattern(locale, skeleton + if (settings.seconds) "s" else ""),
            locale
        )
    }
    val zone = if (settings.zone in clockZones) ZoneId.of(settings.zone) else ZoneId.systemDefault()
    Text(
        formatter.withZone(zone).format(now),
        modifier = Modifier.padding(horizontal = 8.dp),
        color = TextWhite,
        style = TextStyle(fontFeatureSettings = "tnum"),
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        maxLines = 1
    )
}

@Composable
internal fun MenuClockSettings(
    settings: ClockSettings,
    onVisible: (Boolean) -> Unit,
    onFormat: (ClockFormat) -> Unit,
    onZone: (String) -> Unit,
    onSeconds: (Boolean) -> Unit
) {
    var choosingZone by remember { mutableStateOf(false) }
    Text(stringResource(R.string.menu_clock), color = TextWhite, fontWeight = FontWeight.SemiBold)
    ClockSwitch(R.string.show_menu_clock, settings.visible, onVisible)
    Text(stringResource(R.string.clock_format), color = TextWhite)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (format in ClockFormat.entries) {
            TvFilterChip(
                selected = format == settings.format,
                onClick = { onFormat(format) },
                label = { Text(stringResource(format.label), maxLines = 1) },
                modifier = Modifier.weight(1f)
            )
        }
    }
    ClockSwitch(R.string.clock_show_seconds, settings.seconds, onSeconds)
    val deviceDefault = stringResource(R.string.clock_device_default)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.clock_time_zone), Modifier.weight(1f), color = TextWhite)
        TvActionButton(onClick = { choosingZone = true }) {
            Text(zoneTitle(settings.zone).ifEmpty { deviceDefault }, maxLines = 1)
        }
    }
    if (choosingZone) {
        var search by remember { mutableStateOf("") }
        val matching = remember(search) { clockZones.filter { zoneTitle(it).contains(search.trim(), ignoreCase = true) } }
        val handleBack = LocalAppBack.current
        AlertDialog(
            onDismissRequest = { handleBack { choosingZone = false } },
            properties = DialogProperties(dismissOnClickOutside = false),
            title = {
                DialogCenterShortcut()
                Text(stringResource(R.string.clock_time_zone))
            },
            text = {
                Column {
                    OutlinedTextField(
                        modifier = Modifier.tvControlFocus(),
                        value = search,
                        onValueChange = { search = it },
                        label = { Text(stringResource(R.string.clock_zone_search)) },
                        singleLine = true
                    )
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(listOf("") + matching, key = { it }) { zone ->
                            TvFilterChip(
                                modifier = Modifier.fillMaxWidth(),
                                selected = zone == settings.zone,
                                onClick = {
                                    onZone(zone)
                                    choosingZone = false
                                },
                                label = { Text(zoneTitle(zone).ifEmpty { deviceDefault }) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TvActionButton(onClick = { choosingZone = false }) { Text(stringResource(R.string.clock_cancel)) }
            }
        )
    }
}

@Composable
private fun ClockSwitch(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val title = stringResource(label)
        Text(title, Modifier.weight(1f), color = TextWhite)
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.tvControlFocus().semantics { contentDescription = title }
        )
    }
}
