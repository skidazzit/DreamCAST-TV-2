package tv.dreamcast.android

import com.dd.plist.BinaryPropertyListParser
import com.dd.plist.BinaryPropertyListWriter
import com.dd.plist.NSDictionary
import com.dd.plist.NSNumber
import com.dd.plist.NSObject
import com.dd.plist.NSString
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

internal const val maxPortableBackupBytes = 16_000_000
private const val nonceSize = 12
private const val saltSize = 16
private const val appleEpochMillis = 978_307_200_000L
private const val androidPayloadKey = "androidSettings"

internal data class PortableRestore(
    val json: String,
    val playlistName: String?,
    val appleFavorites: Set<String> = emptySet(),
    val skippedAppleFavorites: Boolean = false
)

internal object PortableBackup {
    fun encrypt(settings: String, password: String): ByteArray {
        require(password.codePointCount(0, password.length) >= 8)
        val android = JSONObject(settings)
        val playlists = JSONArray()
        android.optJSONObject("playlist")?.let { playlists.put(applePlaylist(it)) }
        val payload = JSONObject().put("preferences", applePreferences(android)).put("playlists", playlists)
            .put(androidPayloadKey, android)
        val random = SecureRandom()
        val salt = ByteArray(saltSize).also(random::nextBytes)
        val nonce = ByteArray(nonceSize).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce)
        val sealed = nonce + cipher.doFinal(payload.toString().toByteArray(Charsets.UTF_8))
        return JSONObject().put("formatVersion", 2)
            .put("createdAt", (System.currentTimeMillis() - appleEpochMillis) / 1000.0)
            .put("preferences", JSONObject())
            .put("playlistSalt", Base64.getEncoder().encodeToString(salt))
            .put("encryptedPlaylists", Base64.getEncoder().encodeToString(sealed))
            .toString().toByteArray(Charsets.UTF_8)
    }

    fun decrypt(bytes: ByteArray, password: String, currentSettings: String): List<PortableRestore> {
        require(bytes.size <= maxPortableBackupBytes)
        val archive = JSONObject(bytes.toString(Charsets.UTF_8))
        if (archive.optString("format") == "dreamcast-android-tv-settings") {
            return listOf(PortableRestore(archive.toString(), archive.optJSONObject("playlist")?.optString("name")))
        }
        if (archive.getInt("formatVersion") == 1) {
            val android = appleSettings(currentSettings, archive.getJSONObject("preferences"))
            return listOf(PortableRestore(android.toString(), null))
        }
        require(archive.getInt("formatVersion") == 2)
        val salt = Base64.getDecoder().decode(archive.getString("playlistSalt"))
        val combined = Base64.getDecoder().decode(archive.getString("encryptedPlaylists"))
        require(salt.size == saltSize && combined.size > nonceSize + 16)
        val cipher = cipher(Cipher.DECRYPT_MODE, password, salt, combined.copyOf(nonceSize))
        val payload = JSONObject(cipher.doFinal(combined, nonceSize, combined.size - nonceSize).toString(Charsets.UTF_8))
        payload.optJSONObject(androidPayloadKey)?.let { android ->
            return listOf(PortableRestore(android.toString(), android.optJSONObject("playlist")?.optString("name")))
        }

        val playlists = payload.getJSONArray("playlists")
        val settings = appleSettings(currentSettings, payload.getJSONObject("preferences"))
        if (playlists.length() == 0) return listOf(PortableRestore(settings.toString(), null))
        val live = payload.optJSONObject("viewingState")?.optJSONArray("live") ?: JSONArray()
        val favorites = (0 until live.length()).mapNotNull { index ->
            val item = live.getJSONObject(index)
            if (item.optBoolean("isFavorite")) item.optString("id").substringAfter("-live-", "") else null
        }.filter { it.matches(Regex("[a-z0-9]{1,32}")) }.take(maxChannelFavorites).toSet()
        return (0 until playlists.length()).mapNotNull { index ->
            val playlist = playlists.getJSONObject(index)
            val name = playlist.optString("name")
            val server = playlist.optString("serverURL")
            val xtream = playlist.optString("sourceTypeRaw").equals("xtream", ignoreCase = true)
            val address = when {
                xtream -> xtreamPlaylistAddress(server, playlist.optString("username"), playlist.optString("password"))
                playlist.optString("sourceTypeRaw").equals("m3u", ignoreCase = true) -> httpPlaylistUri(server)?.toASCIIString()
                else -> null
            } ?: return@mapNotNull null
            val android = JSONObject(settings.toString()).apply {
                put("playlist", JSONObject().put("name", name).put("address", address)
                    .put("providerId", playlist.optString("xtreamProviderID").takeIf { xtream && it.isNotBlank() })
                    .put("favoriteChannelIds", JSONArray()))
            }
            // Apple backup v2 has no playlist UUID in its connection records. With several
            // playlists, a channel ID suffix alone cannot identify its original playlist.
            PortableRestore(
                android.toString(), name, favorites.takeIf { playlists.length() == 1 }.orEmpty(),
                skippedAppleFavorites = playlists.length() > 1 && favorites.isNotEmpty()
            )
        }
    }

    private fun appleSettings(current: String, values: JSONObject): JSONObject = JSONObject(current).apply {
        remove("playlist")
        remove("guideContent")
        fun value(key: String): NSObject? {
            val encoded = values.optString(key)
            if (encoded.isEmpty() || encoded.length > 90_000) return null
            return runCatching {
                val bytes = Base64.getDecoder().decode(encoded)
                val dict = BinaryPropertyListParser.parse(bytes) as? NSDictionary
                dict?.objectForKey("value")
            }.getOrNull()
        }
        val appleStartup = value("dreamcast.tv.startupTab") as? NSString
        startupNames.entries.firstOrNull { it.value == appleStartup?.content }?.let { put("startup", it.key) }
        (value("dreamcast.tv.autoResumeLastChannel") as? NSNumber)?.let { put("resumeLive", it.boolValue()) }
        (value("dreamcast.tv.confirmExit") as? NSNumber)?.let { put("confirmExit", it.boolValue()) }

        val followed = value("sportFrameFollowedSportsV2") as? NSString
        val leagues = value("sportFrameLeagueSelectionsV2") as? NSString
        if (followed != null || leagues != null) {
            val sports = optJSONObject("sportsZone") ?: JSONObject()
            followed?.let { sports.put("followed", JSONArray(it.content.split('|').filter(String::isNotBlank))) }
            leagues?.let { sports.put("leagues", JSONObject(it.content)) }
            put("sportsZone", sports)
        }
    }

    private fun applePreferences(android: JSONObject): JSONObject = JSONObject().apply {
        fun add(key: String, value: NSObject) {
            val wrapper = NSDictionary().apply { put("value", value) }
            put(key, Base64.getEncoder().encodeToString(BinaryPropertyListWriter.writeToArray(wrapper)))
        }
        startupNames[android.optString("startup")]?.let { add("dreamcast.tv.startupTab", NSString(it)) }
        add("dreamcast.tv.autoResumeLastChannel", NSNumber(android.optBoolean("resumeLive", true)))
        add("dreamcast.tv.confirmExit", NSNumber(android.optBoolean("confirmExit", true)))
        android.optJSONObject("sportsZone")?.let { sports ->
            val followed = sports.getJSONArray("followed")
            add("sportFrameFollowedSportsV2", NSString((0 until followed.length()).joinToString("|") { followed.getString(it) }))
            add("sportFrameLeagueSelectionsV2", NSString(sports.getJSONObject("leagues").toString()))
        }
    }

    private val startupNames = mapOf("Live" to "liveTV", "Sports" to "sports", "Movies" to "movies", "Series" to "series")

    private fun applePlaylist(source: JSONObject): JSONObject {
        val address = source.getString("address")
        val uri = requireNotNull(httpPlaylistUri(address))
        val query = uri.rawQuery.orEmpty().split('&').mapNotNull { field ->
            val parts = field.split('=', limit = 2)
            if (parts.size == 2) parts[0] to URLDecoder.decode(parts[1], Charsets.UTF_8.name()) else null
        }.toMap()
        val isXtream = uri.path.endsWith("/get.php") && "username" in query && "password" in query
        return JSONObject().put("name", source.getString("name"))
            .put("serverURL", if (isXtream) address.substringBefore('?').removeSuffix("/get.php") else address)
            .put("xtreamProviderID", source.optString("providerId").takeIf { isXtream && it.isNotBlank() })
            .put("username", if (isXtream) query["username"].orEmpty() else "")
            .put("password", if (isXtream) query["password"].orEmpty() else "")
            .put("sourceTypeRaw", if (isXtream) "xtream" else "m3u")
            .put("streamFormatRaw", "automatic").put("syncEnabled", true)
            .put("hiddenTabsRaw", "").put("combinedTypesRaw", "")
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, 210_000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            }
        } finally {
            key.fill(0)
        }
    }
}
