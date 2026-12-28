package org.sonorahq.sonora.files

import java.io.IOException
import org.json.JSONObject

/**
 * Answers the calls of the OpenSubsonic protocol from [shows]. A podcast is an album and an episode
 * a song. The library is what the listener follows, a search looks in the directory of podcasts
 * too, and a heart on a podcast follows it.
 */
class PodcastAnswers(private val shows: Shows, shelf: Shelf, private val changed: () -> Unit) {
    private val library = Answers(shows::library, shelf, "")
    private val known = Answers(shows::known, shelf, "")

    fun to(call: String, asked: Asked): JSONObject = when (call) {
        "search3" -> found(asked)
        "getAlbum" -> {
            try {
                shows.look(asked["id"])
            } catch (error: IOException) {
                throw Refusal(0, "the feed cannot be read")
            }
            known.to(call, asked)
        }
        "getSong", "getArtist", "getStarred2", "getPlaylists", "getPlaylist", "createPlaylist", "updatePlaylist" -> known.to(call, asked)
        "star", "unstar" -> {
            try {
                for (id in asked.all("albumId") + asked.all("id")) if (id.startsWith("al-")) shows.follow(id, call == "star")
            } catch (error: IOException) {
                throw Refusal(0, "the feed cannot be read")
            }
            known.to(call, asked).also { changed() }
        }
        // The home page asks for songs in any order. News is the better answer here.
        "getRandomSongs" -> {
            val newest = shows.library().songs.sortedByDescending { song -> song.added }.take(asked.number("size") ?: 10)
            JSONObject().put("randomSongs", JSONObject().put("song", library.songs(newest)))
        }
        // It would list the same podcasts a second time.
        "getAlbumList2" -> if (asked["type"] == "byYear") JSONObject().put("albumList2", JSONObject()) else library.to(call, asked)
        // No podcast is like another only because it is one, so nothing follows an episode by itself.
        "getSimilarSongs" -> JSONObject().put("similarSongs", JSONObject())
        "getSimilarSongs2" -> JSONObject().put("similarSongs2", JSONObject())
        else -> library.to(call, asked)
    }

    private fun found(asked: Asked): JSONObject {
        val answer = library.to("search3", asked)
        val query = asked["query"].orEmpty().trim('"').trim()
        val wanted = asked.number("albumCount") ?: 20
        if (query.isEmpty() || wanted <= 0 || (asked.number("albumOffset") ?: 0) > 0) return answer
        val elsewhere = try {
            shows.find(query)
        } catch (error: IOException) {
            // Without the directory there is still what is followed.
            return answer
        }
        val albums = answer.getJSONObject("searchResult3").getJSONArray("album")
        val there = albums.objects().map { it.getString("id") }.toSet()
        for (show in elsewhere.filter { it.albumId !in there }.take(wanted - there.size)) albums.put(
            JSONObject().put("id", show.albumId).put("name", show.title).put("artist", show.author).put("coverArt", show.albumId)
                .put("songCount", show.count).put("duration", 0).put("created", "1970-01-01T00:00:00Z"),
        )
        return answer
    }
}
