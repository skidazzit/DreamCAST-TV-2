package tv.dreamcast.android

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import org.json.JSONArray
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal enum class StartupPage(val tab: String, val label: Int) {
    Live("Live TV", R.string.settings_live_tv),
    Sports("SportsZone", R.string.sports_zone),
    Movies("Movies", R.string.catalog_movies),
    Series("Series", R.string.catalog_series),
    Search("Search", R.string.catalog_search),
    Settings("Settings", R.string.settings_screen)
}

internal enum class GuideRefresh(val hours: Long, val label: Int) {
    Daily(24, R.string.settings_every_day),
    SixHours(6, R.string.settings_every_six_hours),
    Manual(0, R.string.settings_manual)
}

internal data class TvSettings(
    val startup: StartupPage = StartupPage.Live,
    val autoResume: Boolean = true,
    val confirmExit: Boolean = true,
    val guideRefresh: GuideRefresh = GuideRefresh.Daily,
    val subtitles: Boolean = true,
    val audioLanguage: String = "",
    val hiddenTabs: Set<StartupPage> = emptySet()
)

private val Context.tvSettingsStore by preferencesDataStore("tv_settings")
private val startupKey = stringPreferencesKey("startup")
private val autoResumeKey = booleanPreferencesKey("resume_live")
private val confirmExitKey = booleanPreferencesKey("confirm_exit")
private val guideRefreshKey = stringPreferencesKey("guide_refresh")
private val subtitlesKey = booleanPreferencesKey("subtitles")
private val audioLanguageKey = stringPreferencesKey("audio_language")
private val hiddenTabsKey = stringSetPreferencesKey("hidden_tabs")
private fun contentKey(playlistId: String) = stringPreferencesKey("guide_content_${playlistId}")

internal data class GuideContentSettings(
    val hiddenGroups: Set<String> = emptySet(),
    val hiddenChannels: Set<String> = emptySet(),
    val groupOrder: List<String> = emptyList(),
    val channelOrder: List<String> = emptyList()
)

internal fun applyGuideContent(channels: List<Channel>, preferences: GuideContentSettings): List<Channel> {
    if (preferences == GuideContentSettings()) return channels
    val naturalGroups = channels.map(Channel::group).distinct()
    val groupRanks = (preferences.groupOrder + naturalGroups.filterNot { it in preferences.groupOrder })
        .withIndex().associate { it.value to it.index }
    val channelRanks = preferences.channelOrder.withIndex().associate { it.value to it.index }
    val hasChannelRules = preferences.hiddenChannels.isNotEmpty() || channelRanks.isNotEmpty()
    val visible = channels.mapNotNull { channel ->
        if (channel.group in preferences.hiddenGroups) return@mapNotNull null
        val id = if (hasChannelRules) playbackId(channel.url) else ""
        if (id in preferences.hiddenChannels) return@mapNotNull null
        Triple(channel, groupRanks[channel.group] ?: Int.MAX_VALUE, channelRanks[id] ?: Int.MAX_VALUE)
    }
    return visible.sortedWith(compareBy({ it.second }, { it.third })).map { it.first }
}

private fun decodeContent(raw: String?): GuideContentSettings {
    if (raw == null) return GuideContentSettings()
    return try {
        val json = JSONObject(raw)
        fun list(key: String): List<String> {
            val values = json.optJSONArray(key) ?: return emptyList()
            return List(values.length()) { values.getString(it) }
        }
        GuideContentSettings(list("hiddenGroups").toSet(), list("hiddenChannels").toSet(), list("groupOrder"), list("channelOrder"))
    } catch (_: org.json.JSONException) {
        GuideContentSettings()
    }
}

private fun hiddenPages(values: Iterable<String>): Set<StartupPage> =
    StartupPage.entries.filter { it != StartupPage.Settings && it.name in values }.toSet()
private val languageTag = Regex("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8}){0,3}")

internal class TvSettingsPreferences(private val context: Context) {
    val settings = context.tvSettingsStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map(::decode)

    fun guideContent(playlistId: String) = context.tvSettingsStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { decodeContent(it[contentKey(playlistId)]) }

    suspend fun updateGuideContent(playlistId: String, transform: (GuideContentSettings) -> GuideContentSettings) {
        val key = contentKey(playlistId)
        context.tvSettingsStore.edit { preferences ->
            val content = transform(decodeContent(preferences[key]))
            preferences[key] = JSONObject()
                .put("hiddenGroups", JSONArray(content.hiddenGroups))
                .put("hiddenChannels", JSONArray(content.hiddenChannels))
                .put("groupOrder", JSONArray(content.groupOrder))
                .put("channelOrder", JSONArray(content.channelOrder))
                .toString()
        }
    }

    suspend fun update(transform: (TvSettings) -> TvSettings) {
        context.tvSettingsStore.edit { preferences ->
            val next = transform(decode(preferences))
            preferences[startupKey] = next.startup.name
            preferences[autoResumeKey] = next.autoResume
            preferences[confirmExitKey] = next.confirmExit
            preferences[guideRefreshKey] = next.guideRefresh.name
            preferences[subtitlesKey] = next.subtitles
            preferences[audioLanguageKey] = next.audioLanguage
            preferences[hiddenTabsKey] = next.hiddenTabs.map { it.name }.toSet()
        }
    }

    suspend fun backup(uri: Uri) = withContext(Dispatchers.IO) {
        val value = settings.first()
        val json = JSONObject()
            .put("format", "dreamcast-android-tv-settings")
            .put("version", 1)
            .put("startup", value.startup.name)
            .put("resumeLive", value.autoResume)
            .put("confirmExit", value.confirmExit)
            .put("guideRefresh", value.guideRefresh.name)
            .put("subtitles", value.subtitles)
            .put("audioLanguage", value.audioLanguage)
            .put("hiddenTabs", JSONArray(value.hiddenTabs.map { it.name }))
        val output = context.contentResolver.openOutputStream(uri) ?: throw IOException()
        output.bufferedWriter().use { it.write(json.toString(2)) }
    }

    suspend fun restore(uri: Uri) = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
        val text = input.bufferedReader().use { reader ->
            val buffer = CharArray(2_048)
            val result = StringBuilder()
            while (true) {
                val count = reader.read(buffer)
                if (count == -1) break
                if (result.length + count > 16_384) throw IOException()
                result.append(buffer, 0, count)
            }
            result.toString()
        }
        val json = JSONObject(text)
        require(json.getString("format") == "dreamcast-android-tv-settings" && json.getInt("version") == 1)
        val language = json.getString("audioLanguage")
        require(language.isEmpty() || languageTag.matches(language))
        val next = TvSettings(
            startup = StartupPage.valueOf(json.getString("startup")),
            autoResume = json.getBoolean("resumeLive"),
            confirmExit = json.getBoolean("confirmExit"),
            guideRefresh = GuideRefresh.valueOf(json.getString("guideRefresh")),
            subtitles = json.getBoolean("subtitles"),
            audioLanguage = language,
            hiddenTabs = json.optJSONArray("hiddenTabs")?.let { array ->
                hiddenPages(List(array.length()) { array.getString(it) })
            }.orEmpty()
        )
        update { next }
    }

    private fun decode(preferences: Preferences) = TvSettings(
        startup = StartupPage.entries.firstOrNull { it.name == preferences[startupKey] } ?: StartupPage.Live,
        autoResume = preferences[autoResumeKey] ?: true,
        confirmExit = preferences[confirmExitKey] ?: true,
        guideRefresh = GuideRefresh.entries.firstOrNull { it.name == preferences[guideRefreshKey] } ?: GuideRefresh.Daily,
        subtitles = preferences[subtitlesKey] ?: true,
        audioLanguage = preferences[audioLanguageKey].orEmpty(),
        hiddenTabs = hiddenPages(preferences[hiddenTabsKey].orEmpty())
    )
}
