package tv.dreamcast.android

import com.dd.plist.BinaryPropertyListWriter
import com.dd.plist.NSDictionary
import com.dd.plist.NSString
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PortableBackupTest {
    private val password = "backup passphrase 🔐"

    @Test
    fun roundTripKeepsAllAndroidSectionsInsideTheEncryptedPayload() {
        val android = JSONObject("""
            {"format":"dreamcast-android-tv-settings","version":2,"startup":"Sports",
             "playlist":{"name":"My IPTV","address":"https://example.com/get.php?username=demo&password=secret",
               "favoriteChannelIds":["${"a".repeat(64)}"]},
             "sportsZone":{"followed":["Soccer"],"leagues":{"Soccer":["MLS"]},"apiKey":"test-key"},
             "appearance":{"accent":"Dreamcast"},"clock":{"zone":"UTC"},"guideContent":{}}
        """.trimIndent())
        val bytes = PortableBackup.encrypt(android.toString(), password)
        val outer = JSONObject(bytes.toString(Charsets.UTF_8))
        assertEquals(2, outer.getInt("formatVersion"))
        assertEquals(0, outer.getJSONObject("preferences").length())
        assertFalse(bytes.toString(Charsets.UTF_8).contains("secret"))
        assertThrows(AEADBadTagException::class.java) { PortableBackup.decrypt(bytes, "wrong password", "{}") }
        val restored = PortableBackup.decrypt(bytes, password, "{}").single()
        assertEquals(android.toString(), JSONObject(restored.json).toString())
    }

    @Test
    fun readsAppleEnvelopeAndMatchesTheFavoriteIdSuffix() {
        fun plist(value: String): String {
            val wrapper = NSDictionary().apply { put("value", NSString(value)) }
            return Base64.getEncoder().encodeToString(BinaryPropertyListWriter.writeToArray(wrapper))
        }
        val apple = JSONObject()
            .put("preferences", JSONObject().put("sportFrameFollowedSportsV2", plist("Soccer|Basketball"))
                .put("sportFrameLeagueSelectionsV2", plist("""{"Soccer":["MLS"]}""")))
            .put("playlists", JSONArray().put(JSONObject()
                .put("sourceTypeRaw", "xtream").put("serverURL", "https://example.com")
                .put("name", "Apple TV lineup").put("username", "demo").put("password", "secret")))
            .put("viewingState", JSONObject().put("live", JSONArray().put(
                JSONObject().put("isFavorite", true).put("id", "68D05F07-AC3D-47FA-AA22-B32082D34466-live-42")
            )))
        val salt = ByteArray(16) { it.toByte() }
        val nonce = ByteArray(12) { (20 + it).toByte() }
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, 210_000, 256)).encoded
        val combined = nonce + Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            doFinal(apple.toString().toByteArray())
        }
        val encoder = Base64.getEncoder()
        val archive = JSONObject().put("formatVersion", 2)
            .put("playlistSalt", encoder.encodeToString(salt))
            .put("encryptedPlaylists", encoder.encodeToString(combined))
        val restored = PortableBackup.decrypt(archive.toString().toByteArray(), password,
            """{"sportsZone":{"followed":[],"leagues":{}}}""").single()
        assertEquals("Apple TV lineup", restored.playlistName)
        assertEquals(setOf("42"), restored.appleFavorites)
        val json = JSONObject(restored.json)
        assertEquals("https://example.com/get.php?username=demo&password=secret&type=m3u_plus&output=ts",
            json.getJSONObject("playlist").getString("address"))
        assertEquals("MLS", json.getJSONObject("sportsZone").getJSONObject("leagues").getJSONArray("Soccer").getString(0))
    }
}
