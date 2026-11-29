package tv.dreamcast.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistSetupTest {
    @Test
    fun xtreamAddressPreservesTheServerPathAndEncodesCredentials() {
        assertEquals(
            "https://example.test:8443/provider/get.php?username=one%2Btwo&password=%26%3F+%23&type=m3u_plus&output=ts",
            xtreamPlaylistAddress("https://example.test:8443/provider/get.php", "one+two", "&? #")
        )
    }

    @Test
    fun derivesTheXtreamGuideWithoutCopyingPlaylistOptions() {
        assertEquals(
            "https://example.test/provider/xmltv.php?username=one%2Btwo&password=pass",
            xtreamGuideAddress("https://example.test/provider/get.php?username=one%2Btwo&type=m3u_plus&password=pass")
        )
        assertNull(xtreamGuideAddress("https://example.test/playlist.m3u?username=user&password=pass"))
    }

    @Test
    fun followsProviderChangesWhileKeepingEncodedCredentialsAndPreventingDowngrades() {
        val old = "https://old.example.test/provider/get.php?username=one%2Btwo&password=pass&type=m3u_plus"
        assertEquals(
            "https://new.example.test:8443/path/get.php?username=one%2Btwo&password=pass&type=m3u_plus",
            moveXtreamPlaylist(old, "https://new.example.test:8443/path")
        )
        assertNull(moveXtreamPlaylist(old, "http://new.example.test"))
        assertNull(moveXtreamPlaylist(old, "https://new.example.test?unexpected=true"))
    }

    @Test
    fun rejectsNonHttpAndAmbiguousXtreamServerAddresses() {
        assertNull(httpPlaylistUri("file:///tmp/playlist"))
        assertNull(httpPlaylistUri("https://user:secret@example.test/list"))
        assertNull(xtreamPlaylistAddress("https://example.test?ignored=yes", "user", "pass"))
        assertNull(xtreamPlaylistAddress("https://example.test", "user", ""))
    }
}
