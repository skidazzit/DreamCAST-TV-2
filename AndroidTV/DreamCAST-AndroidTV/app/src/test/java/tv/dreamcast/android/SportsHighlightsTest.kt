package tv.dreamcast.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SportsHighlightsTest {
    @Test
    fun decodesMatchingClipsFromVideoAndEventArrays() {
        val payload = JSONObject("""
            {
              "tvhighlights": [
                {"idEvent": 42, "strVideo": "https://youtu.be/abcdefghijk"},
                {"idEvent": 99, "strVideo": "https://youtu.be/unrelated01"}
              ],
              "events": [],
              "videos": [
                {"idEvent": "42", "strYoutube": "https://youtu.be/abcdefghijk"},
                {"idEvent": "42", "strURL": "https://youtu.be/lmnopqrstuv"}
              ]
            }
        """.trimIndent())

        assertEquals(
            listOf("https://youtu.be/abcdefghijk", "https://youtu.be/lmnopqrstuv"),
            decodeSharedHighlightUrls(payload, "42")
        )
    }

    @Test
    fun missingClipArraysAreAnEmptyFeed() {
        assertEquals(emptyList<String>(), decodeSharedHighlightUrls(JSONObject("""{"tvhighlights":null}"""), "42"))
    }
}
