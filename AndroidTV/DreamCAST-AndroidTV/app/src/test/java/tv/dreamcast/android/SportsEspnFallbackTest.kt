package tv.dreamcast.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SportsEspnFallbackTest {
    @Test fun onlyKnownLeaguesMap() {
        assertEquals("nba", EspnLeague.map("NBA", "Basketball")?.league)
        assertEquals("nfl", EspnLeague.map("NFL", "American Football")?.league)
        assertEquals("nhl", EspnLeague.map("NHL", "Ice Hockey")?.league)
        assertEquals("mlb", EspnLeague.map("MLB", "Baseball")?.league)
        assertEquals("eng.1", EspnLeague.map("English Premier League", "Soccer")?.league)
        assertNull(EspnLeague.map("NBA", "Soccer"))
        assertNull(EspnLeague.map("Premier League of Canada", "Soccer"))
    }
    @Test fun groupedStandingsAndSourceChoice() {
        val data = JSONObject("""{"children":[{"name":"Eastern Conference","standings":{"entries":[
            {"team":{"id":"2","displayName":"Boston Celtics"},"stats":[{"name":"wins","displayValue":"8"},{"name":"losses","displayValue":"4"},{"name":"winPercent","displayValue":".667"}]}
        ]}},{"name":"Western Conference","standings":{"entries":[
            {"team":{"id":"4","displayName":"Golden State Warriors"},"stats":[{"name":"wins","displayValue":"9"},{"name":"losses","displayValue":"3"}]}
        ]}}]}""")
        val rows = decodeEspnStandings(data, EspnLeague("basketball", "nba"))
        assertEquals(2, rows.size)
        assertEquals("Eastern Conference", rows[0].group)
        assertEquals("12", rows[0].played)
        assertEquals(".667", rows[0].difference)
        assertEquals("ESPN", chooseLeagueTable(rows.take(1), rows).source)
        assertEquals("DreamCAST", chooseLeagueTable(rows, rows).source)
    }
    @Test fun explicitMatchStatusAndDeduplication() {
        val route = SportsLeagueRoute("4387", "NBA", "Basketball", null)
        val data = JSONObject("""{"events":[
            {"id":"100","date":"2026-12-10T20:00Z","status":{"type":{"state":"in","description":"In Progress"}},"competitions":[{"competitors":[
                {"homeAway":"home","team":{"displayName":"Boston Celtics","shortDisplayName":"Celtics"},"score":"97"},
                {"homeAway":"away","team":{"displayName":"New York Knicks","shortDisplayName":"Knicks"},"score":"90"}]}]},
            {"id":"101","date":"2026-12-10T20:00Z","status":{"type":{"state":"pre","description":"Postponed"}},"competitions":[{"competitors":[
                {"homeAway":"home","team":{"displayName":"A"}},{"homeAway":"away","team":{"displayName":"B"}}]}]}
        ]}""")
        val rows = decodeEspnMatches(data, route)
        assertEquals(1, rows.size)
        assertEquals("espn:100", rows[0].event.id)
        assertEquals(SportsPhase.Live, rows[0].event.phase)
        assertEquals("97", rows[0].event.homeScore)
        val shared = rows[0].event.copy(id = "123", homeTeam = "Celtics", awayTeam = "Knicks")
        assertTrue(missingEspnFixtures(listOf(shared), rows).isEmpty())
        assertEquals(1, missingEspnFixtures(emptyList(), rows).size)
    }
    @Test fun emptyPayloadIsSafe() {
        assertTrue(decodeEspnStandings(JSONObject("{}"), EspnLeague("football", "nfl")).isEmpty())
        assertTrue(decodeEspnMatches(JSONObject("{}"), SportsLeagueRoute("", "NFL", "American Football", null)).isEmpty())
    }
}
