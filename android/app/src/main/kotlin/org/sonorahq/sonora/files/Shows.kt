package org.sonorahq.sonora.files

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneOffset
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.xml.sax.SAXException

/** A podcast as the directory lists it, before anyone looked into its feed. */
data class Listed(val feed: String, val title: String, val author: String?, val picture: String?, val count: Int) {
    val albumId get() = "al-${number(feed)}"
}

/**
 * The podcasts the listener follows, and those they only looked at. Every one is a file in [folder],
 * so an episode in the queue or on a playlist still plays after the app started over. [fetch] reads
 * an address of the web. Safe to use from several threads.
 */
class Shows(private val folder: File, private val now: () -> Long = System::currentTimeMillis, private val fetch: (String) -> InputStream) {
    private class Kept(val show: Show, val followed: Boolean, val read: Long)

    private val kept = LinkedHashMap<String, Kept>()
    private val listed = HashMap<String, Listed>()
    private val asked = object : LinkedHashMap<String, List<Listed>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<Listed>>) = size > 20
    }
    private val asking = Any()
    private var library: Catalogue? = null
    private var known: Catalogue? = null

    init {
        folder.mkdirs()
        for (file in folder.listFiles { file -> file.extension == "json" }.orEmpty()) try {
            val held = JSONObject(file.readText()).let(::read)
            if (!held.followed && now() - held.read > LOOKED_AT) file.delete() else kept[held.show.albumId] = held
        } catch (error: JSONException) {
            file.renameTo(File(file.path + ".broken"))
        }
    }

    /** What the listener follows. */
    @Synchronized fun library(): Catalogue = library ?: catalogue(kept.values.filter { it.followed }).also { library = it }

    /** Everything that can be opened and played, whether it is followed or not. */
    @Synchronized fun known(): Catalogue = known ?: catalogue(kept.values).also { known = it }

    @Synchronized fun followed(): List<Show> = kept.values.filter { it.followed }.map { it.show }

    @Synchronized fun episode(id: String?): Episode? =
        known().song(id)?.let { song -> kept[song.albumId]?.show?.episodes?.find { it.number == song.number } }

    /** The address of the picture of an episode, a podcast or whoever makes it. */
    fun picture(id: String?): String? {
        val show = known().song(id)?.albumId ?: known().artist(id)?.albums?.firstOrNull()?.id ?: id
        val episode = episode(id)
        return synchronized(this) { episode?.picture ?: kept[show]?.show?.picture ?: listed[show]?.picture }
    }

    /**
     * Podcasts the directory finds for [query], or the one whose feed [query] is the address of. The
     * core asks for songs, albums and artists apart, so the last answers are kept.
     */
    fun find(query: String): List<Listed> = synchronized(asking) {
        synchronized(this) { asked[query] } ?: search(query).also { found ->
            synchronized(this) {
                asked[query] = found
                for (show in found) listed[show.albumId] = show
            }
        }
    }

    private fun search(query: String): List<Listed> {
        if (isWeb(query)) return try {
            open(query).let { listOf(Listed(it.feed, it.title, it.author, it.picture, it.episodes.size)) }
        } catch (_: IOException) {
            // Whatever is there, it is no podcast.
            emptyList()
        }
        val found = fetch(DIRECTORY + java.net.URLEncoder.encode(query, "UTF-8")).use { it.reader().readText() }
        return try {
            JSONObject(found).getJSONArray("results").objects().filter { isWeb(it.optString("feedUrl")) }.map {
                Listed(
                    it.getString("feedUrl"), it.getString("collectionName"), it.optString("artistName").ifEmpty { null },
                    it.optString("artworkUrl600").ifEmpty { null }, it.optInt("trackCount"),
                )
            }.distinctBy { it.feed }
        } catch (error: JSONException) {
            throw IOException("the directory makes no sense", error)
        }
    }

    /** Reads the feed of a podcast that was found before, unless it was read lately. */
    fun look(albumId: String?) {
        val (held, feed) = synchronized(this) { kept[albumId] to (kept[albumId]?.show?.feed ?: listed[albumId]?.feed) }
        if (feed == null || held != null && now() - held.read < FRESH) return
        try {
            open(feed)
        } catch (error: IOException) {
            // An older reading is better than none.
            if (held == null) throw error
        }
    }

    fun follow(albumId: String, on: Boolean) {
        if (on) look(albumId)
        synchronized(this) { kept[albumId]?.let { keep(Kept(it.show, on, it.read)) } }
    }

    /** Reads the feeds that are followed and not [FRESH] any more, and says whether one had news. */
    fun refresh(all: Boolean = false): Boolean {
        val due = synchronized(this) { kept.values.filter { it.followed && (all || now() - it.read >= FRESH) } }
        return due.count { held ->
            try {
                open(held.show.feed) != held.show
            } catch (_: IOException) {
                false
            }
        } > 0
    }

    private fun open(feed: String): Show {
        val show = try {
            fetch(feed).use { readFeed(feed, it) }
        } catch (error: SAXException) {
            throw IOException("$feed is no podcast", error)
        }
        synchronized(this) { keep(Kept(show, kept[show.albumId]?.followed == true, now())) }
        return show
    }

    private fun keep(held: Kept) {
        kept[held.show.albumId] = held
        library = null
        known = null
        val file = folder.resolve("${held.show.number}.json")
        val fresh = File(file.path + ".new")
        fresh.writeText(written(held).toString())
        Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** Podcasts as the albums and songs the rest of the app knows. The newest episode is the first song. */
    private fun catalogue(held: Collection<Kept>) = Catalogue(
        held.flatMap { (show) ->
            show.episodes.mapIndexed { index, episode ->
                Song(
                    number = episode.number, title = episode.title, artist = show.title, album = show.title,
                    albumNumber = show.number, albumArtist = show.author, track = index + 1,
                    year = if (episode.published > 0) Instant.ofEpochMilli(episode.published).atZone(ZoneOffset.UTC).year else 0,
                    seconds = episode.seconds, type = episode.type, added = episode.published / 1000,
                )
            }
        },
    )

    private operator fun Kept.component1() = show

    private fun written(held: Kept) = JSONObject()
        .put("feed", held.show.feed).put("title", held.show.title).put("author", held.show.author).put("picture", held.show.picture)
        .put("followed", held.followed).put("read", held.read)
        .put(
            "episodes",
            JSONArray(
                held.show.episodes.map {
                    JSONObject().put("number", it.number).put("title", it.title).put("url", it.url).put("type", it.type)
                        .put("seconds", it.seconds).put("published", it.published).put("picture", it.picture)
                },
            ),
        )

    private fun read(from: JSONObject): Kept {
        fun JSONObject.text(name: String) = if (has(name)) getString(name) else null
        val episodes = from.getJSONArray("episodes").objects().map {
            Episode(
                it.getLong("number"), it.getString("title"), it.getString("url"), it.getString("type"),
                it.getLong("seconds"), it.getLong("published"), it.text("picture"),
            )
        }
        val show = Show(from.getString("feed"), from.getString("title"), from.text("author"), from.text("picture"), episodes)
        return Kept(show, from.getBoolean("followed"), from.getLong("read"))
    }

    private companion object {
        /** Apple's directory, which nearly every podcast is in and which asks for no account. */
        const val DIRECTORY = "https://itunes.apple.com/search?media=podcast&limit=20&term="
        /** How long a feed counts as up to date. */
        const val FRESH = 60 * 60 * 1000L
        /** How long a podcast that is not followed is remembered. */
        const val LOOKED_AT = 30 * 24 * 60 * 60 * 1000L
    }
}
