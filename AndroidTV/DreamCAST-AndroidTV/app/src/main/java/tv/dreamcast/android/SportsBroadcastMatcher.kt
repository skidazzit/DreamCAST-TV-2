package tv.dreamcast.android

import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.LocalTime
import java.time.OffsetTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.util.Locale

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

private fun words(value: String): List<String> =
    Normalizer.normalize(value, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
        .replace(diacritics, "").split(separators).filter(String::isNotEmpty)

internal fun networkTokens(value: String): List<String> =
    words(Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace("+", " plus ")
        .replace("h.264", "h264").replace("h.265", "h265")
        .replace("50 fps", "50fps").replace("60 fps", "60fps")
    ).flatMap { word ->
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

internal fun SportsEvent.kickoffInstant(): Instant? {
    if (status.equals("TBD", ignoreCase = true)) return null
    if (timestamp.isNotBlank()) {
        val dateTime = timestamp.replace(' ', 'T')
        try {
            return OffsetDateTime.parse(dateTime).toInstant()
        } catch (_: DateTimeParseException) {
            try {
                return LocalDateTime.parse(dateTime).toInstant(ZoneOffset.UTC)
            } catch (_: DateTimeParseException) {
                // Fall back to the split UTC date and time fields.
            }
        }
    }
    if (time.isBlank()) return null
    return try {
        val kickoff = try {
            OffsetTime.parse(time)
        } catch (_: DateTimeParseException) {
            LocalTime.parse(time).atOffset(ZoneOffset.UTC)
        }
        kickoff.atDate(LocalDate.parse(date)).toInstant()
    } catch (_: DateTimeParseException) {
        null
    }
}

internal data class SportsGuideMatch(val channel: Channel, val programme: Programme, val score: Int)

private val genericTeamWords = setOf("afc", "ssc", "club", "calcio", "football", "fussball")

internal fun matchingSportsGuide(
    event: SportsEvent,
    channels: List<Channel>,
    programmes: Map<String, List<Programme>>
): List<SportsGuideMatch> {
    val kickoff = event.kickoffInstant() ?: return emptyList()
    fun tokens(name: String): Set<String> {
        val raw = words(name).filter { it.length >= 3 }
        return raw.filterNot { it in genericTeamWords }.ifEmpty { raw }.toSet()
    }
    val home = tokens(event.homeTeam)
    val away = tokens(event.awayTeam)
    if (home.isEmpty() || away.isEmpty()) return emptyList()
    val earliest = kickoff.minusSeconds(7200)
    val latest = kickoff.plusSeconds(1800)
    val byScore = compareByDescending<Pair<Programme, Int>> { it.second }
        .thenBy { Duration.between(it.first.start, kickoff).abs() }
    val byGuideId = mutableMapOf<String, Pair<Programme, Int>?>()
    return channels.mapNotNull { channel ->
        val id = channel.guideId ?: return@mapNotNull null
        if (id !in byGuideId) {
            byGuideId[id] = programmes[id].orEmpty().asSequence()
                .filter { it.start in earliest..latest }
                .mapNotNull { programme ->
                    val title = words(programme.title).toSet()
                    val subtitle = words(programme.subtitle).toSet()
                    val headline = title + subtitle
                    val all = headline + words(programme.description)
                    when {
                        matchesTeams(home, away, title) || matchesTeams(home, away, subtitle) -> programme to 3
                        matchesTeams(home, away, headline) -> programme to 2
                        matchesTeams(home, away, all) -> programme to 1
                        else -> null
                    }
                }.minWithOrNull(byScore)
        }
        byGuideId[id]?.let { (programme, score) -> SportsGuideMatch(channel, programme, score) }
    }.sortedWith(compareByDescending<SportsGuideMatch> { it.score }
        .thenBy { Duration.between(it.programme.start, kickoff).abs() }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.channel.name })
}

private fun matchesTeams(home: Set<String>, away: Set<String>, words: Set<String>): Boolean =
    home.any { it in words } && away.any { it in words } &&
        (home.any { it in words && it !in away } || away.any { it in words && it !in home })
