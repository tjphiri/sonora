package org.sonorahq.sonora.files

import org.json.JSONException
import org.json.JSONObject

/** A folder with audio somewhere inside it, and how many of its [songs] the library uses. */
data class Folder(val path: String, val name: String, val used: Int, val songs: Int, val opens: Boolean)

/**
 * Which folders of the phone the library is made of. A rule for a folder counts for everything
 * inside it, until a folder further in has a rule of its own. Without any rule, a folder is used
 * when [fresh] is set and Android takes its files for music rather than ringtones or recordings.
 */
data class Folders(val fresh: Boolean = true, private val rules: Map<String, Boolean> = emptyMap()) {
    fun takes(song: Song): Boolean = rule(song.folder) ?: (fresh && song.music)

    private fun rule(folder: String): Boolean? {
        var at = folder
        while (true) {
            rules[at]?.let { return it }
            if ('/' !in at) return null
            at = at.substringBeforeLast('/')
        }
    }

    /** Uses a folder with all that is inside it, or none of it. */
    fun with(folder: String, on: Boolean) = copy(rules = rules.filterKeys { !it.within(folder) } + (folder to on))

    /**
     * Says whether folders that turn up later are used. When they are not, what is used right now
     * is written down folder by folder, so nothing that is here changes.
     */
    fun withFresh(on: Boolean, songs: List<Song>): Folders {
        if (on) return copy(fresh = true)
        val now = songs.groupBy { it.folder }.mapValues { (_, held) -> held.any(::takes) }
        return Folders(false, now)
    }

    /** The folders right inside [parent] that have audio in them, or the storages of the phone for none. */
    fun inside(parent: String?, songs: List<Song>): List<Folder> = songs
        .filter { parent == null || it.folder != parent && it.folder.within(parent) }
        .groupBy { song ->
            val from = if (parent == null) 0 else parent.length + 1
            song.folder.indexOf('/', from).let { if (it < 0) song.folder else song.folder.substring(0, it) }
        }
        .map { (path, held) -> Folder(path, path.substringAfterLast('/'), held.count(::takes), held.size, held.any { it.folder != path }) }
        .sortedBy { folded(it.name) }

    fun written(): String = JSONObject().put("fresh", fresh).put("rules", JSONObject(rules as Map<*, *>)).toString()

    companion object {
        fun read(text: String?): Folders {
            if (text == null) return Folders()
            return try {
                val kept = JSONObject(text)
                val rules = kept.getJSONObject("rules")
                Folders(kept.getBoolean("fresh"), rules.keys().asSequence().associateWith(rules::getBoolean))
            } catch (_: JSONException) {
                Folders()
            }
        }
    }
}

private fun String.within(folder: String) = this == folder || startsWith("$folder/")
