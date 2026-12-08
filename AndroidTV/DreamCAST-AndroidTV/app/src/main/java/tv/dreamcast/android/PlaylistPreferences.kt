package tv.dreamcast.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.preferencesDataStore
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val Context.playlistDataStore by preferencesDataStore("playlist")
private val sourceKey = stringPreferencesKey("source_ciphertext")
private val sourceIdKey = stringPreferencesKey("source_id")
private val providerIdKey = stringPreferencesKey("provider_id")
private val nameKey = stringPreferencesKey("name")
private val lastLiveKey = stringPreferencesKey("last_live_id")
private val favoritesKey = stringSetPreferencesKey("favorite_live_ids")
private val appleFavoritesKey = stringSetPreferencesKey("pending_apple_live_ids")
internal const val maxChannelFavorites = 2_048
private const val keyAlias = "dreamcast.playlist.v1"
private const val keyStoreProvider = "AndroidKeyStore"
private const val ivSize = 12

internal data class PlaylistSource(val name: String, val address: String, val providerId: String? = null)
internal data class SavedPlaylist(val source: PlaylistSource, val lastLiveId: String?, val favoriteIds: Set<String>)
internal data class CachedPlaylist(val compressed: ByteArray, val guideAddress: String?)

internal fun parseAndCompressPlaylist(
    lines: Sequence<String>,
    defaultGroup: String,
    untitled: String,
    resolveGuide: (String?) -> String?
): Pair<List<Channel>, CachedPlaylist> {
    val iterator = lines.iterator()
    val remaining = iterator.asSequence()
    val header = remaining.take(20).toList()
    val guide = resolveGuide(m3uGuideUrl(header.joinToString("\n")))
    val compressed = ByteArrayOutputStream()
    val entries = DataOutputStream(GZIPOutputStream(compressed)).use { output ->
        output.writeUTF(guide.orEmpty())
        output.bufferedWriter().use { writer ->
            parseM3u((header.asSequence() + iterator.asSequence()).onEach { line ->
                writer.write(line)
                writer.newLine()
            }, defaultGroup, untitled)
        }
    }
    return entries to CachedPlaylist(compressed.toByteArray(), guide)
}

internal fun playbackId(address: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(address.toByteArray(Charsets.UTF_8))
    return buildString(digest.size * 2) {
        val digits = "0123456789abcdef"
        for (byte in digest) {
            val value = byte.toInt() and 0xff
            append(digits[value ushr 4])
            append(digits[value and 15])
        }
    }
}

internal class PlaylistPreferences(private val context: Context) {
    suspend fun read(): SavedPlaylist? = withContext(Dispatchers.IO) {
        val preferences = context.playlistDataStore.data.first()
        val encrypted = preferences[sourceKey] ?: return@withContext null
        val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
        require(bytes.size > ivSize + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, encryptionKey(createIfMissing = false), GCMParameterSpec(128, bytes, 0, ivSize))
        val address = cipher.doFinal(bytes, ivSize, bytes.size - ivSize).toString(Charsets.UTF_8)
        SavedPlaylist(PlaylistSource(preferences[nameKey].orEmpty(), address, preferences[providerIdKey]), preferences[lastLiveKey], preferences[favoritesKey].orEmpty())
    }

    suspend fun save(
        source: PlaylistSource,
        restoredFavorites: Set<String>? = null,
        appleFavorites: Set<String> = emptySet()
    ) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, encryptionKey())
        val encrypted = cipher.iv + cipher.doFinal(source.address.toByteArray(Charsets.UTF_8))
        val id = playbackId(source.address)
        context.playlistDataStore.edit { preferences ->
            if (preferences[sourceIdKey] != id) {
                preferences.remove(lastLiveKey)
                preferences.remove(favoritesKey)
                preferences.remove(appleFavoritesKey)
            }
            if (restoredFavorites != null) {
                preferences[favoritesKey] = restoredFavorites
                preferences[appleFavoritesKey] = appleFavorites
            }
            preferences[sourceKey] = Base64.encodeToString(encrypted, Base64.NO_WRAP)
            preferences[sourceIdKey] = id
            preferences[nameKey] = source.name
            if (source.providerId == null) preferences.remove(providerIdKey)
            else preferences[providerIdKey] = source.providerId
        }
    }

    private val catalogFile = AtomicFile(File(context.noBackupFilesDir, "playlist-catalog.v1"))

    suspend fun readCatalog(
        source: PlaylistSource,
        defaultGroup: String,
        untitled: String
    ): Pair<List<Channel>, String?>? = withContext(Dispatchers.IO) {
        val bytes = synchronized(catalogFile) {
            if (catalogFile.baseFile.exists()) catalogFile.readFully() else null
        } ?: return@withContext null
        require(bytes.size > ivSize + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, encryptionKey(createIfMissing = false), GCMParameterSpec(128, bytes, 0, ivSize))
        cipher.updateAAD(playbackId(source.address).toByteArray(Charsets.UTF_8))
        val compressed = cipher.doFinal(bytes, ivSize, bytes.size - ivSize)
        DataInputStream(GZIPInputStream(compressed.inputStream())).use { input ->
            val guide = input.readUTF().ifEmpty { null }
            parseM3u(input.bufferedReader().lineSequence(), defaultGroup, untitled) to guide
        }
    }

    suspend fun saveCatalog(source: PlaylistSource, cached: CachedPlaylist) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, encryptionKey())
        cipher.updateAAD(playbackId(source.address).toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(cached.compressed)
        synchronized(catalogFile) {
            val output = catalogFile.startWrite()
            try {
                output.write(cipher.iv)
                output.write(encrypted)
                catalogFile.finishWrite(output)
            } catch (failure: java.io.IOException) {
                catalogFile.failWrite(output)
                throw failure
            }
        }
    }

    private val guideFile = AtomicFile(File(context.noBackupFilesDir, "programme-guide.v1"))

    suspend fun readGuide(source: PlaylistSource, guideAddress: String): Map<String, List<Programme>> =
        withContext(Dispatchers.IO) {
            val cutoff = Instant.now().minus(2, ChronoUnit.HOURS)
            synchronized(guideFile) {
                try {
                    DataInputStream(guideFile.openRead().buffered()).use { input ->
                        if (input.readUTF() != playbackId(source.address) ||
                            input.readUTF() != playbackId(guideAddress)
                        ) return@use emptyMap()
                        buildMap {
                            repeat(input.readInt()) {
                                val id = input.readUTF()
                                val entries = buildList {
                                    repeat(input.readInt()) {
                                        val start = Instant.ofEpochSecond(input.readLong())
                                        val end = Instant.ofEpochSecond(input.readLong())
                                        val title = input.readUTF()
                                        val subtitle = input.readUTF()
                                        val description = input.readUTF()
                                        if (end > cutoff) add(Programme(title, start, end, subtitle, description))
                                    }
                                }
                                if (entries.isNotEmpty()) put(id, entries)
                            }
                        }
                    }
                } catch (_: IOException) {
                    emptyMap()
                }
            }
        }

    suspend fun saveGuide(source: PlaylistSource, guideAddress: String, guide: Map<String, List<Programme>>) =
        withContext(Dispatchers.IO) {
            synchronized(guideFile) {
                val file = guideFile.startWrite()
                try {
                    val output = DataOutputStream(file.buffered())
                    output.writeUTF(playbackId(source.address))
                    output.writeUTF(playbackId(guideAddress))
                    output.writeInt(guide.size)
                    for ((id, entries) in guide) {
                        output.writeUTF(id)
                        output.writeInt(entries.size)
                        for (entry in entries) {
                            output.writeLong(entry.start.epochSecond)
                            output.writeLong(entry.end.epochSecond)
                            // writeUTF supports up to 65,535 bytes, at most three per UTF-16 unit.
                            output.writeUTF(entry.title.take(21_845))
                            output.writeUTF(entry.subtitle.take(21_845))
                            output.writeUTF(entry.description.take(21_845))
                        }
                    }
                    output.flush()
                    guideFile.finishWrite(file)
                } catch (failure: IOException) {
                    guideFile.failWrite(file)
                    throw failure
                }
            }
        }

    suspend fun clearCatalog(): Boolean = withContext(Dispatchers.IO) {
        synchronized(guideFile) { guideFile.delete() }
        synchronized(catalogFile) {
            catalogFile.delete()
            !catalogFile.baseFile.exists()
        }
    }

    fun favorites(sourceAddress: String): kotlinx.coroutines.flow.Flow<Set<String>> {
        val sourceId = playbackId(sourceAddress)
        return context.playlistDataStore.data
            .catch { if (it is java.io.IOException) emit(emptyPreferences()) else throw it }
            .map { preferences ->
                if (preferences[sourceIdKey] == sourceId) preferences[favoritesKey].orEmpty() else emptySet()
            }
    }

    suspend fun matchAppleFavorites(source: PlaylistSource, channels: List<Channel>) = withContext(Dispatchers.Default) {
        val sourceId = playbackId(source.address)
        val snapshot = context.playlistDataStore.data.first()
        val pending = snapshot[appleFavoritesKey].orEmpty()
        if (snapshot[sourceIdKey] != sourceId || pending.isEmpty()) return@withContext
        val xtream = xtreamGuideAddress(source.address) != null
        val matches = channels.asSequence().filter { it.kind == MediaKind.Live }.mapNotNull { channel ->
            val identity = if (xtream) {
                httpPlaylistUri(channel.url)?.path?.substringAfterLast('/')?.substringBefore('.')
            } else {
                appleM3uChannelIdentity(channel.url)
            }
            identity?.takeIf { it in pending }?.let { it to playbackId(channel.url) }
        }.toList()
        if (matches.isEmpty()) return@withContext
        context.playlistDataStore.edit { values ->
            if (values[sourceIdKey] == sourceId) {
                val current = values[appleFavoritesKey].orEmpty()
                val accepted = matches.filter { it.first in current }
                values[favoritesKey] = (values[favoritesKey].orEmpty() + accepted.map { it.second })
                    .take(maxChannelFavorites).toSet()
                values[appleFavoritesKey] = current - accepted.map { it.first }.toSet()
            }
        }
    }

    suspend fun toggleFavorite(sourceAddress: String, channelId: String) {
        val sourceId = playbackId(sourceAddress)
        context.playlistDataStore.edit { preferences ->
            if (preferences[sourceIdKey] == sourceId) {
                val favorites = preferences[favoritesKey].orEmpty()
                if (channelId in favorites) preferences[favoritesKey] = favorites - channelId
                else if (favorites.size < maxChannelFavorites) preferences[favoritesKey] = favorites + channelId
            }
        }
    }

    suspend fun recordPlayback(sourceAddress: String, liveId: String?) {
        val id = playbackId(sourceAddress)
        context.playlistDataStore.edit { preferences ->
            if (preferences[sourceIdKey] == id) {
                if (liveId == null) preferences.remove(lastLiveKey) else preferences[lastLiveKey] = liveId
            }
        }
    }
}

internal fun appleM3uChannelIdentity(url: String): String {
    var hash = 0xcbf29ce484222325uL
    for (byte in url.toByteArray(Charsets.UTF_8)) {
        hash = (hash xor byte.toUByte().toULong()) * 0x100000001b3uL
    }
    return hash.toString(36)
}

@Synchronized
internal fun encryptionKey(alias: String = keyAlias, createIfMissing: Boolean = true): SecretKey {
    val keyStore = KeyStore.getInstance(keyStoreProvider).apply { load(null) }
    (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
    if (!createIfMissing) throw java.security.KeyStoreException("Playlist encryption key is unavailable")
    fun generateKey(bits: Int): SecretKey {
        val parameters = KeyGenParameterSpec.Builder(
            alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setKeySize(bits)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, keyStoreProvider)
            .apply { init(parameters) }.generateKey()
    }

    return try {
        generateKey(256)
    } catch (failure: Exception) {
        if (failure !is java.security.ProviderException &&
            failure !is java.security.InvalidAlgorithmParameterException
        ) throw failure
        if (keyStore.containsAlias(alias)) throw failure
        try {
            generateKey(128)
        } catch (fallbackFailure: java.security.GeneralSecurityException) {
            fallbackFailure.addSuppressed(failure)
            throw fallbackFailure
        } catch (fallbackFailure: java.security.ProviderException) {
            fallbackFailure.addSuppressed(failure)
            throw fallbackFailure
        }
    }
}
