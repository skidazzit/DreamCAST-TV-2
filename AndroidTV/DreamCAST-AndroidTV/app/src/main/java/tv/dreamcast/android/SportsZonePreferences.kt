package tv.dreamcast.android

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.stringPreferencesKey
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.sportsStore by preferencesDataStore("sports_zone")
private val apiKeyCiphertext = stringPreferencesKey("api_key_ciphertext")
private val youtubeKeyCiphertext = stringPreferencesKey("youtube_key_ciphertext")
private const val youtubeKeyAlias = "dreamcast.youtube.v1"
internal fun validYoutubeKey(value: String) = value.trim().matches(Regex("[A-Za-z0-9_-]{20,128}"))
private const val sportsKeyAlias = "dreamcast.sportsdb.v1"
private const val nonceSize = 12
private val sportsApiKeyPattern = Regex("[A-Za-z0-9]{4,128}")

internal fun validSportsApiKey(value: String): Boolean = sportsApiKeyPattern.matches(value.trim())

private val sportsKey = stringSetPreferencesKey("followed_sports")
internal val defaultSports = listOf("Soccer", "Basketball", "American Football", "Tennis", "Motorsport", "Ice Hockey", "Cricket")
private val initiallyFollowed = defaultSports.take(3).toSet()

private fun leagueKey(sport: String) = stringSetPreferencesKey("leagues:$sport")

internal class SportsZonePreferences(context: Context) {
    private val store = context.applicationContext.sportsStore
    val settings = store.data.catch { failure ->
        if (failure is IOException) emit(emptyPreferences()) else throw failure
    }.map { values ->
        SportsZoneSettings(
            followed = values[sportsKey] ?: initiallyFollowed,
            leagues = values.asMap().keys.filter { it.name.startsWith("leagues:") }.associate { key ->
                val sport = key.name.removePrefix("leagues:")
                sport to values[leagueKey(sport)].orEmpty()
            }
        )
    }

    val personalApiKey = keyFlow(apiKeyCiphertext, sportsKeyAlias, ::validSportsApiKey)
    val youtubeApiKey = keyFlow(youtubeKeyCiphertext, youtubeKeyAlias, ::validYoutubeKey)

    private fun keyFlow(storageKey: androidx.datastore.preferences.core.Preferences.Key<String>, alias: String, valid: (String) -> Boolean) = store.data.catch { failure ->
        if (failure is IOException) emit(emptyPreferences()) else throw failure
    }.map { it[storageKey] }.distinctUntilChanged().map { encrypted ->
        if (encrypted == null) null else try {
            val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey(alias), GCMParameterSpec(128, bytes, 0, nonceSize))
            cipher.doFinal(bytes, nonceSize, bytes.size - nonceSize).toString(Charsets.UTF_8)
                .takeIf(valid)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: ProviderException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }.flowOn(Dispatchers.IO)

    suspend fun savePersonalApiKey(value: String?) = saveKey(value, apiKeyCiphertext, sportsKeyAlias, ::validSportsApiKey)
    suspend fun saveYoutubeApiKey(value: String?) = saveKey(value, youtubeKeyCiphertext, youtubeKeyAlias, ::validYoutubeKey)

    private suspend fun saveKey(value: String?, storageKey: androidx.datastore.preferences.core.Preferences.Key<String>, alias: String, valid: (String) -> Boolean) {
        withContext(Dispatchers.IO) {
            val encrypted = value?.trim()?.let { key ->
                require(valid(key))
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, encryptionKey(alias))
                Base64.encodeToString(cipher.iv + cipher.doFinal(key.toByteArray()), Base64.NO_WRAP)
            }
            store.edit {
                if (encrypted == null) it.remove(storageKey) else it[storageKey] = encrypted
            }
        }
    }

    suspend fun restoreSettings(settings: SportsZoneSettings) {
        store.edit { values ->
            values[sportsKey] = settings.followed
            values.asMap().keys.map { it.name }.filter { it.startsWith("leagues:") }.forEach {
                values.remove(leagueKey(it.removePrefix("leagues:")))
            }
            settings.leagues.forEach { (sport, leagues) -> values[leagueKey(sport)] = leagues }
        }
    }

    suspend fun updateSports(change: (Set<String>) -> Set<String>) {
        store.edit { it[sportsKey] = change(it[sportsKey] ?: initiallyFollowed) }
    }

    suspend fun updateLeagues(sport: String, available: Set<String>, change: (Set<String>) -> Set<String>) {
        store.edit {
            val key = leagueKey(sport)
            it[key] = change(it[key] ?: available)
        }
    }

    suspend fun followAllLeagues(sport: String) {
        store.edit { it.remove(leagueKey(sport)) }
    }
}

internal data class SportsZoneSettings(
    val followed: Set<String> = initiallyFollowed,
    val leagues: Map<String, Set<String>> = emptyMap()
) {
    fun includes(event: SportsEvent): Boolean = event.sport in followed &&
        leagues[event.sport]?.contains(event.league) != false
}
