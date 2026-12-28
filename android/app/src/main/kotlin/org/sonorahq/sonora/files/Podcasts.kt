package org.sonorahq.sonora.files

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.sonorahq.sonora.R

/**
 * Podcasts as a source of their own. No service plays them through the core, so they come from the
 * public feeds their makers publish them in.
 */
object Podcasts : OwnSource("podcasts", 47_534, R.string.podcasts) {
    private const val PATIENCE = 15_000
    private const val LARGEST_PICTURE = 12 shl 20
    /** A feed longer than this is no feed. */
    private const val LARGEST_FEED = 64 shl 20

    private val shows by lazy { Shows(context.filesDir.resolve("podcasts")) { address -> Capped(ask(address).also(::check).inputStream, LARGEST_FEED) } }
    private val reader = Executors.newSingleThreadExecutor { work -> Thread(work, "podcasts").apply { isDaemon = true } }

    override fun server(port: Int, password: String): Server {
        val answers = PodcastAnswers(shows, Shelf(context.filesDir.resolve("podcasts.json"))) { changed() }
        return Server(port, password, answers::to, ::send, ::cover)
    }

    override fun look() = refresh(all = false)

    /** Reads the feeds that are followed again, only those due for it or [all] of them. */
    fun refresh(all: Boolean) = reader.execute { if (slug.value != null && shows.refresh(all)) changed() }

    /** What a feed says of an episode the core hands out, such as when it was published. */
    fun episode(id: String): Episode? = shows.episode(id)

    /** Passes an episode on from where its maker keeps it, with the ranges the core asks for. */
    private fun send(request: Request, out: OutputStream) {
        val episode = shows.episode(request.asked["id"]) ?: throw Refusal(70, "the episode is gone")
        val from = ask(episode.url, request.range)
        try {
            val code = from.responseCode
            if (code !in listOf(200, 206, 416)) throw Refusal(70, "the episode is not there: $code")
            val more = listOf("Content-Range", "Accept-Ranges").mapNotNull { name -> from.getHeaderField(name)?.let { "$name: $it" } }
            val type = from.contentType?.takeIf { it.startsWith("audio/") } ?: episode.type
            val status = when (code) {
                200 -> "200 OK"
                206 -> "206 Partial Content"
                else -> "416 Range Not Satisfiable"
            }
            out.head(status, type, if (code == 416) 0 else from.contentLengthLong.takeIf { it >= 0 }, *more.toTypedArray())
            if (code != 416 && request.method != "HEAD") from.inputStream.use { it.copyTo(out, 64 * 1024) }
        } finally {
            from.disconnect()
        }
    }

    private fun cover(id: String?, edge: Int?): ByteArray? {
        val address = shows.picture(id)?.takeIf(::isWeb) ?: return null
        return shrunk(Capped(ask(address).also(::check).inputStream, LARGEST_PICTURE).use(InputStream::readBytes), edge)
    }

    private fun check(from: HttpURLConnection) {
        if (from.responseCode != 200) throw IOException("${from.url.host} answers ${from.responseCode}")
    }

    /** Asks for an address and follows it to where it leads, from http to https too. */
    private fun ask(address: String, range: String? = null): HttpURLConnection {
        var at = URL(address)
        repeat(10) {
            val from = at.openConnection() as? HttpURLConnection ?: throw IOException("$at is not on the web")
            from.connectTimeout = PATIENCE
            from.readTimeout = PATIENCE
            from.instanceFollowRedirects = false
            from.setRequestProperty("User-Agent", "Sonora")
            if (range != null) {
                from.setRequestProperty("Range", range)
                from.setRequestProperty("Accept-Encoding", "identity")
            }
            if (from.responseCode !in listOf(301, 302, 303, 307, 308)) return from
            val next = from.getHeaderField("Location") ?: throw IOException("$at leads nowhere")
            from.disconnect()
            at = URL(at, next)
        }
        throw IOException("$address leads in circles")
    }
}

/** Fails once more than [left] bytes were read, so nothing endless fills the memory. */
internal class Capped(from: InputStream, private var left: Int) : java.io.FilterInputStream(from) {
    override fun read(): Int = super.read().also { if (it >= 0) count(1) }
    override fun read(into: ByteArray, start: Int, length: Int): Int = super.read(into, start, length).also { if (it > 0) count(it) }

    private fun count(read: Int) {
        left -= read
        if (left < 0) throw IOException("too long")
    }
}
