package tv.dreamcast.android

import org.junit.Assert.assertEquals
import org.junit.Test

class GuideContentSettingsTest {
    @Test
    fun movesGroupsAndChannelsAndKeepsHiddenEntriesOutOfTheGuide() {
        val firstNews = channel("News A", "News", "a")
        val firstSport = channel("Sport A", "Sports", "b")
        val secondSport = channel("Sport B", "Sports", "c")
        val hidden = channel("Sport C", "Sports", "d")
        val kids = channel("Kids A", "Kids", "e")
        val preferences = GuideContentSettings(
            hiddenGroups = setOf("Kids"),
            hiddenChannels = setOf(playbackId(hidden.url)),
            groupOrder = listOf("Sports"),
            channelOrder = listOf(playbackId(secondSport.url))
        )
        assertEquals(
            listOf(secondSport, firstSport, firstNews),
            applyGuideContent(listOf(firstNews, firstSport, secondSport, hidden, kids), preferences)
        )
    }

    private fun channel(name: String, group: String, id: String) =
        Channel(name, "https://example.test/$id", group, MediaKind.Live, null)
}
