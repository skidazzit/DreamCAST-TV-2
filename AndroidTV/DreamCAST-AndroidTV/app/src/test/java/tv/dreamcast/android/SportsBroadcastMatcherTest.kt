package tv.dreamcast.android

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class SportsBroadcastMatcherTest {
    @Test
    fun ranksSelectedNetworkAndExcludesRelatedNetworks() {
        val channels = listOf(
            "Sky Sport Top Event 2", "SkySport TopEvent HEVC",
            "DE | Sky Sports Top Event RAW", "Sky Sport Top Event", "Sky Sport Max"
        ).map(::channel)
        assertEquals(
            listOf("Sky Sport Top Event", "DE | Sky Sports Top Event RAW", "SkySport TopEvent HEVC"),
            matchingBroadcastChannels(listOf("Sky Sport Top Event"), channels).map { it.name }
        )
    }

    @Test
    fun guideRequiresBothTeamsAndRanksHeadlineBeforeDescription() {
        val event = SportsEvent(
            "fixture", "Manchester United vs Newcastle United", "Soccer", "Premier League",
            "2026-11-29", "17:00:00", "NS", "", "", "Manchester United", "Newcastle United"
        )
        val channels = listOf("Description", "Headline", "Shared word", "Outside window").map(::channel)
        val guide = mapOf(
            "Description" to listOf(programme("Soccer", "2026-11-29T17:00:00Z", "Manchester vs Newcastle")),
            "Headline" to listOf(programme("Manchester vs Newcastle", "2026-11-29T16:00:00Z")),
            "Shared word" to listOf(programme("United Live", "2026-11-29T17:00:00Z")),
            "Outside window" to listOf(programme("Manchester vs Newcastle", "2026-11-29T17:31:00Z"))
        )
        assertEquals(listOf("Headline", "Description"), matchingSportsGuide(event, channels, guide).map { it.channel.name })
    }

    private fun channel(name: String) = Channel(name, name, "Sports", MediaKind.Live, null, guideId = name)

    private fun programme(title: String, start: String, description: String = "") =
        Programme(title, Instant.parse(start), Instant.parse(start).plusSeconds(3600), description = description)
}
