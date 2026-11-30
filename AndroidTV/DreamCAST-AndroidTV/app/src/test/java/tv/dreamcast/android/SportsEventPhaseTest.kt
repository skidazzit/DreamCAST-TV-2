package tv.dreamcast.android

import org.junit.Assert.assertEquals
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
}
