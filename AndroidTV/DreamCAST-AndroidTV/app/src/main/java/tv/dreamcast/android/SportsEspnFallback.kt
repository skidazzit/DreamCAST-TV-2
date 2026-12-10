package tv.dreamcast.android

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Same allowlisted league mapping as the Apple clients. */
internal data class EspnLeague(val sport: String, val league: String) {
    companion object {
        fun map(name: String, sport: String): EspnLeague? {
            val mapping = when (espnName(name)) {
                "nba", "national basketball association" -> EspnLeague("basketball", "nba")
                "wnba", "w nba" -> EspnLeague("basketball", "wnba")
                "nfl", "national football league" -> EspnLeague("football", "nfl")
                "nhl", "national hockey league" -> EspnLeague("hockey", "nhl")
                "mlb", "major league baseball" -> EspnLeague("baseball", "mlb")
                "english premier league", "premier league" -> EspnLeague("soccer", "eng.1")
                "spanish la liga", "la liga" -> EspnLeague("soccer", "esp.1")
                "german bundesliga", "bundesliga" -> EspnLeague("soccer", "ger.1")
                "italian serie a", "serie a" -> EspnLeague("soccer", "ita.1")
                "french ligue 1", "ligue 1" -> EspnLeague("soccer", "fra.1")
                "major league soccer", "mls" -> EspnLeague("soccer", "usa.1")
                "uefa champions league" -> EspnLeague("soccer", "uefa.champions")
                "uefa europa league" -> EspnLeague("soccer", "uefa.europa")
                else -> return null
            }
            val accepted = when (mapping.sport) {
                "basketball" -> setOf("basketball")
                "football" -> setOf("american football", "football", "nfl")
                "hockey" -> setOf("ice hockey", "hockey")
                "baseball" -> setOf("baseball")
                else -> setOf("soccer", "association football")
            }
            val requested = espnName(sport)
            return mapping.takeIf { requested.isEmpty() || requested in accepted }
        }
    }
    val recordColumns: Boolean get() = sport in setOf("basketball", "baseball", "football")
}
private fun espnName(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

private fun JSONObject.value(key: String): String = if (isNull(key)) "" else optString(key).trim()
private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else List(length()) { optJSONObject(it) }.filterNotNull()
private fun JSONObject.logo(): String? {
    val value = value("logo").ifBlank { optJSONArray("logos").objects().firstOrNull()?.value("href").orEmpty() }
    return httpPlaylistUri(value)?.toASCIIString()
}
internal data class EspnMatch(val event: SportsEvent, val homeAliases: Set<String>, val awayAliases: Set<String>)

internal fun decodeEspnStandings(root: JSONObject, league: EspnLeague): List<SportsStanding> {
    val rows = mutableListOf<SportsStanding>()
    fun walk(group: JSONObject, path: String) {
        val name = group.value("name").ifBlank { group.value("abbreviation").ifBlank { path } }
        val before = rows.size
        group.optJSONArray("children").objects().forEach { walk(it, name) }
        if (rows.size > before) return
        val entries = group.optJSONObject("standings")?.optJSONArray("entries").objects()
        for ((index, entry) in entries.withIndex()) {
            val team = entry.optJSONObject("team") ?: continue
            val title = team.value("displayName").ifBlank { team.value("name") }
            if (title.isBlank()) continue
            val stats = entry.optJSONArray("stats").objects()
            fun stat(vararg names: String): String {
                val row = stats.firstOrNull {
                    it.value("name").lowercase(Locale.ROOT) in names ||
                        it.value("abbreviation").lowercase(Locale.ROOT) in names
                } ?: return ""
                return row.value("displayValue").ifBlank { row.value("value") }
            }
            val wins = stat("wins", "w")
            val losses = stat("losses", "l")
            val ties = if (league.sport == "hockey") stat("otlosses", "overtimelosses", "otl")
                else stat("ties", "draws", "d", "t")
            val played = stat("gamesplayed", "gp", "played").ifBlank {
                val w = wins.toIntOrNull()
                val l = losses.toIntOrNull()
                if (w == null || l == null) "" else (w + l + (ties.toIntOrNull() ?: 0)).toString()
            }
            rows += SportsStanding(title, team.logo(), name,
                stat("rank", "playoffseed", "seed").ifBlank { (index + 1).toString() },
                played, wins, ties, losses,
                if (league.recordColumns) stat("winpercent", "pct", "winpercentage")
                else stat("pointdifferential", "goaldifference", "gd", "diff"),
                if (league.recordColumns) stat("gamesbehind", "gb") else stat("points", "pts", "p"))
        }
    }
    walk(root, "League table")
    return rows.distinctBy { it.group to it.team }
        .sortedWith(compareBy({ it.group }, { it.rank.toIntOrNull() ?: Int.MAX_VALUE }))
}

internal fun decodeEspnMatches(root: JSONObject, route: SportsLeagueRoute): List<EspnMatch> =
    root.optJSONArray("events").objects().mapNotNull { item ->
        val id = item.value("id").takeIf { it.matches(Regex("[0-9]{1,20}")) } ?: return@mapNotNull null
        val start = try { OffsetDateTime.parse(item.value("date")).toInstant() }
            catch (_: java.time.format.DateTimeParseException) { return@mapNotNull null }
        val competition = item.optJSONArray("competitions").objects().firstOrNull() ?: return@mapNotNull null
        val competitors = competition.optJSONArray("competitors").objects()
        val home = competitors.firstOrNull { it.value("homeAway") == "home" } ?: return@mapNotNull null
        val away = competitors.firstOrNull { it.value("homeAway") == "away" } ?: return@mapNotNull null
        val homeTeam = home.optJSONObject("team") ?: return@mapNotNull null
        val awayTeam = away.optJSONObject("team") ?: return@mapNotNull null
        val homeName = homeTeam.value("displayName").ifBlank { homeTeam.value("shortDisplayName") }
        val awayName = awayTeam.value("displayName").ifBlank { awayTeam.value("shortDisplayName") }
        if (homeName.isBlank() || awayName.isBlank()) return@mapNotNull null
        val type = (item.optJSONObject("status") ?: competition.optJSONObject("status"))
            ?.optJSONObject("type") ?: return@mapNotNull null
        val description = (type.value("name") + " " + type.value("description") + " " + type.value("shortDetail")).lowercase(Locale.ROOT)
        if (listOf("postpon", "cancel", "suspend", "abandon", "delayed").any { it in description }) return@mapNotNull null
        val status = when (type.value("state")) {
            "in" -> "LIVE"
            "pre" -> "NS"
            else -> return@mapNotNull null
        }
        fun aliases(team: JSONObject, name: String): Set<String> =
            (listOf(name) + listOf("displayName", "shortDisplayName", "name").map { team.value(it) })
                .map(::espnName).filter(String::isNotBlank).toSet()
        EspnMatch(SportsEvent(
            id = "espn:" + id, name = homeName + " vs " + awayName, sport = route.sport, league = route.name,
            date = start.atOffset(ZoneOffset.UTC).toLocalDate().toString(), time = "", status = status,
            homeScore = if (status == "LIVE") home.value("score") else "",
            awayScore = if (status == "LIVE") away.value("score") else "",
            homeTeam = homeName, awayTeam = awayName, homeBadge = homeTeam.logo(), awayBadge = awayTeam.logo(),
            leagueBadge = route.badge, timestamp = start.toString(), leagueId = route.id
        ), aliases(homeTeam, homeName), aliases(awayTeam, awayName))
    }

internal fun missingEspnFixtures(shared: List<SportsEvent>, espn: List<EspnMatch>): List<SportsEvent> =
    espn.filterNot { match ->
        val start = match.event.kickoffInstant() ?: return@filterNot true
        shared.any { original ->
            val kickoff = original.kickoffInstant() ?: return@any false
            espnName(original.homeTeam) in match.homeAliases && espnName(original.awayTeam) in match.awayAliases &&
                abs(kickoff.epochSecond - start.epochSecond) < 4 * 3600
        }
    }.map { it.event }.distinctBy { it.id }

internal data class LeagueTableChoice(val rows: List<SportsStanding>, val source: String)
internal fun chooseLeagueTable(shared: List<SportsStanding>, fallback: List<SportsStanding>): LeagueTableChoice =
    if (fallback.size > shared.size) LeagueTableChoice(fallback, "ESPN") else LeagueTableChoice(shared, "DreamCAST")

/** Unofficial read-only ESPN site endpoints, cached to limit requests. */
internal object AndroidEspnFallback {
    private data class Cached(val data: JSONObject?, val until: Instant)
    private val cache = LinkedHashMap<String, Cached>()
    private suspend fun get(path: String, ttl: Long): JSONObject? = withContext(Dispatchers.IO) {
        synchronized(cache) { cache[path]?.takeIf { Instant.now() < it.until } }?.let { return@withContext it.data }
        ensureActive()
        val data = try {
            val connection = URL("https://site.api.espn.com" + path).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/json")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) null
                else connection.inputStream.bufferedReader().use { input ->
                    val text = StringBuilder()
                    val buffer = CharArray(4096)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (text.length + count > 4_000_000) throw IOException("ESPN response too large")
                        text.append(buffer, 0, count)
                    }
                    JSONObject(text.toString())
                }
            } finally { connection.disconnect() }
        } catch (_: IOException) { null } catch (_: JSONException) { null }
        ensureActive()
        synchronized(cache) {
            cache[path] = Cached(data, Instant.now().plusSeconds(if (data == null) 300 else ttl))
            while (cache.size > 128) cache.remove(cache.keys.first())
        }
        data
    }
    suspend fun standings(league: EspnLeague): List<SportsStanding> =
        get("/apis/v2/sports/" + league.sport + "/" + league.league + "/standings", 1800)
            ?.let { decodeEspnStandings(it, league) }.orEmpty()

    suspend fun matches(league: EspnLeague, route: SportsLeagueRoute): List<EspnMatch> {
        val today = LocalDate.now(ZoneOffset.UTC)
        val days = (-1L..7L).map { today.plusDays(it).format(DateTimeFormatter.BASIC_ISO_DATE) }
        val results = mutableListOf<EspnMatch>()
        for (batch in days.chunked(3)) {
            val group = coroutineScope {
                batch.map { day ->
                    async {
                        get("/apis/site/v2/sports/" + league.sport + "/" + league.league + "/scoreboard?dates=" + day + "&limit=250", 300)
                            ?.let { decodeEspnMatches(it, route) }.orEmpty()
                    }
                }.map { it.await() }
            }
            results += group.flatten()
        }
        return results.distinctBy { it.event.id }
    }
}
