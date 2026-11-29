package tv.dreamcast.android

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistCatalogTest {
    @Test
    fun classifiesMixedPlaylistAndPreservesQuotedMetadata() {
        val channels = parseM3u(
            """
            #EXTM3U
            #EXTINF:-1 group-title="News, US",News, Local
            https://example.test/live/index.mpeg
            #EXTINF:-1 type="video",A Movie
            https://example.test/channel/2/index.mpeg
            #EXTINF:-1,A Series S02E010 - Finale
            #EXTGRP:Drama
            https://example.test/series/3.m3u8
            #EXTINF:-1,News 640x480
            https://example.test/live/4.m3u8
            #EXTINF:-1,Duplicate
            https://example.test/live/4.m3u8
            """.trimIndent(),
            "All Channels", "Untitled"
        )

        assertEquals(listOf(MediaKind.Live, MediaKind.Movie, MediaKind.Series, MediaKind.Live), channels.map { it.kind })
        assertEquals("News, US", channels[0].group)
        assertEquals("News, Local", channels[0].name)
        assertEquals("Drama", channels[2].group)
        assertEquals(Episode("A Series", 2, 10), channels[2].episode)
    }

    @Test
    fun ranksBroadcastFeedVariantsWithoutMatchingSisterNetworks() {
        val channels = listOf("US ESPN FHD", "ESPN 2", "ESPN+", "ESPN", "ESPN Deportes")
            .mapIndexed { index, name ->
                Channel(name, "https://example.test/$index", "Sports", MediaKind.Live, null)
            }

        assertEquals(
            listOf("ESPN", "US ESPN FHD"),
            matchingBroadcastChannels(listOf("ESPN"), channels).map { it.name }
        )
        assertEquals(
            listOf("ESPN 2"),
            matchingBroadcastChannels(listOf("ESPN2"), channels).map { it.name }
        )
    }
}
