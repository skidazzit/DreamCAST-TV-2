package tv.dreamcast.android

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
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
    val awayScore: String,
    val homeTeam: String = "",
    val awayTeam: String = "",
    val homeBadge: String? = null,
    val awayBadge: String? = null,
    val leagueBadge: String? = null,
    val timestamp: String = "",
    val videoUrl: String? = null,
    val kickoffPassed: Boolean = false
) {
    val final: Boolean get() = phase == SportsPhase.Finished

    val phase: SportsPhase
        get() = when (status.trim().uppercase(Locale.ROOT)) {
            in finalStatuses -> SportsPhase.Finished
            in liveStatuses -> SportsPhase.Live
            in scheduledStatuses -> if (kickoffPassed) SportsPhase.AwaitingUpdate else SportsPhase.Upcoming
            else -> SportsPhase.Other
        }
}

internal enum class SportsPhase(val label: Int) {
    Live(R.string.sports_phase_live),
    AwaitingUpdate(R.string.sports_pending_live_status),
    Upcoming(R.string.sports_phase_upcoming),
    Finished(R.string.sports_phase_finished),
    Other(R.string.sports_phase_other)
}

private val finalStatuses = setOf(
    "FT", "FULL TIME", "AET", "AOT", "AFTER EXTRA TIME", "AFTER OVERTIME", "PEN", "AP",
    "FINAL", "FINISHED", "MATCH FINISHED", "ENDED", "COMPLETED", "AFTER PENALTIES", "FINAL/OT", "FINAL/SO"
)
private val liveStatuses = setOf(
    "LIVE", "IN PLAY", "IN PROGRESS", "1H", "2H", "HT", "ET", "HALF TIME", "HALFTIME",
    "FIRST HALF", "SECOND HALF", "Q1", "Q2", "Q3", "Q4", "OT", "P1", "P2", "P3", "BT", "P", "PT",
    "IN1", "IN2", "IN3", "IN4", "IN5", "IN6", "IN7", "IN8", "IN9",
    "S1", "S2", "S3", "S4", "S5"
)
private val scheduledStatuses = setOf("NS", "NOT STARTED", "SCHEDULED", "UPCOMING", "TBD", "TIME TBD")

internal data class SportsBroadcaster(val name: String, val logoUrl: String?)

internal class SportsSchedule(private val personalKey: String? = null) {
    private val proxyUrl = BuildConfig.SPORTSDB_PROXY_URL
    val hasPersonalKey: Boolean get() = personalKey != null
    val usesPremium: Boolean get() = hasPersonalKey || proxyUrl.isNotEmpty()

    suspend fun sports(): List<String> =
        rows("all_sports.php", "sports").map { it.field("strSport") }.filter(String::isNotBlank).distinct().sorted()

    suspend fun testConnection(): Boolean =
        if (usesPremium) rows("all/sports", key = null, v2 = true).isNotEmpty() else sports().isNotEmpty()

    suspend fun leagues(): Map<String, Set<String>> =
        rows("all_leagues.php", "leagues")
            .map { it.field("strSport") to it.field("strLeague") }
            .filter { (sport, league) -> sport.isNotBlank() && league.isNotBlank() }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, names) -> names.toSortedSet() }

    suspend fun events(
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        forceLiveRefresh: Boolean = false
    ): List<SportsEvent> {
        val fixtures = mutableListOf<SportsEvent>()
        for (utcDate in sportsScheduleUtcDates(date, zone)) {
            fixtures += utcEvents(utcDate).filter { it.fallsOn(date, zone) }
        }
        val today = LocalDate.now(zone)
        val updates = if (usesPremium && (forceLiveRefresh || date in today.minusDays(1)..today && fixtures.isNotEmpty())) {
            liveUpdates(forceLiveRefresh)
        } else {
            emptyMap()
        }
        return fixtures.groupBy { it.id }.values.map { group ->
            val fixture = group.firstOrNull { it.final } ?: group.first()
            fixture.withLiveUpdate(updates[fixture.id])
        }.sortedWith(compareBy({ it.kickoffInstant() == null }, { it.kickoffInstant() }, { it.name }))
    }

    private suspend fun liveUpdates(forceRefresh: Boolean): Map<String, SportsLiveUpdate> {
        val liveRows = try {
            rows("livescore/all", "livescore", v2 = true, forceRefresh = forceRefresh)
        } catch (error: java.io.IOException) {
            if (forceRefresh) throw error
            return emptyMap()
        } catch (error: org.json.JSONException) {
            if (forceRefresh) throw error
            return emptyMap()
        }
        return liveRows.mapNotNull { row ->
            val id = row.field("idEvent").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val status = confirmedSportsStatus(row.field("strStatus"), row.field("strProgress"))
                ?: return@mapNotNull null
            id to SportsLiveUpdate(status, row.field("intHomeScore"), row.field("intAwayScore"))
        }.toMap()
    }

    private suspend fun utcEvents(date: LocalDate): List<SportsEvent> =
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
                awayScore = row.field("intAwayScore"),
                homeTeam = row.field("strHomeTeam"),
                awayTeam = row.field("strAwayTeam"),
                homeBadge = row.artwork("strHomeTeamBadge"),
                awayBadge = row.artwork("strAwayTeamBadge"),
                leagueBadge = row.artwork("strLeagueBadge"),
                timestamp = row.field("strTimestamp"),
                videoUrl = row.field("strVideo").takeIf(String::isNotBlank)
            )
        }

    suspend fun broadcasters(eventId: String): List<SportsBroadcaster> {
        val id = URLEncoder.encode(eventId, Charsets.UTF_8.name())
        return rows("lookuptv.php?id=$id", "tvevent").mapNotNull { row ->
            val name = row.field("strChannel").takeIf(String::isNotBlank) ?: return@mapNotNull null
            SportsBroadcaster(name, httpPlaylistUri(row.field("strLogo"))?.toASCIIString())
        }.distinctBy { networkTokens(it.name) }
    }

    private suspend fun rows(
        request: String,
        key: String?,
        v2: Boolean = false,
        forceRefresh: Boolean = false
    ): List<JSONObject> =
        withContext(Dispatchers.IO) {
            val baseUrl = when {
                personalKey != null && v2 -> "https://www.thesportsdb.com/api/v2/json"
                personalKey != null -> "https://www.thesportsdb.com/api/v1/json/$personalKey"
                else -> proxyUrl.ifEmpty { "https://www.thesportsdb.com/api/v1/json/123" }
            }
            val connection = URL("$baseUrl/$request").openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                if (personalKey != null && v2) connection.setRequestProperty("X-API-KEY", personalKey)
                connection.useCaches = false
                if (forceRefresh) {
                    connection.setRequestProperty("Cache-Control", "no-cache")
                    if (personalKey == null) connection.setRequestProperty("X-DreamCAST-Refresh", "live-scores")
                }
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                val status = connection.responseCode
                if (status != HttpURLConnection.HTTP_OK) throw SportsDbHttpException(status)
                val payload = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                // The Premium endpoint's top-level array can use a different name from v1.
                val lists = if (key == null) {
                    payload.keys().asSequence().mapNotNull { payload.optJSONArray(it) }.toList()
                } else {
                    listOf(payload.optJSONArray(key) ?: if (payload.has(key) && payload.isNull(key)) {
                        JSONArray()
                    } else {
                        throw org.json.JSONException("Unexpected sports response")
                    })
                }
                lists.flatMap { list -> List(list.length()) { list.optJSONObject(it) }.filterNotNull() }
            } finally {
                connection.disconnect()
            }
        }
}

internal fun sportsScheduleUtcDates(date: LocalDate, zone: ZoneId): List<LocalDate> {
    val first = date.atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDate()
    val last = date.plusDays(1).atStartOfDay(zone).minusNanos(1).withZoneSameInstant(ZoneOffset.UTC).toLocalDate()
    return generateSequence(first) { previous -> previous.plusDays(1).takeIf { it <= last } }.toList()
}

internal fun SportsEvent.fallsOn(day: LocalDate, zone: ZoneId): Boolean =
    kickoffInstant()?.atZone(zone)?.toLocalDate()?.let { it == day } ?: (date == day.toString())

internal data class SportsLiveUpdate(val status: String, val homeScore: String, val awayScore: String)

internal fun SportsEvent.withLiveUpdate(update: SportsLiveUpdate?): SportsEvent =
    if (update == null || final) this else copy(
        status = update.status,
        homeScore = update.homeScore.ifBlank { homeScore },
        awayScore = update.awayScore.ifBlank { awayScore }
    )

internal fun SportsEvent.withKickoffStatus(now: Instant): SportsEvent {
    if (phase != SportsPhase.Upcoming) return this
    val kickoff = kickoffInstant() ?: return this
    return if (kickoff <= now) copy(kickoffPassed = true) else this
}

private val liveProgress = Regex("""\d{1,3}(?:(?:[:.]\d{2})(?:\s*-\s*\S.*)?|(?:\+\d{1,2})?['′]?)""")

internal fun confirmedSportsStatus(status: String, progress: String): String? {
    val normalized = status.trim().uppercase(Locale.ROOT)
    val clock = progress.trim().uppercase(Locale.ROOT)
    return when {
        normalized in finalStatuses || clock in finalStatuses -> "FT"
        normalized in liveStatuses || clock in liveStatuses -> "LIVE"
        normalized.isNotEmpty() && normalized !in scheduledStatuses -> null
        clock.isNotEmpty() && liveProgress.matches(clock) && clock !in setOf("0", "00:00", "0:00") -> "LIVE"
        else -> null
    }
}

internal class SportsDbHttpException(val status: Int) : java.io.IOException()

private fun JSONObject.artwork(key: String): String? =
    field(key).takeIf(String::isNotEmpty)?.let(::httpPlaylistUri)?.toASCIIString()

private fun JSONObject.field(key: String) = if (isNull(key)) "" else optString(key).trim()
