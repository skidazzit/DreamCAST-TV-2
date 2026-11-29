package tv.dreamcast.android

import android.content.Context
import android.os.SystemClock
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val directoryUrl =
    "https://dreamcast-server-manager.inquisitivemagpie.chatgpt.site/api/providers?version=2"
private const val maxBodyBytes = 1_048_576
private val Context.providerCache by preferencesDataStore("xtream_providers")
private val envelopeKey = stringPreferencesKey("directory")
private val providerIdPattern = Regex("[A-Z][A-Z0-9_]{0,63}")
private val legacyProviderIds = setOf("DREAMCAST", "KLEPTO", "STRONG", "IPTVEDITOR")

internal data class XtreamProvider(val id: String, val name: String, val server: String, val enabled: Boolean)
internal data class ProviderDirectory(val providers: List<XtreamProvider>, val available: Boolean)
private data class ProviderEnvelope(val revision: Long, val providers: List<XtreamProvider>)

internal class XtreamProviders(private val context: Context) {
    private val lock = Mutex()
    private var lastAttempt: Long? = null
    private var cached: ProviderEnvelope? = null

    suspend fun list(force: Boolean = false): ProviderDirectory = lock.withLock {
        val now = SystemClock.elapsedRealtime()
        if (force || lastAttempt?.let { now - it >= 60_000 } != false) {
            lastAttempt = now
            withContext(Dispatchers.IO) {
                if (cached == null) {
                    cached = try {
                        context.providerCache.data.first()[envelopeKey]?.let(::parseEnvelope)
                    } catch (_: IOException) {
                        null
                    }
                }
                val body = try { downloadDirectory() } catch (_: IOException) { null }
                if (body != null) {
                    val fresh = parseEnvelope(body)
                    if (fresh != null && fresh.revision >= (cached?.revision ?: 0)) {
                        cached = fresh
                        try {
                            context.providerCache.edit { it[envelopeKey] = body }
                        } catch (_: IOException) {
                            // The directory remains usable in memory.
                        }
                    }
                }
            }
        }
        ProviderDirectory(cached?.providers.orEmpty(), cached != null)
    }

    suspend fun address(source: PlaylistSource): String {
        val id = source.providerId ?: return source.address
        val provider = list().providers.firstOrNull { it.id == id } ?: return source.address
        return moveXtreamPlaylist(source.address, provider.server) ?: source.address
    }
}

private fun downloadDirectory(): String {
    val connection = URL(directoryUrl).openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5_000
        connection.readTimeout = 8_000
        connection.useCaches = false
        if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException()
        return connection.inputStream.buffered().use { stream ->
            val body = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (body.size() + count > maxBodyBytes) throw IOException()
                body.write(buffer, 0, count)
            }
            body.toString(Charsets.UTF_8.name())
        }
    } finally {
        connection.disconnect()
    }
}

private fun parseEnvelope(body: String): ProviderEnvelope? = try {
    val json = JSONObject(body)
    val version = json.getInt("schemaVersion")
    val revision = json.getLong("revision")
    val active = json.getJSONArray("providers")
    val retired = json.optJSONArray("retiredProviders") ?: JSONArray()
    require(version in 1..2 && revision >= 0 && active.length() <= 100 && retired.length() <= 1_000)
    val ids = mutableSetOf<String>()
    val names = mutableSetOf<String>()
    val owners = mutableMapOf<String, String>()
    fun readRows(rows: JSONArray, activeRow: Boolean): List<XtreamProvider> =
        List(rows.length()) { index ->
            val entry = rows.getJSONObject(index)
            val id = entry.getString("id")
            val name = entry.getString("name").trim()
            require(providerIdPattern.matches(id) && ids.add(id) && name.isNotEmpty() && name.length <= 80)
            if (activeRow) require(names.add(name.lowercase(Locale.ROOT)))
            fun validate(address: String): String {
                val parsed = httpPlaylistUri(address)?.takeIf { it.rawQuery == null }
                    ?.toASCIIString()?.trimEnd('/') ?: throw IllegalArgumentException()
                require(owners.putIfAbsent(parsed, id).let { it == null || it == id })
                return parsed
            }
            val server = validate(entry.getString("serverURL"))
            val previous = entry.getJSONArray("previousURLs")
            for (i in 0 until previous.length()) validate(previous.getString(i))
            XtreamProvider(id, name, server, activeRow && entry.getBoolean("enabled"))
        }
    val providers = readRows(active, true) + readRows(retired, false)
    require(version != 1 || (retired.length() == 0 && ids == legacyProviderIds))
    ProviderEnvelope(revision, providers)
} catch (_: JSONException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

internal fun moveXtreamPlaylist(address: String, server: String): String? {
    val uri = httpPlaylistUri(address) ?: return null
    val base = httpPlaylistUri(server)?.takeIf { it.rawQuery == null } ?: return null
    if (!uri.rawPath.endsWith("/get.php") || (uri.scheme.equals("https", ignoreCase = true) && !base.scheme.equals("https", ignoreCase = true))) return null
    val query = uri.rawQuery ?: return null
    return "${base.toASCIIString().trimEnd('/')}/get.php?$query"
}
