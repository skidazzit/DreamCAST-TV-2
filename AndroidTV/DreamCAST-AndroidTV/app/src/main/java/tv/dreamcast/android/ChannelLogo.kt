package tv.dreamcast.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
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
internal fun ChannelLogo(
    url: String?,
    modifier: Modifier = Modifier,
    showBackground: Boolean = true,
    fallbackIcon: ImageVector = Icons.Default.LiveTv,
    onSwatch: ((Color?) -> Unit)? = null
) {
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
    val reportSwatch by rememberUpdatedState(onSwatch)
    LaunchedEffect(bitmap, onSwatch != null) {
        if (reportSwatch != null) {
            val swatch = bitmap?.let { withContext(Dispatchers.Default) { badgeSwatch(it) } }
            reportSwatch?.invoke(swatch)
        }
    }
    Box(
        if (showBackground) {
            modifier.background(LocalTvPalette.current.midnight.copy(alpha = .72f), RoundedCornerShape(7.dp)).padding(3.dp)
        } else modifier,
        contentAlignment = Alignment.Center
    ) {
        val logo = bitmap
        if (logo != null) {
            Image(logo.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Icon(fallbackIcon, contentDescription = null, tint = TextGrey, modifier = Modifier.fillMaxSize().padding(2.dp))
        }
    }
}

private fun badgeSwatch(bitmap: Bitmap): Color? {
    val hueWeights = FloatArray(12)
    val reds = FloatArray(12)
    val greens = FloatArray(12)
    val blues = FloatArray(12)
    val hsv = FloatArray(3)
    var opacity = 0
    var brightness = 0f
    for (y in 0 until bitmap.height step (bitmap.height / 24).coerceAtLeast(1)) {
        for (x in 0 until bitmap.width step (bitmap.width / 24).coerceAtLeast(1)) {
            val pixel = bitmap.getPixel(x, y)
            if (AndroidColor.alpha(pixel) < 190) continue
            AndroidColor.colorToHSV(pixel, hsv)
            opacity++
            brightness += hsv[2]
            // Transparent edges, highlights and outlines should not drown out the team hue.
            if (hsv[1] < .24f || hsv[2] < .20f) continue
            val bucket = ((hsv[0] + 15f).toInt() / 30) % 12
            val weight = hsv[1] * hsv[2]
            hueWeights[bucket] += weight
            reds[bucket] += AndroidColor.red(pixel) * weight
            greens[bucket] += AndroidColor.green(pixel) * weight
            blues[bucket] += AndroidColor.blue(pixel) * weight
        }
    }
    if (opacity == 0) return null
    val bucket = hueWeights.indices.maxBy { hueWeights[it] }
    val weight = hueWeights[bucket]
    if (weight < opacity * .025f) {
        val gray = (brightness / opacity).coerceIn(.17f, .65f)
        return Color(gray, gray, gray)
    }
    return Color(reds[bucket] / (weight * 255f), greens[bucket] / (weight * 255f), blues[bucket] / (weight * 255f))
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
