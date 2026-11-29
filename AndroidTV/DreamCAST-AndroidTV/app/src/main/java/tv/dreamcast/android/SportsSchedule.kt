package tv.dreamcast.android

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

internal data class SportsEvent(
    val id: String,
    val name: String,
    val sport: String,
    val league: String,
    val date: String,
    val time: String,
    val status: String,
    val homeScore: String,
    val awayScore: String
) {
    val final: Boolean
        get() = status.trim().uppercase(Locale.ROOT) in finalStatuses
}

private val finalStatuses = setOf("FT", "AET", "PEN", "FINAL", "FINISHED", "MATCH FINISHED", "AFTER PENALTIES", "AP")

internal class SportsSchedule {
    suspend fun events(date: LocalDate): List<SportsEvent> =
        rows("eventsday.php?d=$date", "events").mapNotNull { row ->
            val id = row.field("idEvent")
            val name = row.field("strEvent")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            SportsEvent(
                id = id,
                name = name,
                sport = row.field("strSport"),
                league = row.field("strLeague"),
                date = row.field("dateEvent").ifBlank { date.toString() },
                time = row.field("strTime"),
                status = row.field("strStatus"),
                homeScore = row.field("intHomeScore"),
                awayScore = row.field("intAwayScore")
            )
        }.sortedWith(compareBy({ it.date }, { it.time }, { it.name }))
            .groupBy { it.id }.values.map { group -> group.firstOrNull { it.final } ?: group.first() }

    suspend fun broadcasters(eventId: String): List<String> {
        val id = URLEncoder.encode(eventId, Charsets.UTF_8.name())
        return rows("lookuptv.php?id=$id", "tvevent")
            .map { it.field("strChannel") }.filter(String::isNotBlank).distinctBy(::networkTokens)
    }

    private suspend fun rows(request: String, key: String): List<JSONObject> = withContext(Dispatchers.IO) {
        val connection = URL("https://www.thesportsdb.com/api/v1/json/123/$request")
            .openConnection() as HttpURLConnection
        try {
            connection.useCaches = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            val payload = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            val list = payload.optJSONArray(key) ?: if (payload.has(key) && payload.isNull(key)) {
                JSONArray()
            } else {
                throw org.json.JSONException("Unexpected sports response")
            }
            List(list.length()) { list.optJSONObject(it) }.filterNotNull()
        } finally {
            connection.disconnect()
        }
    }
}

private fun JSONObject.field(key: String) = if (isNull(key)) "" else optString(key).trim()

private val feedLabels = """
    sd hd fhd fullhd uhd 4k 8k hdr hdr10 480p 576p 720p 1080p 2160p 720 1080 2160
    avc hevc h264 h265 50fps 60fps backup bkp alt raw uhd50 hd50 hdrip mpeg4 mpeg2 hfr 1080i 50hz 60hz
""".trim().split(Regex("""\s+""")).toSet()
private val regionLabels = """
    us usa uk gb ca au de fr it es pt br nl mx eu latam at ch ro lv bg hr rs
    germany deutschland romania bulgaria latvia croatia serbia
""".trim().split(Regex("""\s+""")).toSet()
private val diacritics = Regex("""\p{M}+""")
private val separators = Regex("""[^\p{L}\p{N}]+""")
private val networkNumber = Regex("""^(\p{L}{2,})(\d{1,2})$""")

private fun networkTokens(value: String): List<String> =
    Normalizer.normalize(value, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
        .replace(diacritics, "").replace("+", " plus ")
        .replace("h.264", "h264").replace("h.265", "h265")
        .replace("50 fps", "50fps").replace("60 fps", "60fps")
        .split(separators).filter(String::isNotEmpty).flatMap { word ->
            val match = if (word in feedLabels) null else networkNumber.matchEntire(word)
            match?.groupValues?.drop(1) ?: listOf(word)
        }

private fun networkName(tokens: List<String>) = tokens
    .dropWhile { it in feedLabels || it in regionLabels }
    .dropLastWhile { it in feedLabels || it in regionLabels }
    .map { if (it == "sports") "sport" else it }

private fun oneLetterEdit(first: String, second: String): Boolean {
    if (minOf(first.length, second.length) < 5 || !first.all(Char::isLetter) || !second.all(Char::isLetter)) return false
    if (first.length == second.length) return first.zip(second).count { (a, b) -> a != b } == 1
    val (shorter, longer) = if (first.length < second.length) first to second else second to first
    if (longer.length != shorter.length + 1) return false
    val prefix = shorter.zip(longer).takeWhile { (a, b) -> a == b }.size
    return shorter.drop(prefix) == longer.drop(prefix + 1)
}

internal fun matchingBroadcastChannels(broadcasters: List<String>, channels: List<Channel>): List<Channel> {
    val networks = broadcasters.map { networkTokens(it) }.map { it to networkName(it) }
        .filter { (_, name) -> name.isNotEmpty() }
    return channels.mapNotNull { channel ->
        val tokens = networkTokens(channel.name)
        val candidate = networkName(tokens)
        val score = networks.maxOfOrNull { (expectedTokens, expected) ->
            when {
                tokens == expectedTokens -> 100
                candidate == expected -> 75
                candidate.joinToString("") == expected.joinToString("") -> 55
                candidate.size == expected.size &&
                    candidate.zip(expected).filter { (a, b) -> a != b }.singleOrNull()
                        ?.let { (a, b) -> oneLetterEdit(a, b) } == true -> 55
                else -> 0
            }
        } ?: 0
        if (score > 0) channel to score else null
    }.sortedWith(compareByDescending<Pair<Channel, Int>> { it.second }.thenBy { it.first.name })
        .map { it.first }
}
