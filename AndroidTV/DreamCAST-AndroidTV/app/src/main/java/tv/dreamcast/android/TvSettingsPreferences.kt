package tv.dreamcast.android

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.AtomicFile
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileNotFoundException
import java.io.Reader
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
import kotlinx.coroutines.channels.Channel as EventChannel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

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

internal enum class VideoFit(val label: Int) {
    Fit(R.string.player_video_fit),
    Fill(R.string.player_video_fill),
    Zoom(R.string.player_video_zoom)
}

internal enum class VideoDecoding(val label: Int) {
    Hardware(R.string.player_decoding_hardware),
    Software(R.string.player_decoding_software);

    companion object {
        fun fromName(name: String?, engine: String?): VideoDecoding =
            entries.firstOrNull { it.name == name } ?: if (engine == "VlcSoftware") Software else Hardware
    }
}

internal data class TvSettings(
    val startup: StartupPage = StartupPage.Live,
    val autoResume: Boolean = true,
    val confirmExit: Boolean = true,
    val guideRefresh: GuideRefresh = GuideRefresh.Daily,
    val subtitles: Boolean = true,
    val audioLanguage: String = "",
    val hiddenTabs: Set<StartupPage> = emptySet(),
    val autoReconnect: Boolean = true,
    val videoFit: VideoFit = VideoFit.Fit,
    val bufferSize: PlayerBufferSize = PlayerBufferSize.Medium,
    val playbackEngine: PlaybackEngine = PlaybackEngine.ExoPlayer,
    val videoDecoding: VideoDecoding = VideoDecoding.Hardware
)

private val Context.tvSettingsStore by preferencesDataStore("tv_settings")
private val startupKey = stringPreferencesKey("startup")
private val autoResumeKey = booleanPreferencesKey("resume_live")
private val confirmExitKey = booleanPreferencesKey("confirm_exit")
private val guideRefreshKey = stringPreferencesKey("guide_refresh")
private val subtitlesKey = booleanPreferencesKey("subtitles")
private val audioLanguageKey = stringPreferencesKey("audio_language")
private val autoReconnectKey = booleanPreferencesKey("auto_reconnect")
private val videoFitKey = stringPreferencesKey("video_fit")
private val bufferSizeKey = stringPreferencesKey("player_buffer_size")
private val playbackEngineKey = stringPreferencesKey("playback_engine")
private val videoDecodingKey = stringPreferencesKey("video_decoding")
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
private const val downloadsBackupName = "dreamcast-tv-settings.json"
private const val backupKeyAlias = "dreamcast.settings-backup.v2"
private const val backupIvSize = 12
private const val maxBackupChars = 262_144
private val favoriteIdPattern = Regex("[a-f0-9]{64}")
private val downloadsBackupPath = "${Environment.DIRECTORY_DOWNLOADS}/DreamCAST TV/"
private val languageTag = Regex("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8}){0,3}")

internal class TvSettingsPreferences(private val context: Context) {
    private val playlists = PlaylistPreferences(context)
    private val restoredPlaylistEvents = EventChannel<PlaylistSource>(EventChannel.BUFFERED)
    val restoredPlaylists = restoredPlaylistEvents.receiveAsFlow()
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
            preferences[autoReconnectKey] = next.autoReconnect
            preferences[videoFitKey] = next.videoFit.name
            preferences[bufferSizeKey] = next.bufferSize.name
            preferences[playbackEngineKey] = next.playbackEngine.name
            preferences[videoDecodingKey] = next.videoDecoding.name
        }
    }

    private val legacyLocalBackup = AtomicFile(File(context.noBackupFilesDir, downloadsBackupName))
    private val localBackup = AtomicFile(File(context.noBackupFilesDir, "dreamcast-tv-settings.v2"))

    suspend fun backup(uri: Uri) = withContext(Dispatchers.IO) {
        val json = backupJson()
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        output.bufferedWriter().use { it.write(json) }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun exportToDownloads() = withContext(Dispatchers.IO) {
        val json = backupJson()
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, downloadsBackupName)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, downloadsBackupPath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(downloadsCollection(), values) ?: throw IOException()
        var published = false
        try {
            val output = resolver.openOutputStream(uri, "wt") ?: throw IOException()
            output.bufferedWriter().use { it.write(json) }
            val ready = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            if (resolver.update(uri, ready, null, null) != 1) throw IOException()
            published = true
        } finally {
            if (!published) runCatching { resolver.delete(uri, null, null) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun importFromDownloads() = withContext(Dispatchers.IO) {
        val collection = downloadsCollection()
        val idColumn = MediaStore.Downloads._ID
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} = ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ? AND ${MediaStore.Downloads.IS_PENDING} = 0"
        val cursor = context.contentResolver.query(
            collection, arrayOf(idColumn), selection, arrayOf(downloadsBackupPath, "dreamcast-tv-settings%.json"),
            "${MediaStore.Downloads.DATE_ADDED} DESC, $idColumn DESC"
        ) ?: throw IOException()
        val id = cursor.use { if (it.moveToFirst()) it.getLong(0) else throw FileNotFoundException() }
        restore(ContentUris.withAppendedId(collection, id))
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun downloadsCollection(): Uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    suspend fun backupOnDevice() = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, encryptionKey(backupKeyAlias))
        val bytes = cipher.iv + cipher.doFinal(backupJson(includeSportsKey = true).toByteArray(Charsets.UTF_8))
        synchronized(localBackup) {
            val output = localBackup.startWrite()
            try {
                output.write(bytes)
                localBackup.finishWrite(output)
            } catch (failure: IOException) {
                localBackup.failWrite(output)
                throw failure
            }
        }
    }

    suspend fun backupJson(includeSportsKey: Boolean = false, includePlaylist: Boolean = true): String {
        val value = settings.first()
        val backup = JSONObject()
            .put("format", "dreamcast-android-tv-settings")
            .put("version", 2)
            .put("startup", value.startup.name)
            .put("resumeLive", value.autoResume)
            .put("confirmExit", value.confirmExit)
            .put("guideRefresh", value.guideRefresh.name)
            .put("subtitles", value.subtitles)
            .put("audioLanguage", value.audioLanguage)
            .put("hiddenTabs", JSONArray(value.hiddenTabs.map { it.name }))
            .put("autoReconnect", value.autoReconnect)
            .put("videoFit", value.videoFit.name)
            .put("bufferSize", value.bufferSize.name)
            .put("playbackEngine", value.playbackEngine.name)
            .put("videoDecoding", value.videoDecoding.name)
        if (includePlaylist) {
            playlists.read()?.let { saved ->
                backup.put("playlist", JSONObject()
                    .put("name", saved.source.name)
                    .put("address", saved.source.address)
                    .put("providerId", saved.source.providerId)
                    .put("favoriteChannelIds", JSONArray(saved.favoriteIds.sorted())))
            }
        }
        val appearance = AppearancePreferences(context).appearance.first()
        val clock = ClockPreferences(context).settings.first()
        val sportsPreferences = SportsZonePreferences(context)
        val sports = sportsPreferences.settings.first()
        backup.put("appearance", JSONObject().put("accent", appearance.accent.name)
            .put("displayMode", appearance.displayMode.name).put("glass", appearance.glass)
            .put("transparency", appearance.transparency.toDouble()))
        backup.put("clock", JSONObject().put("visible", clock.visible).put("format", clock.format.name)
            .put("zone", clock.zone).put("seconds", clock.seconds))
        backup.put("sportsZone", JSONObject().put("followed", JSONArray(sports.followed))
            .put("leagues", JSONObject(sports.leagues.mapValues { JSONArray(it.value) }))
            .apply {
                if (includeSportsKey) {
                    put("apiKey", sportsPreferences.personalApiKey.first() ?: JSONObject.NULL)
                    put("youtubeApiKey", sportsPreferences.youtubeApiKey.first() ?: JSONObject.NULL)
                }
            })
        backup.put("guideContent", JSONObject().apply {
            context.tvSettingsStore.data.first().asMap().forEach { (key, stored) ->
                if (key.name.startsWith("guide_content_") && stored is String) put(key.name, JSONObject(stored))
            }
        })
        return backup.toString(2).also { if (it.length > maxBackupChars) throw IOException() }
    }

    suspend fun restore(uri: Uri) = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
        restoreJson(input.bufferedReader().use(::readBackup))
    }

    suspend fun restoreOnDevice() = withContext(Dispatchers.IO) {
        val text = synchronized(localBackup) {
            val bytes = try {
                localBackup.readFully()
            } catch (_: FileNotFoundException) {
                null
            }
            if (bytes == null) {
                legacyLocalBackup.openRead().bufferedReader().use(::readBackup)
            } else {
                require(bytes.size > backupIvSize + 16)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE, encryptionKey(backupKeyAlias),
                    GCMParameterSpec(128, bytes, 0, backupIvSize)
                )
                cipher.doFinal(bytes, backupIvSize, bytes.size - backupIvSize).toString(Charsets.UTF_8)
            }
        }
        restoreJson(text)
    }

    private fun readBackup(reader: Reader): String {
        val buffer = CharArray(2_048)
        val result = StringBuilder()
        while (true) {
            val count = reader.read(buffer)
            if (count == -1) return result.toString()
            if (result.length + count > maxBackupChars) throw IOException()
            result.append(buffer, 0, count)
        }
    }

    suspend fun restoreJson(text: String, appleFavorites: Set<String> = emptySet()): Boolean {
        val json = JSONObject(text)
        require(json.getString("format") == "dreamcast-android-tv-settings" && json.getInt("version") in 1..2)
        val playlist = if (json.has("playlist")) json.getJSONObject("playlist") else null
        val source = playlist?.let {
            val address = it.getString("address")
            require(httpPlaylistUri(address) != null)
            PlaylistSource(it.getString("name"), address, it.optString("providerId").ifBlank { null })
        }
        val favoriteIds = playlist?.getJSONArray("favoriteChannelIds")?.let { values ->
            require(values.length() <= maxChannelFavorites)
            List(values.length()) { index ->
                values.getString(index).also { id -> require(favoriteIdPattern.matches(id)) }
            }.toSet()
        }.orEmpty()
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
            }.orEmpty(),
            autoReconnect = json.optBoolean("autoReconnect", true),
            videoFit = VideoFit.entries.firstOrNull { it.name == json.optString("videoFit") } ?: VideoFit.Fit,
            bufferSize = PlayerBufferSize.fromName(json.optString("bufferSize")),
            playbackEngine = PlaybackEngine.fromName(json.optString("playbackEngine")),
            videoDecoding = VideoDecoding.fromName(json.optString("videoDecoding"), json.optString("playbackEngine"))
        )
        val appearance = json.optJSONObject("appearance")?.let {
            TvAppearance(TvAccent.valueOf(it.getString("accent")), TvDisplayMode.valueOf(it.getString("displayMode")),
                it.getBoolean("glass"), it.getDouble("transparency").toFloat().also { value -> require(value in 0f..0.85f) })
        }
        val clock = json.optJSONObject("clock")?.let {
            ClockSettings(it.getBoolean("visible"), ClockFormat.valueOf(it.getString("format")),
                it.getString("zone").also { zone ->
                    require(zone.isEmpty() || runCatching { java.time.ZoneId.of(zone) }.isSuccess)
                }, it.getBoolean("seconds"))
        }
        val sportsJson = json.optJSONObject("sportsZone")
        val sports = sportsJson?.let {
            fun names(array: JSONArray): Set<String> = List(array.length()) { index -> array.getString(index) }.toSet()
            val leagues = it.getJSONObject("leagues")
            SportsZoneSettings(names(it.getJSONArray("followed")), leagues.keys().asSequence()
                .associateWith { sport -> names(leagues.getJSONArray(sport)) })
        }
        val personalKey = sportsJson?.optString("apiKey").orEmpty().takeUnless { it.isBlank() || it == "null" }
        require(personalKey == null || validSportsApiKey(personalKey))
        val youtubeKey = sportsJson?.optString("youtubeApiKey").orEmpty().takeUnless { it.isBlank() || it == "null" }
        require(youtubeKey == null || validYoutubeKey(youtubeKey))
        val guide = json.optJSONObject("guideContent")?.let { values ->
            values.keys().asSequence().associateWith { key ->
                require(key.startsWith("guide_content_") && favoriteIdPattern.matches(key.removePrefix("guide_content_")))
                values.getJSONObject(key).toString()
            }
        }
        if (source != null) playlists.save(source, restoredFavorites = favoriteIds, appleFavorites = appleFavorites)
        update { next }
        appearance?.let { value ->
            AppearancePreferences(context).apply {
                setAccent(value.accent)
                setDisplayMode(value.displayMode)
                setGlass(value.glass)
                setTransparency(value.transparency)
            }
        }
        clock?.let { value ->
            ClockPreferences(context).apply {
                setVisible(value.visible)
                setFormat(value.format)
                setZone(value.zone)
                setSeconds(value.seconds)
            }
        }
        sports?.let { value ->
            SportsZonePreferences(context).apply {
                restoreSettings(value)
                if (sportsJson.has("apiKey")) savePersonalApiKey(personalKey)
                if (sportsJson.has("youtubeApiKey")) saveYoutubeApiKey(youtubeKey)
            }
        }
        if (guide != null) context.tvSettingsStore.edit { values ->
            values.asMap().keys.map { it.name }.filter { it.startsWith("guide_content_") }
                .forEach { values.remove(stringPreferencesKey(it)) }
            guide.forEach { (key, value) -> values[stringPreferencesKey(key)] = value }
        }
        if (source != null) restoredPlaylistEvents.send(source)
        return source != null
    }

    private fun decode(preferences: Preferences) = TvSettings(
        startup = StartupPage.entries.firstOrNull { it.name == preferences[startupKey] } ?: StartupPage.Live,
        autoResume = preferences[autoResumeKey] ?: true,
        confirmExit = preferences[confirmExitKey] ?: true,
        guideRefresh = GuideRefresh.entries.firstOrNull { it.name == preferences[guideRefreshKey] } ?: GuideRefresh.Daily,
        subtitles = preferences[subtitlesKey] ?: true,
        audioLanguage = preferences[audioLanguageKey].orEmpty(),
        hiddenTabs = hiddenPages(preferences[hiddenTabsKey].orEmpty()),
        autoReconnect = preferences[autoReconnectKey] ?: true,
        videoFit = VideoFit.entries.firstOrNull { it.name == preferences[videoFitKey] } ?: VideoFit.Fit,
        bufferSize = PlayerBufferSize.fromName(preferences[bufferSizeKey]),
        playbackEngine = PlaybackEngine.fromName(preferences[playbackEngineKey]),
        videoDecoding = VideoDecoding.fromName(preferences[videoDecodingKey], preferences[playbackEngineKey])
    )
}
