package tv.dreamcast.android

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsLeagueDetailTest {
    private fun event(id: String, state: String, time: String) =
        SportsEvent(id, "Home vs Away", "Soccer", "League", "2026-12-10", time, state, "", "", leagueId = "4328")

    @Test fun leagueIdsAreSafe() {
        assertTrue(validSharedLeagueId("4328"))
        assertFalse(validSharedLeagueId("../live"))
        assertFalse(validSharedLeagueId(""))
    }

    @Test fun confirmedFinalOverridesOlderLiveSnapshot() {
        val live = event("1", "LIVE", "12:00:00")
        val final = live.copy(status = "FT")
        assertEquals(listOf(final), mergedLeagueEvents(listOf(live), emptyList(), listOf(final)))
    }

    @Test fun upcomingAndResultsDoNotMix() {
        val upcoming = event("2", "NS", "18:00:00")
        val live = event("1", "LIVE", "13:00:00")
        val final = event("3", "FT", "10:00:00")
        val postponed = event("4", "PST", "12:00:00")
        val all = listOf(final, upcoming, postponed, live)
        assertEquals(listOf(live, upcoming), leagueUpcoming(all, Instant.parse("2026-12-10T14:00:00Z")))
        assertEquals(listOf(final), leagueResults(all))
    }
}
