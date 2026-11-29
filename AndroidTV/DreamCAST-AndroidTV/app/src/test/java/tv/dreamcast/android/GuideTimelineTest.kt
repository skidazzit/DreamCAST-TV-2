package tv.dreamcast.android

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideTimelineTest {
    @Test
    fun clipsLongProgrammesAndKeepsUnscheduledGaps() {
        val start = Instant.parse("2026-11-29T04:30:00Z")
        val end = start.plusSeconds(7_200)
        val early = Programme("Long event", start.minusSeconds(3_600), start.plusSeconds(1_800))
        val late = Programme("Next event", start.plusSeconds(3_600), end.plusSeconds(1_800))

        assertEquals(
            listOf(
                ProgrammeCell(early, start, early.end),
                ProgrammeCell(null, early.end, late.start),
                ProgrammeCell(late, late.start, end)
            ),
            programmeCells(listOf(early, late), start, end)
        )
    }
}
