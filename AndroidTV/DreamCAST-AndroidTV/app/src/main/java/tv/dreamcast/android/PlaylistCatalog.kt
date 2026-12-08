package tv.dreamcast.android

import java.util.Locale

internal data class Episode(val series: String, val season: Int, val number: Int)
internal enum class MediaKind { Live, Movie, Series }

internal data class Channel(
    val name: String,
    val url: String,
    val group: String,
    val kind: MediaKind,
    val episode: Episode?,
    val guideId: String? = null,
    val logoUrl: String? = null
)

private val attributes = Regex("""([\w-]+)\s*=\s*"([^"]*)"""")
internal fun m3uGuideUrl(text: String): String? =
    text.lineSequence().take(20).map { it.trim().trimStart('\uFEFF') }
        .firstOrNull { it.startsWith("#EXTM3U", ignoreCase = true) }
        ?.let { header ->
            attributes.findAll(header).firstOrNull {
                it.groupValues[1].lowercase(Locale.ROOT) in setOf("x-tvg-url", "url-tvg", "tvg-url")
            }?.groupValues?.get(2)?.substringBefore(',')?.trim()?.takeIf(String::isNotEmpty)
        }

private fun titleSeparator(line: String): Int {
    var quoted = false
    for ((index, character) in line.withIndex()) {
        if (character == '"') quoted = !quoted
        if (character == ',' && !quoted) return index
    }
    return -1
}
private val episodeToken = Regex("""\b(?:S(\d{1,3})\s*E(\d{1,4})|(\d{1,3})x(\d{1,4}))\b""", RegexOption.IGNORE_CASE)
private val vodExtensions = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg")
private val livePaths = listOf("/channel/", "/live/", "/stream/")
private val vodTypes = setOf("video", "movie", "vod")

internal fun parseM3u(text: String, defaultGroup: String, untitled: String): List<Channel> =
    parseM3u(text.lineSequence(), defaultGroup, untitled)

internal fun parseM3u(lines: Sequence<String>, defaultGroup: String, untitled: String): List<Channel> {
    val result = LinkedHashMap<String, Channel>()
    var name: String? = null
    var type: String? = null
    var group: String? = null
    var extendedGroup: String? = null
    var guideId: String? = null
    var logoUrl: String? = null

    for (raw in lines) {
        val line = raw.trim().trimStart('\uFEFF')
        when {
            line.startsWith("#EXTINF:", ignoreCase = true) -> {
                val fields = line.substringAfter(':')
                val separator = titleSeparator(fields)
                val metadata = if (separator < 0) fields else fields.substring(0, separator)
                val tags = attributes.findAll(metadata).associate {
                    it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues[2]
                }
                name = fields.takeIf { separator >= 0 }?.substring(separator + 1)
                    ?.trim()?.takeIf(String::isNotEmpty) ?: tags["tvg-name"]
                type = tags["type"] ?: tags["tvg-type"]
                group = tags["group-title"]
                guideId = tags["tvg-id"]?.trim()?.takeIf(String::isNotEmpty)
                logoUrl = tags["tvg-logo"]?.let(::httpPlaylistUri)?.toASCIIString()
            }
            line.startsWith("#EXTGRP:", ignoreCase = true) -> extendedGroup = line.substringAfter(':').trim()
            line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true) -> {
                val title = name?.takeIf(String::isNotBlank) ?: untitled
                val category = group?.takeIf(String::isNotBlank)
                    ?: extendedGroup?.takeIf(String::isNotBlank) ?: defaultGroup
                val episodeMatch = episodeToken.find(title)
                val episode = episodeMatch?.let { match ->
                    val bare = match.groups[3] != null
                    val season = (match.groups[1] ?: match.groups[3])?.value?.toIntOrNull()
                    val number = (match.groups[2] ?: match.groups[4])?.value?.toIntOrNull()
                    val series = title.substring(0, match.range.first).trim { it.isWhitespace() || it in "-–—·:|." }
                    if (season != null && number != null && (!bare || season <= 100) && series.isNotEmpty()) {
                        Episode(series, season, number)
                    } else null
                }
                val path = line.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
                    .substringAfter("://").substringAfter('/', "").let { "/$it" }
                val filename = path.substringAfterLast('/')
                val kind = when {
                    episode != null -> MediaKind.Series
                    type?.trim()?.lowercase(Locale.ROOT) in vodTypes -> MediaKind.Movie
                    "/movie/" in path || "/series/" in path -> MediaKind.Movie
                    livePaths.any { it in path } || filename.startsWith("index.") -> MediaKind.Live
                    filename.substringAfterLast('.', "") in vodExtensions -> MediaKind.Movie
                    else -> MediaKind.Live
                }
                result.putIfAbsent(line, Channel(title, line, category, kind, episode, guideId, logoUrl))
                name = null
                type = null
                group = null
                extendedGroup = null
                guideId = null
                logoUrl = null
            }
        }
    }
    return result.values.toList()
}
