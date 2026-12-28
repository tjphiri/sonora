package org.sonorahq.sonora

import java.io.IOException
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.sonorahq.sonora.files.Asked
import org.sonorahq.sonora.files.PodcastAnswers
import org.sonorahq.sonora.files.Refusal
import org.sonorahq.sonora.files.Shelf
import org.sonorahq.sonora.files.Shows
import org.sonorahq.sonora.files.moment
import org.sonorahq.sonora.files.number
import org.sonorahq.sonora.files.parameters
import org.sonorahq.sonora.files.readFeed
import org.sonorahq.sonora.files.seconds

class PodcastsTest {
    @get:Rule val folder = TemporaryFolder()

    private val address = "https://example.com/feed"
    private var items = listOf(1, 2)
    private var online = true
    private var clock = 0L
    private var changes = 0
    private val asked = mutableListOf<String>()

    private fun feed() = """<?xml version="1.0"?>
        <!DOCTYPE rss [<!ENTITY secret SYSTEM "file:///etc/passwd">]>
        <rss xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel>
        <title>Tea &amp; Talk</title><itunes:author>Ann</itunes:author><itunes:image href="https://example.com/show.jpg"/>
        <image><title>Not the title</title><url>https://example.com/other.jpg</url></image>
        ${items.joinToString("") { """
            <item><title>Part $it&secret;</title><itunes:title>Short</itunes:title><guid>e$it</guid><pubDate>0$it Jan 2026 10:00:00 GMT</pubDate>
            <itunes:duration>1:00:0$it</itunes:duration><enclosure url="https://example.com/$it.mp3" type="audio/mpeg" length="5"/></item>""" }}
        <item><title>A film</title><enclosure url="https://example.com/a.mp4" type="video/mp4"/></item>
        <item><title>A note</title></item>
        </channel></rss>"""

    private fun fetch(at: String): InputStream {
        asked += at
        if (!online) throw IOException("offline")
        if (at == address) return feed().trim().byteInputStream()
        if (at == "https://example.com/page") return "<html><body/></html>".byteInputStream()
        return """{"results":[{"feedUrl":"$address","collectionName":"Tea & Talk","artistName":"Ann","trackCount":2},{"collectionName":"No feed"}]}""".byteInputStream()
    }

    private fun shows() = Shows(folder.root.resolve("podcasts"), { clock }, ::fetch)
    private var shows = lazy { shows() }
    private fun answers() = PodcastAnswers(shows.value, Shelf(folder.root.resolve("podcasts.json"))) { changes++ }
    private fun ask(call: String, query: String = "") = answers().to(call, Asked(parameters(query)))
    private fun JSONArray.names(key: String = "title") = List(length()) { getJSONObject(it).getString(key) }
    private fun found(query: String) = ask("search3", "query=$query").getJSONObject("searchResult3").getJSONArray("album")
    private val album = "al-${number(address)}"

    @Test
    fun `a feed is read without its films and notes, the newest episode first`() {
        val show = readFeed(address, feed().trim().byteInputStream())
        assertEquals("Tea & Talk", show.title)
        assertEquals("https://example.com/show.jpg", show.picture)
        assertEquals(listOf("Part 2", "Part 1"), show.episodes.map { it.title })
        assertEquals(3602, show.episodes.first().seconds)
    }

    @Test
    fun `lengths and dates come in many shapes`() {
        assertEquals(listOf(3723L, 3723L, 3723L, 0L, 0L), listOf("3723", "62:03", "1:02:03", "", "an hour").map(::seconds))
        val noon = moment("Thu, 01 Jan 2026 12:00:00 +0000")
        assertTrue(noon > 0)
        for (same in listOf("Thu, 1 Jan 2026 12:00:00 GMT", "01 Jan 2026 07:00:00 EST", "Thu, 01 Jan 2026 04:00 PST")) assertEquals(noon, moment(same))
        assertEquals(0, moment("yesterday"))
    }

    @Test
    fun `a podcast that was found opens, but is in the library only once it is followed`() {
        assertEquals(listOf(album), found("tea").names("id"))
        assertEquals(listOf("Part 2", "Part 1"), ask("getAlbum", "id=$album").getJSONObject("album").getJSONArray("song").names())
        fun library() = ask("getAlbumList2", "type=newest").getJSONObject("albumList2").getJSONArray("album").names("name")
        assertEquals(emptyList<String>(), library())
        ask("star", "albumId=$album")
        assertEquals(listOf("Tea & Talk"), library())
        assertEquals(1, changes)
        assertEquals(1, found("tea").length())
        ask("unstar", "albumId=$album")
        assertEquals(emptyList<String>(), library())
    }

    @Test
    fun `the directory is asked once for the same words and never for everything`() {
        repeat(3) { found("tea") }
        ask("search3", "query=")
        ask("search3", "query=tea&albumCount=0")
        assertEquals(1, asked.size)
    }

    @Test
    fun `an episode still plays after a new start, until a podcast nobody follows is forgotten`() {
        found("tea")
        val song = ask("getAlbum", "id=$album").getJSONObject("album").getJSONArray("song").getJSONObject(0).getString("id")
        assertEquals("https://example.com/2.mp3", shows().episode(song)?.url)
        assertEquals("https://example.com/show.jpg", shows().picture(song))
        clock = 31L * 24 * 60 * 60 * 1000
        assertNull(shows().episode(song))
    }

    @Test
    fun `news comes in when it is due, and being offline loses nothing`() {
        found("tea")
        ask("star", "albumId=$album")
        items = listOf(1, 2, 3)
        assertFalse(shows.value.refresh())
        clock = 2 * 60 * 60 * 1000
        online = false
        assertFalse(shows.value.refresh())
        assertEquals(2, ask("getAlbum", "id=$album").getJSONObject("album").getJSONArray("song").length())
        online = true
        assertTrue(shows.value.refresh())
        assertEquals("Part 3", ask("getRandomSongs", "size=1").getJSONObject("randomSongs").getJSONArray("song").names().single())
    }

    @Test
    fun `a feed is found by its address, and a page that is none is not`() {
        assertEquals(listOf("Tea & Talk"), found("https://example.com/feed").names("name"))
        assertEquals(0, found("https://example.com/page").length())
    }

    @Test
    fun `without a connection a search still answers and an unknown podcast is refused`() {
        online = false
        assertEquals(0, found("tea").length())
        assertThrows(Refusal::class.java) { ask("getAlbum", "id=al-1") }
        assertNotNull(ask("getSimilarSongs2", "id=so-1"))
    }

    @Test
    fun `a broken file is put aside`() {
        val file = folder.newFolder("podcasts").resolve("7.json").apply { writeText("{") }
        assertEquals(0, shows().followed().size)
        assertFalse(file.exists())
        assertThrows(org.json.JSONException::class.java) { JSONObject(folder.root.resolve("podcasts/7.json.broken").readText()) }
    }
}
