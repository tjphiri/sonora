package org.sonorahq.sonora.files

import java.security.MessageDigest

/** A song on the phone, as the system's index of media describes it. */
data class Song(
    val number: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    val albumNumber: Long,
    val albumArtist: String? = null,
    val track: Int = 0,
    val disc: Int = 1,
    val year: Int = 0,
    val genre: String? = null,
    val seconds: Long = 0,
    val bytes: Long = 0,
    val type: String = "audio/mpeg",
    val added: Long = 0,
    /** Where the file lies: the storage and the folders in it, as in `external_primary/Music/Homogenic`. */
    val folder: String = "",
    /** Whether Android takes it for music, and not for a ringtone or a recording. */
    val music: Boolean = true,
) {
    val id get() = "so-$number"
    val albumId get() = "al-$albumNumber"
    val artistId get() = artist?.let(::artistId)
    /** The average. The index names that of the first second, which is far off for a variable one. */
    val kbps get() = if (seconds > 0) (bytes * 8 / 1000 / seconds).toInt() else 0
}

data class Album(val id: String, val songs: List<Song>) {
    val name = songs.firstNotNullOfOrNull { it.album }.orEmpty()
    /** Whose it is. Nobody's when its songs name several people and no artist of the album. */
    val artist: String? = songs.firstNotNullOfOrNull { it.albumArtist }
        ?: songs.mapNotNull { it.artist }.distinctBy(::folded).singleOrNull()
    val artistId = artist?.let(::artistId)
    val year = songs.maxOf { it.year }
    val added = songs.maxOf { it.added }
    val genres = songs.mapNotNull { it.genre }.distinctBy(::folded)
}

data class Artist(val id: String, val name: String, val albums: List<Album>)

/** Everything on the phone, sorted into albums and artists. It never changes, a new scan makes another. */
class Catalogue(songs: List<Song>) {
    val songs = songs.sortedBy { folded(it.title) }
    private val byId = songs.associateBy { it.id }

    val albums = songs.groupBy { it.albumId }
        .map { (id, held) -> Album(id, held.sortedWith(compareBy({ it.disc }, { it.track }, { folded(it.title) }))) }
        .sortedBy { folded(it.name) }
    private val albumsById = albums.associateBy { it.id }

    val artists = buildMap<String, Pair<String, LinkedHashSet<Album>>> {
        for (album in albums) for (name in listOf(album.artist) + album.songs.map { it.artist }) {
            if (name != null) getOrPut(artistId(name)) { name to LinkedHashSet() }.second += album
        }
    }.map { (id, held) -> Artist(id, held.first, held.second.toList()) }.sortedBy { folded(it.name) }
    private val artistsById = artists.associateBy { it.id }

    fun song(id: String?) = byId[id]
    fun album(id: String?) = albumsById[id]
    fun artist(id: String?) = artistsById[id]
    fun by(artistId: String?) = songs.filter { it.artistId == artistId || album(it.albumId)?.artistId == artistId }
    fun inGenre(genre: String?) = songs.filter { it.genre != null && folded(it.genre) == folded(genre.orEmpty()) }

    /** The songs that have every word of [query] in their title, artist or album. None asks for all of them. */
    fun findSongs(query: String) = songs.matching(query) { listOfNotNull(it.title, it.artist, it.album) }
    fun findAlbums(query: String) = albums.matching(query) { listOfNotNull(it.name, it.artist) }
    fun findArtists(query: String) = artists.matching(query) { listOf(it.name) }

    /** Matches of the name itself come before those of the artist or album around it. */
    private fun <T> List<T>.matching(query: String, texts: (T) -> List<String>): List<T> {
        val words = folded(query).split(' ').filter(String::isNotEmpty)
        if (words.isEmpty()) return this
        return map { it to texts(it).map(::folded) }
            .filter { (_, texts) -> words.all { word -> texts.any { word in it } } }
            .sortedBy { (_, texts) -> if (words.all { it in texts.first() }) 0 else 1 }
            .map { it.first }
    }
}

private val accents = Regex("\\p{M}+")

/** Text without case and accents, which is how names are compared and searched. */
internal fun folded(text: String): String =
    java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replace(accents, "").lowercase().trim()

/** An artist's id comes from the name, since the index numbers the artists of albums and songs apart. */
internal fun artistId(name: String) = "ar-" + md5(name.trim().lowercase()).take(16)

internal fun md5(text: String): String =
    MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
