package org.sonorahq.sonora.files

import java.io.InputStream
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/** One episode of a podcast. [published] is in milliseconds, and zero where the feed does not say. */
data class Episode(
    val number: Long,
    val title: String,
    val url: String,
    val type: String,
    val seconds: Long,
    val published: Long,
    val picture: String?,
)

/** A podcast as its feed describes it, the newest episode first. */
data class Show(val feed: String, val title: String, val author: String?, val picture: String?, val episodes: List<Episode>) {
    val number get() = number(feed)
    val albumId get() = "al-$number"
}

/** How many episodes of a podcast are kept. A few daily ones have many thousands. */
private const val MOST = 1000

/** A number that stays the same for the same [text], since feeds number nothing. */
internal fun number(text: String): Long = md5(text).take(15).toLong(16)

/** Reads the RSS feed a podcast is published as. Fails with a `SAXException` when it is none. */
internal fun readFeed(address: String, from: InputStream): Show {
    val reader = FeedReader(address)
    val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
    factory.newSAXParser().parse(InputSource(from), reader)
    if (!reader.isFeed) throw org.xml.sax.SAXException("this is no feed")
    return Show(
        address, reader.title.ifEmpty { address }, reader.author, reader.picture,
        reader.episodes.distinctBy { it.number }.sortedByDescending { it.published }.take(MOST),
    )
}

private class FeedReader(private val address: String) : DefaultHandler() {
    var isFeed = false
    var title = ""
    var author: String? = null
    var picture: String? = null
    val episodes = mutableListOf<Episode>()

    private val path = ArrayDeque<String>()
    private val text = StringBuilder()
    private var item: HashMap<String, String>? = null

    /** Feeds may point at files elsewhere for the parser to read, which no podcast needs. */
    override fun resolveEntity(publicId: String?, systemId: String?) = InputSource("".reader())

    override fun startElement(uri: String, name: String, qualified: String, attributes: Attributes) {
        path += if ("itunes" in uri.lowercase()) "itunes:$name" else name
        text.clear()
        val here = path.last()
        if (here == "channel") isFeed = true
        if (here == "item") item = HashMap()
        val picture = attributes.getValue("href").takeIf { here == "itunes:image" }
        if (picture != null) item?.put("picture", picture) ?: run { this.picture = picture }
        if (here == "enclosure") item?.let {
            it["url"] = attributes.getValue("url").orEmpty().trim()
            it["type"] = attributes.getValue("type").orEmpty()
        }
    }

    override fun characters(letters: CharArray, start: Int, length: Int) {
        text.appendRange(letters, start, start + length)
    }

    override fun endElement(uri: String, name: String, qualified: String) {
        val here = path.removeLast()
        val within = path.lastOrNull()
        val said = text.toString().trim()
        text.clear()
        val held = item
        when {
            here == "item" -> {
                held?.let(::episode)?.let(episodes::add)
                item = null
            }
            held != null -> if (within == "item" && here in KEPT) held.putIfAbsent(here, said)
            within == "channel" && here == "title" -> title = said
            within == "channel" && here == "itunes:author" -> author = said.ifEmpty { null }
            within == "image" && here == "url" && picture == null -> picture = said.ifEmpty { null }
        }
    }

    /** The episode of an item, or nothing for a note or a video. */
    private fun episode(held: Map<String, String>): Episode? {
        val url = held["url"]?.takeIf(::isWeb) ?: return null
        val type = held["type"].orEmpty()
        val sounds = type.startsWith("audio/") || url.substringBefore('?').substringAfterLast('.').lowercase() in SOUNDS
        if (!sounds) return null
        return Episode(
            number(address + "\n" + (held["guid"]?.ifEmpty { null } ?: url)), held["title"]?.ifEmpty { null } ?: url, url,
            type.takeIf { it.startsWith("audio/") } ?: "audio/mpeg", seconds(held["itunes:duration"]), moment(held["pubDate"]), held["picture"],
        )
    }

    private companion object {
        val KEPT = setOf("title", "guid", "pubDate", "itunes:duration")
        val SOUNDS = setOf("mp3", "m4a", "aac", "ogg", "opus")
    }
}

internal fun isWeb(address: String) = address.startsWith("https://", true) || address.startsWith("http://", true)

/** A length as feeds write it: `3723`, `62:03` or `1:02:03`. */
internal fun seconds(text: String?): Long {
    val parts = text.orEmpty().trim().split(':').map { it.substringBefore('.').toLongOrNull() ?: return 0 }
    return if (parts.size > 3) 0 else parts.fold(0L) { sum, part -> sum * 60 + part }
}

/** The date of an episode in milliseconds. Zones are named as often as they are counted. */
internal fun moment(text: String?): Long {
    val said = text.orEmpty().trim().substringAfter(", ")
    return listOf("d MMM yyyy HH:mm:ss z", "d MMM yyyy HH:mm z")
        .firstNotNullOfOrNull { SimpleDateFormat(it, Locale.US).parse(said, ParsePosition(0)) }?.time ?: 0
}
