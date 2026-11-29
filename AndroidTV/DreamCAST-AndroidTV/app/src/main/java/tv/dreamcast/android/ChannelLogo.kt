package tv.dreamcast.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val channelLogos = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

internal fun clearChannelLogoCache() = channelLogos.evictAll()

@Composable
internal fun ChannelLogo(url: String?, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(url?.let(channelLogos::get), url) {
        value = if (url == null) null else channelLogos.get(url) ?: withContext(Dispatchers.IO) {
            try {
                loadLogo(url)?.also { channelLogos.put(url, it) }
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
    Box(
        modifier.background(LocalTvPalette.current.midnight.copy(alpha = .72f), RoundedCornerShape(7.dp)).padding(3.dp),
        contentAlignment = Alignment.Center
    ) {
        val logo = bitmap
        if (logo != null) {
            Image(logo.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Icon(Icons.Default.LiveTv, contentDescription = null, tint = TextGrey, modifier = Modifier.fillMaxSize().padding(2.dp))
        }
    }
}

private fun loadLogo(address: String): Bitmap? {
    val connection = URL(address).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 4_000
        connection.readTimeout = 4_000
        val data = connection.inputStream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > 512 * 1024) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192) return null
        var factor = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / factor > 192) factor *= 2
        return BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply {
            inSampleSize = factor
        })
    } finally {
        connection.disconnect()
    }
}
