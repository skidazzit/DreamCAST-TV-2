package tv.dreamcast.android

import android.util.Xml
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.zip.GZIPInputStream
import org.xmlpull.v1.XmlPullParser

internal data class Programme(
    val title: String,
    val start: Instant,
    val end: Instant,
    val subtitle: String = "",
    val description: String = ""
)

internal fun readProgrammeGuide(url: URL, channelIds: Set<String>): Map<String, List<Programme>> {
    if (channelIds.isEmpty() || url.protocol !in setOf("http", "https")) return emptyMap()
    val connection = url.openConnection() as HttpURLConnection
    try {
        connection.useCaches = false
        connection.connectTimeout = 12_000
        connection.readTimeout = 18_000
        return connection.inputStream.buffered().use { stream ->
            stream.mark(2)
            val gzip = stream.read() == 0x1f && stream.read() == 0x8b
            stream.reset()
            if (gzip) GZIPInputStream(stream).use { parseGuide(it, channelIds) }
            else parseGuide(stream, channelIds)
        }
    } finally {
        connection.disconnect()
    }
}

private val localTime = DateTimeFormatter.ofPattern("uuuuMMddHHmmss")
private val offsetTime = DateTimeFormatter.ofPattern("uuuuMMddHHmmss xx")

private fun parseTime(value: String?): Instant? {
    if (value.isNullOrBlank()) return null
    return try {
        if (value.length == 14) LocalDateTime.parse(value, localTime).toInstant(ZoneOffset.UTC)
        else OffsetDateTime.parse(value, offsetTime).toInstant()
    } catch (_: DateTimeParseException) {
        null
    }
}

private fun parseGuide(input: InputStream, channelIds: Set<String>): Map<String, List<Programme>> {
    val parser = Xml.newPullParser()
    parser.setInput(input, null)
    val result = mutableMapOf<String, MutableList<Programme>>()
    val now = Instant.now()
    val earliest = now.minus(2, ChronoUnit.HOURS)
    val horizon = now.plus(2, ChronoUnit.DAYS)

    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType != XmlPullParser.START_TAG || parser.name != "programme") continue
        val id = parser.getAttributeValue(null, "channel")
        if (id !in channelIds) continue
        val start = parseTime(parser.getAttributeValue(null, "start")) ?: continue
        val end = parseTime(parser.getAttributeValue(null, "stop")) ?: continue
        if (end <= earliest || start >= end || start >= horizon) continue
        val depth = parser.depth
        var title = ""
        var subtitle = ""
        var description = ""
        var event = parser.next()
        while (event != XmlPullParser.END_DOCUMENT && parser.depth > depth) {
            if (event == XmlPullParser.START_TAG && parser.depth == depth + 1) {
                when (parser.name) {
                    "title" -> if (title.isBlank()) title = parser.nextText().trim()
                    "sub-title" -> if (subtitle.isBlank()) subtitle = parser.nextText().trim()
                    "desc" -> if (description.isBlank()) description = parser.nextText().trim()
                }
            }
            event = parser.next()
        }
        if (title.isNotEmpty()) {
            result.getOrPut(id) { mutableListOf() }.add(Programme(title, start, end, subtitle, description))
        }
    }
    return result.mapValues { (_, entries) -> entries.distinct().sortedBy(Programme::start) }
}
