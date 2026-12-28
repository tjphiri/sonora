package org.sonorahq.sonora.files

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class Plays(val count: Int, val last: Long)

data class Playlist(val id: String, val name: String, val songs: List<String>, val created: Long, val changed: Long)

/**
 * What the listener did with the songs on the phone: hearts, playlists and plays. Kept in [file],
 * since the system's index has no room for it. Safe to use from several threads.
 */
class Shelf(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private val stars = LinkedHashMap<String, Long>()
    private val plays = HashMap<String, Plays>()
    private val playlists = LinkedHashMap<String, Playlist>()

    init {
        // A file that cannot be read is put aside rather than written over.
        if (file.exists()) try {
            read(JSONObject(file.readText()))
        } catch (error: org.json.JSONException) {
            stars.clear()
            plays.clear()
            playlists.clear()
            file.renameTo(File(file.path + ".broken"))
        }
    }

    @Synchronized fun starred(id: String): Long? = stars[id]
    @Synchronized fun plays(id: String): Plays? = plays[id]
    @Synchronized fun playlists(): List<Playlist> = playlists.values.toList()
    @Synchronized fun playlist(id: String?): Playlist? = playlists[id]

    @Synchronized
    fun star(ids: List<String>, on: Boolean) {
        for (id in ids) if (on) stars.putIfAbsent(id, now()) else stars.remove(id)
        write()
    }

    @Synchronized
    fun played(id: String, at: Long) {
        val before = plays[id]
        plays[id] = Plays((before?.count ?: 0) + 1, maxOf(at, before?.last ?: 0))
        write()
    }

    @Synchronized
    fun create(name: String, songs: List<String>): Playlist {
        val made = Playlist("pl-" + UUID.randomUUID(), name, songs, now(), now())
        playlists[made.id] = made
        write()
        return made
    }

    /** Changes a playlist and answers it, or nothing when there is none by that [id]. */
    @Synchronized
    fun change(id: String?, work: (Playlist) -> Playlist): Playlist? {
        val changed = work(playlists[id] ?: return null).copy(changed = now())
        playlists[changed.id] = changed
        write()
        return changed
    }

    @Synchronized
    fun delete(id: String?): Boolean = (playlists.remove(id) != null).also { if (it) write() }

    private fun read(kept: JSONObject) {
        kept.getJSONObject("stars").let { for (id in it.keys()) stars[id] = it.getLong(id) }
        kept.getJSONObject("plays").let {
            for (id in it.keys()) it.getJSONArray(id).let { held -> plays[id] = Plays(held.getInt(0), held.getLong(1)) }
        }
        for (held in kept.getJSONArray("playlists").objects()) {
            val songs = held.getJSONArray("songs")
            val id = held.getString("id")
            playlists[id] = Playlist(
                id, held.getString("name"), List(songs.length(), songs::getString), held.getLong("created"), held.getLong("changed"),
            )
        }
    }

    /** Writes beside the file first, so the app may end at any moment. */
    private fun write() {
        val kept = JSONObject()
            .put("stars", JSONObject(stars as Map<*, *>))
            .put("plays", JSONObject().also { for ((id, held) in plays) it.put(id, JSONArray(listOf(held.count, held.last))) })
            .put(
                "playlists",
                JSONArray(
                    playlists.values.map {
                        JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songs))
                            .put("created", it.created).put("changed", it.changed)
                    },
                ),
            )
        val fresh = File(file.path + ".new")
        fresh.writeText(kept.toString())
        Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}

internal fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)
