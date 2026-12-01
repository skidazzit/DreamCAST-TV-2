package tv.dreamcast.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.security.GeneralSecurityException
import java.security.ProviderException
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import org.json.JSONException

@Composable
internal fun SportsZoneSettingsPanel(
    api: SportsSchedule,
    preferences: SportsZonePreferences,
    settings: SportsZoneSettings,
    sports: List<String>,
    date: LocalDate,
    refreshStatus: String,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onSportsLoaded: (List<String>) -> Unit
) {
    val scope = rememberCoroutineScope()
    var connection by remember { mutableIntStateOf(R.string.sports_api_checking) }
    var check by remember { mutableIntStateOf(0) }
    var sportsExpanded by remember { mutableStateOf(false) }
    var expandedLeague by remember { mutableStateOf<String?>(null) }
    var leagueCatalog by remember { mutableStateOf<Map<String, Set<String>>?>(null) }
    var leaguesFailed by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var editKey by remember { mutableStateOf(false) }
    var keyInput by remember { mutableStateOf("") }
    var savingKey by remember { mutableStateOf(false) }
    val handleBack = LocalAppBack.current

    fun saveKey(value: String?) {
        if (savingKey) return
        savingKey = true
        scope.launch {
            try {
                preferences.savePersonalApiKey(value)
                keyInput = ""
                editKey = false
                saveFailed = false
                check++
            } catch (_: IOException) {
                saveFailed = true
            } catch (_: GeneralSecurityException) {
                saveFailed = true
            } catch (_: ProviderException) {
                saveFailed = true
            } finally {
                savingKey = false
            }
        }
    }

    if (editKey) {
        val close = {
            keyInput = ""
            editKey = false
        }
        AlertDialog(
            onDismissRequest = { if (!savingKey) handleBack(close) },
            title = {
                DialogCenterShortcut()
                Text(stringResource(R.string.sports_api_personal_key))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.sports_api_personal_detail))
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it },
                        modifier = Modifier.fillMaxWidth().tvControlFocus(),
                        singleLine = true,
                        label = { Text(stringResource(R.string.sports_api_personal_key)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    if (saveFailed) Text(stringResource(R.string.sports_save_failed))
                }
            },
            dismissButton = { TvActionButton(onClick = close, enabled = !savingKey) { Text(stringResource(R.string.clock_cancel)) } },
            confirmButton = {
                TvActionButton(onClick = { saveKey(keyInput) }, enabled = !savingKey && validSportsApiKey(keyInput)) {
                    Text(stringResource(R.string.sports_api_save_key))
                }
            }
        )
    }

    fun persist(change: suspend () -> Unit) {
        scope.launch {
            try {
                change()
                saveFailed = false
            } catch (_: IOException) {
                saveFailed = true
            }
        }
    }

    LaunchedEffect(api, check) {
        connection = R.string.sports_api_checking
        connection = try {
            if (api.testConnection()) R.string.sports_api_connected else R.string.sports_api_unexpected
        } catch (failure: SportsDbHttpException) {
            when (failure.status) {
                401, 403 -> if (api.hasPersonalKey) R.string.sports_api_invalid_key else R.string.sports_api_unavailable
                429 -> R.string.sports_api_rate_limited
                else -> R.string.sports_api_unavailable
            }
        } catch (_: IOException) {
            R.string.sports_api_unavailable
        } catch (_: JSONException) {
            R.string.sports_api_unexpected
        }
    }
    LaunchedEffect(api, check) {
        try {
            onSportsLoaded(api.sports())
        } catch (_: IOException) {
            // Retain the sport choices already available to the sidebar.
        } catch (_: JSONException) {
            // Retain the sport choices already available to the sidebar.
        }
    }
    LaunchedEffect(api, check) {
        leaguesFailed = false
        try {
            leagueCatalog = api.leagues()
        } catch (_: IOException) {
            leaguesFailed = true
        } catch (_: JSONException) {
            leaguesFailed = true
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            val tier = when {
                api.hasPersonalKey -> R.string.sports_api_personal_tier
                api.usesPremium -> R.string.sports_api_premium
                else -> R.string.sports_api_free
            }
            SportsConnectionCard(tier, connection, date, refreshStatus, refreshing, onRefresh) { check++ }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TvActionButton(onClick = {
                    saveFailed = false
                    keyInput = ""
                    editKey = true
                }, enabled = !savingKey) { Text(stringResource(R.string.sports_api_personal_key)) }
                if (api.hasPersonalKey) {
                    TvActionButton(onClick = { saveKey(null) }, enabled = !savingKey) {
                        Text(stringResource(R.string.sports_api_remove_key))
                    }
                }
            }
        }
        item {
            SportsSettingHeader(
                Icons.Default.StarOutline,
                stringResource(R.string.sports_follow_sports),
                stringResource(R.string.sports_selected_count, settings.followed.size),
                sportsExpanded
            ) { sportsExpanded = !sportsExpanded }
        }
        if (sportsExpanded) {
            item {
                SelectSportsChoices(
                    onAll = { persist { preferences.updateSports { sports.toSet() } } },
                    onNone = { persist { preferences.updateSports { emptySet() } } }
                )
            }
            items(sports, key = { "sport:$it" }) { sport ->
                SportsChoice(sport, sport in settings.followed) {
                    persist { preferences.updateSports { if (sport in it) it - sport else it + sport } }
                }
            }
        }
        item {
            Column(Modifier.padding(start = 4.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.sports_follow_leagues), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                Text(stringResource(R.string.sports_follow_leagues_detail), color = TextGrey, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
        if (leaguesFailed) {
            item {
                Text(stringResource(R.string.sports_leagues_unavailable), color = TextGrey)
                TvActionButton(onClick = { check++ }) { Text(stringResource(R.string.sports_retry)) }
            }
        }
        if (saveFailed) item { Text(stringResource(R.string.sports_save_failed), color = TextGrey) }
        settings.followed.sorted().forEach { sport ->
            val leagues = leagueCatalog?.get(sport).orEmpty()
            val selected = settings.leagues[sport] ?: leagues
            val expanded = expandedLeague == sport
            item(key = "league-section:$sport") {
                val detail = when {
                    leagueCatalog == null && leaguesFailed -> stringResource(R.string.sports_leagues_unavailable)
                    leagueCatalog == null -> stringResource(R.string.sports_loading)
                    leagues.isEmpty() -> stringResource(R.string.sports_no_leagues)
                    else -> stringResource(R.string.sports_league_count, leagues.count { it in selected }, leagues.size)
                }
                SportsSettingHeader(Icons.Default.EmojiEvents, sport, detail, expanded) {
                    expandedLeague = if (expanded) null else sport
                }
            }
            if (expanded && leagues.isNotEmpty()) {
                item {
                    SelectSportsChoices(
                        onAll = { persist { preferences.followAllLeagues(sport) } },
                        onNone = { persist { preferences.updateLeagues(sport, leagues) { emptySet() } } }
                    )
                }
                items(leagues.toList(), key = { "league:$sport:$it" }) { league ->
                    SportsChoice(league, league in selected) {
                        persist {
                            preferences.updateLeagues(sport, leagues) { if (league in it) it - league else it + league }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsConnectionCard(
    tier: Int,
    connection: Int,
    date: LocalDate,
    refreshStatus: String,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onTest: () -> Unit
) {
    val palette = LocalTvPalette.current
    val shape = RoundedCornerShape(14.dp)
    val checking = connection == R.string.sports_api_checking
    val connected = connection == R.string.sports_api_connected
    Column(
        Modifier.fillMaxWidth().tvSurface(palette, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SportsSettingIcon(Icons.Default.Language)
            Text(stringResource(R.string.sports_api), Modifier.weight(1f), color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(tier),
                Modifier.background(palette.selectedFill, CircleShape).border(1.dp, palette.outline, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                color = TextWhite, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val icon = when {
                connected -> Icons.Default.CheckCircle
                checking -> Icons.Default.Sync
                else -> Icons.Default.Info
            }
            Icon(icon, contentDescription = null, tint = if (connected) palette.accent else TextGrey, modifier = Modifier.size(16.dp))
            Text(stringResource(connection), Modifier.weight(1f), color = TextGrey, fontSize = 12.sp, lineHeight = 16.sp)
            TvActionButton(onClick = onTest, enabled = !checking) {
                Text(stringResource(R.string.sports_test_connection), fontSize = 12.sp, maxLines = 1)
            }
        }
        val locale = LocalConfiguration.current.locales[0]
        val dateFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
        Text(
            stringResource(R.string.sports_feed_date_status, dateFormat.format(date), refreshStatus),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = TextGrey, fontSize = 12.sp, lineHeight = 16.sp
        )
        TvActionButton(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.sports_refresh_api), fontSize = 12.sp)
        }
    }
}

@Composable
private fun SportsSettingHeader(icon: ImageVector, title: String, detail: String, expanded: Boolean, onClick: () -> Unit) {
    val palette = LocalTvPalette.current
    val shape = RoundedCornerShape(12.dp)
    TvNavigationItem(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).border(1.dp, palette.outline, shape),
        shape = shape,
        restingFill = if (expanded) palette.selectedFill else palette.raised,
        padding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
    ) {
        SportsSettingIcon(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = TextGrey, fontSize = 11.sp, lineHeight = 14.sp)
        }
        Icon(
            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun SportsSettingIcon(icon: ImageVector) {
    val palette = LocalTvPalette.current
    Box(
        Modifier.size(30.dp).background(palette.selectedFill, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = TextWhite, modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun SportsChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    TvFilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(start = 10.dp),
        label = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Text(label, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

@Composable
private fun SelectSportsChoices(onAll: () -> Unit, onNone: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TvActionButton(onClick = onAll) { Text(stringResource(R.string.sports_select_all)) }
        TvActionButton(onClick = onNone) { Text(stringResource(R.string.sports_select_none)) }
    }
}
