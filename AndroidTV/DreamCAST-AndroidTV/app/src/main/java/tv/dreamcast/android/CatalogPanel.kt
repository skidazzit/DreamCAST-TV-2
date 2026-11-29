package tv.dreamcast.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun CatalogPanel(
    title: Int,
    entries: List<Channel>,
    playingUrl: String?,
    onPlay: (Channel) -> Unit
) {
    val searching = title == R.string.catalog_search
    val browsingSeries = title == R.string.catalog_series
    var query by rememberSaveable(title) { mutableStateOf("") }
    var series by rememberSaveable(title) { mutableStateOf<String?>(null) }
    val shows = remember(entries, browsingSeries) {
        if (browsingSeries) entries.filter { it.episode != null }.groupBy { it.episode!!.series } else emptyMap()
    }
    val selectedEpisodes = shows[series]
    val results = remember(entries, selectedEpisodes, searching, query) {
        when {
            selectedEpisodes != null -> selectedEpisodes.sortedWith(
                compareBy({ it.episode?.season }, { it.episode?.number })
            )
            searching && query.isNotBlank() -> entries.filter {
                it.name.contains(query.trim(), ignoreCase = true) ||
                    it.group.contains(query.trim(), ignoreCase = true)
            }
            searching -> emptyList()
            else -> entries
        }
    }

    AppBackHandler(enabled = selectedEpisodes != null) { series = null }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(series ?: stringResource(title), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 26.sp)
        if (searching) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().tvControlFocus(),
                label = { Text(stringResource(R.string.catalog_search_label), color = TextGrey) },
                singleLine = true,
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextWhite,
                    unfocusedTextColor = TextWhite
                )
            )
        } else if (selectedEpisodes != null) {
            TvActionButton(onClick = { series = null }) { Text(stringResource(R.string.catalog_back_to_series)) }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            if (browsingSeries && selectedEpisodes == null && shows.isNotEmpty()) {
                items(shows.keys.sortedWith(String.CASE_INSENSITIVE_ORDER), key = { it }) { show ->
                    CatalogRow(show, null, false) { series = show }
                }
            } else if (results.isEmpty() && (!searching || query.isNotBlank())) {
                item {
                    Text(stringResource(if (searching) R.string.catalog_search_empty else R.string.catalog_empty), color = TextGrey)
                }
            } else {
                items(results, key = { it.url }) { entry ->
                    val detail = entry.episode?.let { stringResource(R.string.catalog_episode, it.season, it.number) }
                        ?: entry.group
                    CatalogRow(entry.name, detail, entry.url == playingUrl) { onPlay(entry) }
                }
            }
        }
    }
}

@Composable
internal fun CatalogRow(title: String, detail: String?, playing: Boolean, onClick: () -> Unit) {
    TvNavigationItem(
        onClick = onClick,
        selected = playing,
        modifier = Modifier.fillMaxWidth(),
        restingFill = LocalTvPalette.current.panel
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
