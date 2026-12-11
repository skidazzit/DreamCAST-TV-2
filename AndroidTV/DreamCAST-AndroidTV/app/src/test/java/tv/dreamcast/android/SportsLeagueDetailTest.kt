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
        assertEquals(listOf(final), leagueResults(all, Instant.parse("2026-12-10T14:00:00Z")))
    }

    @Test fun overdueCompletionDoesNotInventFinalStatus() {
        val start = Instant.parse("2026-12-10T12:00:00Z")
        val scheduled = event("1", "NS", "12:00:00")
        val pending = scheduled.copy(status = "AWAITING_CONFIRMATION")
        assertFalse(scheduled.withKickoffStatus(start.plusSeconds(8999)).completed)
        for (fixture in listOf(scheduled, pending)) {
            val completed = fixture.withKickoffStatus(start.plusSeconds(9000))
            assertTrue(completed.completed)
            assertFalse(completed.final)
            assertEquals(fixture.status, completed.status)
            assertEquals(SportsPhase.Finished, completed.phase)
            assertFalse(completed.copy(status = "LIVE").withKickoffStatus(start.plusSeconds(9010)).completed)
        }
        for (status in listOf("LIVE", "Q4", "PST", "Postponed", "Cancelled", "CANC")) {
            assertFalse(scheduled.copy(status = status).withKickoffStatus(start.plusSeconds(30_000)).completed)
        }
        assertFalse(scheduled.copy(sport = "Baseball").withKickoffStatus(start.plusSeconds(9000)).completed)
        assertTrue(scheduled.copy(endTime = "13:00:00").withKickoffStatus(start.plusSeconds(3600)).completed)
        assertFalse(scheduled.copy(endTime = "16:00:00").withKickoffStatus(start.plusSeconds(9000)).completed)
        assertEquals(listOf(scheduled.id), leagueResults(listOf(scheduled), start.plusSeconds(9000)).map { it.id })
        assertTrue(leagueUpcoming(listOf(scheduled), start.plusSeconds(9000)).isEmpty())
    }
}
