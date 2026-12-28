package org.sonorahq.sonora

import java.io.ByteArrayInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.sonorahq.sonora.files.Answers
import org.sonorahq.sonora.files.Asked
import org.sonorahq.sonora.files.Catalogue
import org.sonorahq.sonora.files.Folders
import org.sonorahq.sonora.files.Refusal
import org.sonorahq.sonora.files.Shelf
import org.sonorahq.sonora.files.Song
import org.sonorahq.sonora.files.artistId
import org.sonorahq.sonora.files.parameters
import org.sonorahq.sonora.files.readRequest
import org.sonorahq.sonora.files.signed
import org.sonorahq.sonora.files.span

class FilesTest {
    @get:Rule val folder = TemporaryFolder()

    private val songs = listOf(
        Song(1, "Jóga", "Björk", "Homogenic", 10, track = 2, year = 1997, genre = "Electronic", added = 100),
        Song(2, "Hunter", "Björk", "Homogenic", 10, track = 1, year = 1997, genre = "Electronic", added = 100),
        Song(3, "Teardrop", "Massive Attack", "Mixtape", 20, track = 1, year = 1998, added = 200),
        Song(4, "Army of Me", "Björk", "Mixtape", 20, track = 2, year = 1995, added = 200),
    )
    private var held = Catalogue(songs)
    private val shelf by lazy { Shelf(folder.root.resolve("files.json")) }
    private val answers by lazy { Answers({ held }, shelf, "Various artists") }

    private fun ask(call: String, query: String = "") = answers.to(call, Asked(parameters(query)))
    private fun JSONArray.names(key: String = "title") = List(length()) { getJSONObject(it).getString(key) }

    @Test
    fun `an album is in order, and one by several people belongs to nobody`() {
        val album = ask("getAlbum", "id=al-10").getJSONObject("album")
        assertEquals(listOf("Hunter", "Jóga"), album.getJSONArray("song").names())
        assertEquals(artistId("Björk"), album.getString("artistId"))
        val mixtape = ask("getAlbum", "id=al-20").getJSONObject("album")
        assertEquals("Various artists", mixtape.getString("artist"))
        assertFalse(mixtape.has("artistId"))
    }

    @Test
    fun `an artist has the albums they only appear on too`() {
        val artist = ask("getArtist", "id=" + artistId("BJÖRK")).getJSONObject("artist")
        assertEquals(listOf("Homogenic", "Mixtape"), artist.getJSONArray("album").names("name"))
    }

    @Test
    fun `a search minds neither accents nor which field a word is in`() {
        fun found(query: String) = ask("search3", "query=$query").getJSONObject("searchResult3").getJSONArray("song").names()
        assertEquals(listOf("Jóga"), found("joga"))
        assertEquals(listOf("Army of Me"), found("bjork+mixtape"))
        assertEquals(emptyList<String>(), found("nothing"))
    }

    @Test
    fun `an empty search pages through everything and then ends`() {
        fun page(offset: Int) = ask("search3", "query=&songCount=3&songOffset=$offset").getJSONObject("searchResult3").getJSONArray("song")
        assertEquals(3, page(0).length())
        assertEquals(1, page(3).length())
        assertEquals(0, page(4).length())
    }

    @Test
    fun `years count down when the first is the later one`() {
        fun years(query: String) = ask("getAlbumList2", "type=byYear&$query").getJSONObject("albumList2").getJSONArray("album").names("name")
        assertEquals(listOf("Mixtape", "Homogenic"), years("fromYear=2026&toYear=1900"))
        assertEquals(listOf("Homogenic", "Mixtape"), years("fromYear=1900&toYear=2026"))
    }

    @Test
    fun `hearts and plays last, and only finished songs count as played`() {
        ask("star", "id=so-3&albumId=al-10")
        ask("scrobble", "id=so-1&submission=false")
        ask("scrobble", "id=so-4&time=5000")
        val again = Answers({ held }, Shelf(folder.root.resolve("files.json")), "")
        val starred = again.to("getStarred2", Asked(emptyMap())).getJSONObject("starred2")
        assertEquals(listOf("Teardrop"), starred.getJSONArray("song").names())
        assertEquals(listOf("Homogenic"), starred.getJSONArray("album").names("name"))
        val recent = again.to("getAlbumList2", Asked(parameters("type=recent"))).getJSONObject("albumList2").getJSONArray("album")
        assertEquals(listOf("Mixtape"), recent.names("name"))
    }

    @Test
    fun `a playlist keeps songs whose files are gone and never removes the wrong one`() {
        val id = ask("createPlaylist", "name=Mix&songId=so-1&songId=so-2&songId=so-3&songId=so-4").getJSONObject("playlist").getString("id")
        fun shown() = ask("getPlaylist", "id=$id").getJSONObject("playlist").getJSONArray("entry").names()
        held = Catalogue(songs.filter { it.number != 2L })
        assertEquals(listOf("Jóga", "Teardrop", "Army of Me"), shown())
        ask("updatePlaylist", "playlistId=$id&songIndexToRemove=1")
        assertEquals(listOf("Jóga", "Army of Me"), shown())
        ask("createPlaylist", "playlistId=$id&songId=so-4&songId=so-1")
        held = Catalogue(songs)
        assertEquals(listOf("Army of Me", "Jóga", "Hunter"), shown())
    }

    @Test
    fun `a broken file of hearts is put aside`() {
        val file = folder.root.resolve("files.json").apply { writeText("{\"stars\":") }
        Shelf(file).star(listOf("so-1"), true)
        assertEquals("{\"stars\":", folder.root.resolve("files.json.broken").readText())
        assertTrue(JSONObject(file.readText()).getJSONObject("stars").has("so-1"))
    }

    @Test
    fun `what is not there is refused rather than empty`() {
        assertEquals(70, assertThrows(Refusal::class.java) { ask("getSong", "id=so-99") }.code)
        assertThrows(Refusal::class.java) { ask("deletePlaylist", "id=pl-none") }
        assertThrows(Refusal::class.java) { ask("createUser") }
    }

    @Test
    fun `a request reads its address and its form together`() {
        val body = "songId=so-1&songId=so-2"
        val text = "POST /rest/createPlaylist?u=phone&name=A+b%26c HTTP/1.1\r\nRange: bytes=5-\r\n" +
            "content-type: application/x-www-form-urlencoded\r\nContent-Length: ${body.length}\r\n\r\n$body"
        val request = readRequest(ByteArrayInputStream(text.toByteArray()))!!
        assertEquals("/rest/createPlaylist", request.path)
        assertEquals("A b&c", request.asked["name"])
        assertEquals(listOf("so-1", "so-2"), request.asked.all("songId"))
        assertEquals("bytes=5-", request.range)
        assertNull(readRequest(ByteArrayInputStream("GET /rest/ping HTTP/1.1\r\nHost".toByteArray())))
    }

    @Test
    fun `a range stays inside the file`() {
        assertEquals(0L..99L, span(null, 100))
        assertEquals(10L..99L, span("bytes=10-", 100))
        assertEquals(10L..19L, span("bytes=10-19", 100))
        assertEquals(10L..99L, span("bytes=10-500", 100))
        assertEquals(90L..99L, span("bytes=-10", 100))
        assertNull(span("bytes=100-", 100))
        assertEquals(0L..99L, span("bytes=1-2,5-6", 100))
    }

    @Test
    fun `only a request signed with the password gets in`() {
        // The example of the Subsonic documentation.
        val query = "u=joe&t=26719a1196d2a940705a59634eb18eab&s=c19b2d"
        assertTrue(signed(Asked(parameters(query)), "joe", "sesame"))
        assertFalse(signed(Asked(parameters(query)), "joe", "other"))
        assertFalse(signed(Asked(parameters(query)), "ann", "sesame"))
        assertFalse(signed(Asked(parameters("u=joe")), "joe", "sesame"))
    }

    private val spread = listOf(
        Song(1, "a", null, null, 1, folder = "main/Music"), Song(2, "b", null, null, 1, folder = "main/Music/Rock"),
        Song(3, "c", null, null, 1, folder = "main/Music/Rock/Live"), Song(4, "d", null, null, 1, folder = "main/Musicals"),
        Song(5, "e", null, null, 1, folder = "main/Ringtones", music = false),
    )
    private fun Folders.used() = spread.filter(::takes).map { it.title }.joinToString("")

    @Test
    fun `all music is used at first, and a folder further in may differ from the one around it`() {
        assertEquals("abcd", Folders().used())
        val without = Folders().with("main/Music", false)
        assertEquals("d", without.used())
        assertEquals("cd", without.with("main/Music/Rock/Live", true).used())
        assertEquals("abcd", without.with("main/Music/Rock/Live", true).with("main/Music", true).used())
        assertEquals("abcde", Folders().with("main/Ringtones", true).used())
    }

    @Test
    fun `without new folders nothing that is here changes, and what comes later stays out`() {
        val fixed = Folders.read(Folders().with("main/Music/Rock", false).withFresh(false, spread).written())
        assertEquals("ad", fixed.used())
        val later = Song(6, "f", null, null, 1, folder = "main/Download")
        assertFalse(fixed.takes(later))
        assertTrue(fixed.withFresh(true, spread).takes(later))
        assertTrue(Folders.read("{").takes(later))
    }

    @Test
    fun `folders are listed one step at a time with what is used of them`() {
        val folders = Folders().with("main/Music/Rock", false)
        assertEquals(listOf("Music 1/3 true", "Musicals 1/1 false", "Ringtones 0/1 false"), folders.inside("main", spread).map { "${it.name} ${it.used}/${it.songs} ${it.opens}" })
        assertEquals(listOf("main/Music/Rock"), folders.inside("main/Music", spread).map { it.path })
        assertEquals(listOf("main"), folders.inside(null, spread).map { it.path })
    }
}
