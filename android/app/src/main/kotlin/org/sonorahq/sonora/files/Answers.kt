package org.sonorahq.sonora.files

import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/** A request's parameters, each with every value it was given. */
class Asked(private val values: Map<String, List<String>>) {
    operator fun get(name: String): String? = values[name]?.firstOrNull()
    fun all(name: String): List<String> = values[name].orEmpty()
    fun number(name: String): Int? = get(name)?.toIntOrNull()
}

/** Says no in the words of the protocol. */
class Refusal(val code: Int, message: String) : Exception(message)

/**
 * Answers the calls of the OpenSubsonic protocol from a [catalogue]. The core only plays what a
 * service hands it and its published build has none for files, so the app is that service.
 */
class Answers(private val catalogue: () -> Catalogue, private val shelf: Shelf, private val various: String) {
    /** The answer to [call] without its envelope, or a [Refusal]. */
    fun to(call: String, asked: Asked): JSONObject = when (call) {
        "ping" -> JSONObject()
        "getOpenSubsonicExtensions" -> of("openSubsonicExtensions", listOf("formPost", "songLyrics").json { extension ->
            JSONObject().put("name", extension).put("versions", JSONArray(listOf(1)))
        })
        "getMusicFolders" -> of("musicFolders", of("musicFolder", JSONArray(listOf(JSONObject().put("id", 1)))))
        "getArtists" -> of("artists", of("index", catalogue().artists.groupBy(::initial).entries.toList().json { (letter, held) ->
            JSONObject().put("name", letter).put("artist", held.json(::artist))
        }))
        "getArtist" -> {
            val found = catalogue().artist(asked["id"]) ?: missing()
            of("artist", artist(found).put("album", found.albums.json(::album)))
        }
        "getArtistInfo2" -> of("artistInfo2", JSONObject())
        "getAlbum" -> {
            val found = catalogue().album(asked["id"]) ?: missing()
            of("album", album(found).put("song", found.songs.json(::song)))
        }
        "getSong" -> of("song", song(catalogue().song(asked["id"]) ?: missing()))
        "getAlbumList2" -> of("albumList2", of("album", listed(asked).page(asked, "size", "offset", 10).json(::album)))
        "getRandomSongs" -> of("randomSongs", listing(catalogue().songs.shuffled().take(asked.number("size") ?: 10)))
        "getSongsByGenre" -> of("songsByGenre", listing(catalogue().inGenre(asked["genre"]).page(asked, "count", "offset", 10)))
        "getGenres" -> of("genres", of("genre", genres()))
        "getStarred2" -> of("starred2", starred())
        "search3" -> of("searchResult3", found(asked))
        "getTopSongs" -> of("topSongs", listing(top(asked["artist"]).take(asked.number("count") ?: 50)))
        "getSimilarSongs" -> of("similarSongs", listing(similar(asked)))
        "getSimilarSongs2" -> of("similarSongs2", listing(similar(asked)))
        "getPlaylists" -> of("playlists", of("playlist", shelf.playlists().json(::playlist)))
        "getPlaylist" -> of("playlist", filled(shelf.playlist(asked["id"]) ?: missing()))
        "createPlaylist" -> of("playlist", filled(created(asked)))
        "updatePlaylist" -> done { updated(asked) }
        "deletePlaylist" -> done { if (!shelf.delete(asked["id"])) missing() }
        "star", "unstar" -> done { shelf.star(asked.all("id") + asked.all("albumId") + asked.all("artistId"), call == "star") }
        "scrobble" -> done {
            if (asked["submission"] != "false") shelf.played(asked["id"] ?: missing(), asked["time"]?.toLongOrNull() ?: System.currentTimeMillis())
        }
        "getInternetRadioStations" -> of("internetRadioStations", JSONObject())
        // The words of a song sit in its file, which the core reads only from services. Its other
        // sources look them up by name.
        "getLyricsBySongId" -> of("lyricsList", of("structuredLyrics", JSONArray()))
        "getLyrics" -> of("lyrics", JSONObject())
        else -> throw Refusal(0, "$call is not there")
    }

    private fun listed(asked: Asked): List<Album> {
        val albums = catalogue().albums
        return when (asked["type"]) {
            "newest" -> albums.sortedByDescending { it.added }
            "random" -> albums.shuffled()
            "recent" -> albums.sortedBy(::last, descending = true)
            "frequent" -> albums.sortedBy(::count, descending = true)
            "starred" -> albums.sortedBy({ shelf.starred(it.id) }, descending = true)
            "alphabeticalByArtist" -> albums.sortedBy { folded(it.artist.orEmpty()) }
            "byGenre" -> albums.filter { album -> album.genres.any { folded(it) == folded(asked["genre"].orEmpty()) } }
            "byYear" -> {
                val from = asked.number("fromYear") ?: 0
                val to = asked.number("toYear") ?: Int.MAX_VALUE
                val held = albums.filter { it.year > 0 && it.year in minOf(from, to)..maxOf(from, to) }
                if (from > to) held.sortedByDescending { it.year } else held.sortedBy { it.year }
            }
            else -> albums
        }
    }

    /** Sorts by [key] and leaves out what has none. */
    private fun <T, K : Comparable<K>> List<T>.sortedBy(key: (T) -> K?, descending: Boolean): List<T> {
        val keyed = mapNotNull { item -> key(item)?.let { it to item } }
        return (if (descending) keyed.sortedByDescending { it.first } else keyed.sortedBy { it.first }).map { it.second }
    }

    private fun last(album: Album) = album.songs.mapNotNull { shelf.plays(it.id)?.last }.maxOrNull()
    private fun count(album: Album) = album.songs.sumOf { shelf.plays(it.id)?.count ?: 0 }.takeIf { it > 0 }

    private fun top(artist: String?): List<Song> =
        catalogue().by(artistId(artist ?: missing())).sortedBy({ shelf.plays(it.id)?.count }, descending = true)

    /** Songs for a radio: by the same artist, on the same album or of the same genre, in any order. */
    private fun similar(asked: Asked): List<Song> {
        val held = catalogue()
        val id = asked["id"]
        val seeds = held.song(id)?.let(::listOf) ?: held.album(id)?.songs ?: held.by(id)
        val genres = seeds.mapNotNull { it.genre }.map(::folded).toSet()
        val artists = seeds.mapNotNull { it.artistId }.toSet()
        val albums = seeds.map { it.albumId }.toSet()
        return held.songs
            .filter { it.id != id && (it.artistId in artists || it.albumId in albums || it.genre?.let(::folded) in genres) }
            .shuffled().take(asked.number("count") ?: 50)
    }

    private fun genres(): JSONArray {
        val held = catalogue()
        return held.songs.filter { it.genre != null }.groupBy { folded(it.genre!!) }.values.toList().json { songs ->
            JSONObject().put("value", songs.first().genre).put("songCount", songs.size)
                .put("albumCount", songs.distinctBy { it.albumId }.size)
        }
    }

    private fun starred(): JSONObject {
        val held = catalogue()
        return JSONObject()
            .put("song", held.songs.sortedBy({ shelf.starred(it.id) }, descending = true).json(::song))
            .put("album", held.albums.sortedBy({ shelf.starred(it.id) }, descending = true).json(::album))
            .put("artist", held.artists.sortedBy({ shelf.starred(it.id) }, descending = true).json(::artist))
    }

    private fun found(asked: Asked): JSONObject {
        val held = catalogue()
        // Some clients ask for everything with a pair of quotes.
        val query = asked["query"].orEmpty().trim('"')
        return JSONObject()
            .put("song", held.findSongs(query).page(asked, "songCount", "songOffset").json(::song))
            .put("album", held.findAlbums(query).page(asked, "albumCount", "albumOffset").json(::album))
            .put("artist", held.findArtists(query).page(asked, "artistCount", "artistOffset").json(::artist))
    }

    /** Makes a playlist, or with the id of one replaces what is on it. */
    private fun created(asked: Asked): Playlist {
        val songs = asked.all("songId")
        val id = asked["playlistId"] ?: return shelf.create(asked["name"] ?: throw Refusal(10, "no name"), songs)
        val held = catalogue()
        return shelf.change(id) { list ->
            // The core knows nothing of songs whose files are gone, so a new order may not drop them.
            list.copy(name = asked["name"] ?: list.name, songs = songs + list.songs.filter { held.song(it) == null })
        } ?: missing()
    }

    private fun updated(asked: Asked) {
        val removed = asked.all("songIndexToRemove").mapNotNull(String::toIntOrNull)
        val held = catalogue()
        shelf.change(asked["playlistId"]) { list ->
            // Places are counted among the songs that were listed, which leaves out those whose files are gone.
            val listed = list.songs.indices.filter { held.song(list.songs[it]) != null }
            val places = removed.mapNotNull(listed::getOrNull).toSet()
            val left = list.songs.filterIndexed { index, _ -> index !in places }
            list.copy(name = asked["name"] ?: list.name, songs = left + asked.all("songIdToAdd"))
        } ?: missing()
    }

    fun songs(songs: List<Song>) = songs.json(::song)

    private fun listing(songs: List<Song>) = of("song", songs(songs))

    private fun song(song: Song): JSONObject {
        val plays = shelf.plays(song.id)
        val album = catalogue().album(song.albumId)
        return JSONObject()
            .put("id", song.id).put("isDir", false).put("title", song.title)
            .put("album", song.album).put("albumId", song.albumId)
            .put("artist", song.artist).put("artistId", song.artistId)
            .put("displayAlbumArtist", album?.artist)
            .put("coverArt", song.id)
            .put("track", song.track.above(0)).put("discNumber", song.disc).put("year", song.year.above(0))
            .put("genre", song.genre).put("duration", song.seconds.above(0)).put("size", song.bytes.above(0))
            .put("bitRate", song.kbps.above(0)).put("contentType", song.type)
            .put("created", stamp(song.added * 1000))
            .put("starred", shelf.starred(song.id)?.let(::stamp))
            .put("playCount", plays?.count).put("played", plays?.last?.let(::stamp))
    }

    private fun album(album: Album) = JSONObject()
        .put("id", album.id).put("name", album.name)
        .put("artist", album.artist ?: various).put("artistId", album.artistId)
        .put("coverArt", album.id).put("songCount", album.songs.size).put("duration", album.songs.sumOf { it.seconds })
        .put("year", album.year.above(0)).put("genre", album.genres.firstOrNull())
        .put("created", stamp(album.added * 1000)).put("starred", shelf.starred(album.id)?.let(::stamp))
        .put("playCount", count(album)).put("played", last(album)?.let(::stamp))
        .put("isCompilation", album.artist == null)

    private fun artist(artist: Artist) = JSONObject()
        .put("id", artist.id).put("name", artist.name).put("coverArt", artist.id)
        .put("albumCount", artist.albums.size).put("starred", shelf.starred(artist.id)?.let(::stamp))

    /** A song that left the phone stays on its playlists, so it is back when the file is. */
    private fun held(list: Playlist) = catalogue().let { held -> list.songs.mapNotNull(held::song) }

    private fun playlist(list: Playlist): JSONObject {
        val songs = held(list)
        return JSONObject().put("id", list.id).put("name", list.name).put("owner", USER).put("public", false)
            .put("songCount", songs.size).put("duration", songs.sumOf { it.seconds })
            .put("created", stamp(list.created)).put("changed", stamp(list.changed))
            .put("coverArt", songs.firstOrNull()?.id)
    }

    private fun filled(list: Playlist) = playlist(list).put("entry", held(list).json(::song))

    companion object {
        /** Who the core signs in as. */
        const val USER = "phone"
    }
}

private fun initial(artist: Artist): String =
    folded(artist.name).firstOrNull()?.takeIf(Char::isLetter)?.uppercase() ?: "#"

private fun missing(): Nothing = throw Refusal(70, "there is no such thing")
private fun of(name: String, value: Any): JSONObject = JSONObject().put(name, value)
private inline fun done(work: () -> Unit): JSONObject = JSONObject().also { work() }
private fun <T> List<T>.json(shape: (T) -> JSONObject) = JSONArray(map(shape))
private fun stamp(ms: Long): String = Instant.ofEpochMilli(ms).toString()
private fun <T : Comparable<T>> T.above(floor: T): T? = takeIf { it > floor }

private fun <T> List<T>.page(asked: Asked, count: String, offset: String, usual: Int = 20): List<T> =
    drop((asked.number(offset) ?: 0).coerceAtLeast(0)).take((asked.number(count) ?: usual).coerceAtLeast(0))
