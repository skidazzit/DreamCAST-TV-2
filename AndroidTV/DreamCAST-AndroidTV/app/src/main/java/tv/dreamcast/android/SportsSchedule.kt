package tv.dreamcast.android

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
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
    val kickoffPassed: Boolean = false,
    val leagueId: String = "",
    val endTimestamp: String = "",
    val endDate: String = "",
    val endTime: String = "",
    val completionOverdue: Boolean = false
) {
    val final: Boolean get() = status.trim().uppercase(Locale.ROOT) in finalStatuses
    val completed: Boolean get() = phase == SportsPhase.Finished

    val phase: SportsPhase
        get() = when (status.trim().uppercase(Locale.ROOT)) {
            in finalStatuses -> SportsPhase.Finished
            "" -> if (completionOverdue) SportsPhase.Finished else SportsPhase.Other
            in scheduledStatuses, "AWAITING_CONFIRMATION" -> if (completionOverdue) SportsPhase.Finished else if (kickoffPassed || status.trim().equals("AWAITING_CONFIRMATION", true)) SportsPhase.AwaitingUpdate else SportsPhase.Upcoming
            in liveStatuses -> SportsPhase.Live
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
private val scheduledStatuses = setOf("NS", "NOT STARTED", "SCHEDULED", "UPCOMING", "TIMED", "TBD", "TIME TBD")
private val completionEligible = setOf("", "NS", "NOT STARTED", "SCHEDULED", "UPCOMING", "TIMED", "AWAITING_CONFIRMATION")

internal data class SportsBroadcaster(val name: String, val logoUrl: String?)

/** All sports requests read shared snapshots. No provider key or refresh command is sent. */
internal class SportsSchedule {
    private data class ScheduleCache(val rows: List<SportsEvent>, val loaded: Instant)
    private val schedules = mutableMapOf<LocalDate, ScheduleCache>()

    suspend fun sports(): List<String> =
        rows("/v1/sports", "sports").map { it.field("strSport") }.filter(String::isNotBlank).distinct().sorted()

    suspend fun testConnection(): Boolean = masterPayload("/health").optBoolean("ready", false)

    suspend fun leagues(): Map<String, Set<String>> =
        rows("/v1/leagues", "leagues")
            .map { it.field("strSport") to it.field("strLeague") }
            .filter { (sport, league) -> sport.isNotBlank() && league.isNotBlank() }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, names) -> names.toSortedSet() }

    suspend fun events(
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        forceLiveRefresh: Boolean = false
    ): List<SportsEvent> {
        val today = LocalDate.now(zone)
        val utcToday = LocalDate.now(ZoneOffset.UTC)
        val fixtures = mutableListOf<SportsEvent>()
        val dates = sportsScheduleUtcDates(date, zone)
            .filter { it in utcToday.minusDays(2)..utcToday.plusDays(7) }
        if (dates.isEmpty()) return emptyList()
        for (utcDate in dates) {
            val cached = schedules[utcDate]
            val fresh = cached != null && cached.loaded.plusSeconds(300) > Instant.now()
            val day = if (!forceLiveRefresh && fresh) {
                cached!!.rows
            } else {
                utcEvents(utcDate).also { schedules[utcDate] = ScheduleCache(it, Instant.now()) }
            }
            fixtures += day.filter { it.fallsOn(date, zone) }
        }
        schedules.keys.retainAll((utcToday.minusDays(2)..utcToday.plusDays(7)).let { range ->
            schedules.keys.filter { it in range }.toSet()
        })
        val updates = if (date in today.minusDays(1)..today) liveUpdates() else emptyMap()
        return fixtures.groupBy { it.id }.values.map { group ->
            val fixture = group.firstOrNull { it.final } ?: group.first()
            fixture.withLiveUpdate(updates[fixture.id])
        }.sortedWith(compareBy({ it.kickoffInstant() == null }, { it.kickoffInstant() }, { it.name }))
    }

    private suspend fun liveUpdates(): Map<String, SportsLiveUpdate> {
        val payload = masterPayload("/v1/live")
        val stale = payload.optBoolean("stale", false)
        val updates = mutableMapOf<String, SportsLiveUpdate>()
        for ((key, uncertain) in listOf("events" to stale, "awaitingConfirmation" to true, "recentResults" to false)) {
            for (row in payload.records(key)) {
                val id = row.field("idEvent").takeIf { it.isNotBlank() } ?: continue
                val status = if (uncertain || row.field("dreamcastStatus") == "awaiting_confirmation") {
                    "AWAITING_CONFIRMATION"
                } else {
                    explicitSharedStatus(row.field("strStatus"), row.field("strProgress"))
                }
                val previous = updates[id]
                if (previous?.status in finalStatuses && status !in finalStatuses) continue
                updates[id] = SportsLiveUpdate(status, row.field("intHomeScore"), row.field("intAwayScore"))
            }
        }
        return updates
    }

    private suspend fun utcEvents(date: LocalDate): List<SportsEvent> =
        decodeEvents(masterPayload("/v1/events?date=$date"), date)

    private fun decodeEvents(payload: JSONObject, date: LocalDate): List<SportsEvent> =
        payload.records("events").mapNotNull { row ->
            val id = row.field("idEvent")
            val home = row.field("strHomeTeam")
            val away = row.field("strAwayTeam")
            val name = row.field("strEvent").ifBlank { listOf(home, away).filter(String::isNotBlank).joinToString(" vs ") }
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            val status = explicitSharedStatus(row.field("strStatus"), row.field("strProgress"))
            SportsEvent(
                id = id,
                name = name,
                sport = row.field("strSport"),
                league = row.field("strLeague"),
                date = row.field("dateEvent").ifBlank { date.toString() },
                time = row.field("strTime").ifBlank { row.field("strEventTime") },
                status = if (row.field("dreamcastStatus") == "awaiting_confirmation" ||
                    (payload.optBoolean("stale", false) && status in liveStatuses)) "AWAITING_CONFIRMATION" else status,
                homeScore = row.field("intHomeScore"),
                awayScore = row.field("intAwayScore"),
                homeTeam = home,
                awayTeam = away,
                homeBadge = row.artwork("strHomeTeamBadge"),
                awayBadge = row.artwork("strAwayTeamBadge"),
                leagueBadge = row.artwork("strLeagueBadge"),
                timestamp = row.field("strTimestamp"),
                videoUrl = row.field("strVideo").takeIf(String::isNotBlank),
                leagueId = row.field("idLeague"),
                endTimestamp = row.field("strTimestampEnd"),
                endDate = row.field("dateEventEnd"),
                endTime = row.field("strTimeEnd")
            )
        }

    suspend fun resolveLeagueId(route: SportsLeagueRoute): String? {
        route.id.takeIf(::validSharedLeagueId)?.let { return it }
        val matches = rows("/v1/leagues", "leagues").filter {
            it.field("strLeague").equals(route.name, ignoreCase = true) &&
                it.field("strSport").equals(route.sport, ignoreCase = true)
        }.map { it.field("idLeague") }.filter(::validSharedLeagueId).distinct()
        return matches.singleOrNull()
    }

    suspend fun leagueSummary(id: String): SportsLeagueSummary {
        require(validSharedLeagueId(id))
        val row = rows("/v1/league/$id", "leagues").firstOrNull()
        return SportsLeagueSummary(
            row?.field("strCurrentSeason").orEmpty(),
            row?.artwork("strBadge") ?: row?.artwork("strLogo")
        )
    }

    suspend fun leagueFixtures(id: String, past: Boolean): List<SportsEvent> {
        require(validSharedLeagueId(id))
        val endpoint = if (past) "past" else "next"
        val payload = masterPayload("/v1/$endpoint/$id")
        val events = decodeEvents(payload, LocalDate.now(ZoneOffset.UTC))
        return events.filter { it.leagueId.isBlank() || it.leagueId == id }
    }

    suspend fun leagueStandings(id: String): List<SportsStanding> {
        require(validSharedLeagueId(id))
        return rows("/v1/standings/$id", "table").mapNotNull { row ->
            val team = row.field("strTeam").takeIf(String::isNotBlank) ?: return@mapNotNull null
            SportsStanding(
                team = team, badge = row.artwork("strBadge"), group = row.field("strGroup"),
                rank = row.field("intRank"), played = row.field("intPlayed"), wins = row.field("intWin"),
                draws = row.field("intDraw"), losses = row.field("intLoss"),
                difference = row.field("intGoalDifference"), points = row.field("intPoints")
            )
        }.distinctBy { it.group to it.team }.sortedWith(compareBy({ it.group }, { it.rank.toIntOrNull() ?: Int.MAX_VALUE }))
    }

    suspend fun broadcasters(eventId: String): List<SportsBroadcaster> {
        val today = LocalDate.now(ZoneOffset.UTC)
        val results = mutableListOf<SportsBroadcaster>()
        var successful = false
        var error: Exception? = null
        for (date in listOf(today, today.plusDays(1))) {
            try {
                val payload = masterPayload("/v1/broadcasts?date=$date")
                for (row in payload.records("tvevents")) {
                    if (row.field("idEvent") != eventId) continue
                    val name = listOf("strChannel", "strTVStation", "strTVChannel")
                        .map { row.field(it) }.firstOrNull { it.isNotBlank() } ?: continue
                    results += SportsBroadcaster(name, row.artwork("strLogo"))
                }
                successful = true
            } catch (failure: java.io.IOException) {
                error = failure
            } catch (failure: org.json.JSONException) {
                error = failure
            }
        }
        if (!successful) throw error ?: java.io.IOException("Shared broadcast listings unavailable")
        return results.distinctBy { networkTokens(it.name) }
    }

    /** Exact event-ID matching; callers keep their existing YouTube search fallback. */
    suspend fun highlights(event: SportsEvent): List<String> {
        val date = runCatching { LocalDate.parse(event.date) }.getOrNull() ?: return emptyList()
        val today = LocalDate.now(ZoneOffset.UTC)
        if (date !in today.minusDays(1)..today) return emptyList()
        return decodeSharedHighlightUrls(masterPayload("/v1/highlights?date=$date"), event.id)
    }

    private suspend fun rows(path: String, key: String): List<JSONObject> =
        masterPayload(path).records(key)

    private suspend fun masterPayload(path: String): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL("https://dreamcast-tv-sports-api.skiblaq.workers.dev$path").openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 12_000
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw SportsDbHttpException(status)
            connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            connection.disconnect()
        }
    }
}

internal fun decodeSharedHighlightUrls(payload: JSONObject, eventId: String): List<String> {
    if (eventId.isBlank()) return emptyList()
    return listOf("tvhighlights", "highlights", "events", "videos", "event_highlights", "lookup")
        .asSequence()
        .mapNotNull(payload::optJSONArray)
        .flatMap { array -> (0 until array.length()).asSequence().mapNotNull(array::optJSONObject) }
        .filter { it.field("idEvent") == eventId }
        .flatMap { row -> sequenceOf(row.field("strVideo"), row.field("strYoutube"), row.field("strURL")) }
        .filter(String::isNotBlank)
        .distinct()
        .toList()
}

private fun JSONObject.records(key: String): List<JSONObject> {
    val array = optJSONArray(key) ?: throw org.json.JSONException("Unexpected shared sports response")
    return List(array.length()) { array.optJSONObject(it) }.filterNotNull()
}

/** Require explicit provider status, never infer a live match from a clock or score. */
internal fun explicitSharedStatus(status: String, progress: String): String {
    val state = status.trim().uppercase(Locale.ROOT)
    val period = progress.trim().uppercase(Locale.ROOT)
    return when {
        state in finalStatuses || period in finalStatuses -> "FT"
        state == "AWAITING_CONFIRMATION" -> state
        state in liveStatuses -> state
        (state.isEmpty() || state in scheduledStatuses) && period in liveStatuses -> period
        else -> state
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
        completionOverdue = false,
        homeScore = update.homeScore.ifBlank { homeScore },
        awayScore = update.awayScore.ifBlank { awayScore }
    )

/** UI-only completion. Keep the original provider status and score untouched. */
internal fun SportsEvent.withKickoffStatus(now: Instant): SportsEvent {
    val normalized = status.trim().uppercase(Locale.ROOT)
    val kickoff = kickoffInstant()
    val passed = kickoff != null && kickoff <= now
    val eligible = normalized in completionEligible
    if (!eligible) return if (completionOverdue) copy(completionOverdue = false) else this
    val deadline = if (kickoff != null) {
        scheduledEndInstant(kickoff) ?: kickoff.plusSeconds(
            when (sport.trim().lowercase(Locale.ROOT)) {
                "soccer", "football" -> 9_000L
                "american football", "baseball" -> 14_400L
                "tennis", "cricket", "golf", "motorsport", "motorsports" -> 28_800L
                else -> 10_800L
            }
        )
    } else null
    return copy(kickoffPassed = passed, completionOverdue = passed && deadline != null && now >= deadline)
}

private fun SportsEvent.scheduledEndInstant(start: Instant): Instant? {
    if (endTimestamp.isNotBlank()) {
        val normalized = endTimestamp.replace(' ', 'T')
        val timestamp = runCatching { Instant.parse(normalized) }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(normalized).toInstant() }.getOrNull()
            ?: runCatching { java.time.LocalDateTime.parse(normalized).toInstant(ZoneOffset.UTC) }.getOrNull()
        if (timestamp != null && timestamp >= start) return timestamp
    }
    if (endTime.isNotBlank()) {
        val end = runCatching {
            val day = LocalDate.parse(endDate.ifBlank { date })
            val time = java.time.LocalTime.parse(endTime)
            day.atTime(time).toInstant(ZoneOffset.UTC)
        }.getOrNull()
        if (end != null) {
            val adjusted = if (end < start && endDate.isBlank()) end.plusSeconds(86_400) else end
            if (adjusted >= start) return adjusted
        }
    }
    return null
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
