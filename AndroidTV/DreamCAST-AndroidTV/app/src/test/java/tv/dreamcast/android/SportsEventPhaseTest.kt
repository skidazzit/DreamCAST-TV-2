package tv.dreamcast.android

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsEventPhaseTest {
    @Test
    fun classifiesProviderStatusesWithoutGuessingFromScores() {
        val expected = mapOf(
            " 2h " to SportsPhase.Live,
            "Q4" to SportsPhase.Live,
            "NS" to SportsPhase.Upcoming,
            "TBD" to SportsPhase.Upcoming,
            "AOT" to SportsPhase.Finished,
            "FINAL/SO" to SportsPhase.Finished,
            "PST" to SportsPhase.Other,
            "" to SportsPhase.Other
        )
        expected.forEach { (status, phase) ->
            val event = SportsEvent("1", "Home vs Away", "Basketball", "NBA", "2026-11-29", "", status, "110", "108")
            assertEquals(status, phase, event.phase)
        }
    }

    @Test
    fun lateEveningFixtureFromTomorrowsUtcResponseAppearsToday() {
        val zone = ZoneId.of("America/New_York")
        val today = LocalDate.parse("2026-11-30")
        val fixture = SportsEvent("1", "Home vs Away", "Basketball", "NBA", "2026-12-01", "01:30:00", "NS", "", "")

        assertEquals(listOf(today, today.plusDays(1)), sportsScheduleUtcDates(today, zone))
        assertTrue(fixture.fallsOn(today, zone))
        assertFalse(fixture.fallsOn(today.plusDays(1), zone))
    }

    @Test
    fun timestampTakesPrecedenceAndLocalMidnightStartsTomorrow() {
        val zone = ZoneId.of("America/New_York")
        val today = LocalDate.parse("2026-11-30")
        val fixture = SportsEvent(
            "1", "Home vs Away", "Basketball", "NBA", "2026-12-01", "01:30:00", "NS", "", "",
            timestamp = "2026-12-01T00:00:00-05:00"
        )

        assertFalse(fixture.fallsOn(today, zone))
        assertTrue(fixture.fallsOn(today.plusDays(1), zone))
    }

    @Test
    fun localDayEastOfUtcIncludesPreviousUtcDate() {
        val zone = ZoneId.of("Asia/Tokyo")
        val today = LocalDate.parse("2026-12-01")
        val fixture = SportsEvent("1", "Home vs Away", "Soccer", "League", "2026-11-30", "15:30:00", "NS", "", "")

        assertEquals(listOf(today.minusDays(1), today), sportsScheduleUtcDates(today, zone))
        assertTrue(fixture.fallsOn(today, zone))
    }

    @Test
    fun elapsedKickoffLeavesUpcomingWhileWaitingForConfirmation() {
        val event = SportsEvent("1", "Home vs Away", "Soccer", "League", "2026-11-30", "20:00:00", "NS", "", "")
        assertEquals(SportsPhase.Upcoming, event.withKickoffStatus(Instant.parse("2026-11-30T19:59:59Z")).phase)
        assertEquals(SportsPhase.AwaitingUpdate, event.withKickoffStatus(Instant.parse("2026-11-30T20:00:00Z")).phase)
        assertEquals(SportsPhase.Other, event.copy(status = "PST").withKickoffStatus(Instant.parse("2026-11-30T20:01:00Z")).phase)
    }

    @Test
    fun sharedFeedRequiresExplicitStatusAndRetainsUnconfirmedMatches() {
        assertEquals("NS", explicitSharedStatus("NS", "32'"))
        assertEquals("Q2", explicitSharedStatus("NS", "Q2"))
        assertEquals("FT", explicitSharedStatus("LIVE", "FT"))
        assertEquals("AWAITING_CONFIRMATION", explicitSharedStatus("AWAITING_CONFIRMATION", "Q2"))
        val event = SportsEvent("1", "Home vs Away", "Basketball", "NBA", "2026-11-30", "20:00:00", "AWAITING_CONFIRMATION", "42", "39")
        assertEquals(SportsPhase.AwaitingUpdate, event.phase)
        assertFalse(event.final)
    }

    @Test
    fun liveScoresOverrideTheScheduleWithoutRegressingFinishedMatches() {
        val scheduled = SportsEvent("1", "Home vs Away", "Basketball", "NBA", "2026-11-30", "20:00:00", "NS", "", "")
        assertEquals("LIVE", confirmedSportsStatus("", "12:34 - 2nd"))
        assertEquals("FT", confirmedSportsStatus("", "Final"))
        assertEquals(null, confirmedSportsStatus("Postponed", "32'"))
        assertEquals(null, confirmedSportsStatus("NS", "0:00"))
        val live = scheduled.withLiveUpdate(SportsLiveUpdate("LIVE", "42", "39"))
        assertEquals(SportsPhase.Live, live.phase)
        assertEquals("42", live.homeScore)
        val finished = live.withLiveUpdate(SportsLiveUpdate("FT", "100", "94"))
        assertEquals(SportsPhase.Finished, finished.phase)
        assertEquals(finished, finished.withLiveUpdate(SportsLiveUpdate("LIVE", "42", "39")))
    }
}
