package org.sonorahq.sonora.files

import android.util.Log
import java.io.BufferedInputStream
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * Hands the songs on the phone to the core over the OpenSubsonic protocol. It listens on the
 * phone's own loopback address, so nothing outside the phone reaches it, and answers only requests
 * signed with [password], so no other app does either.
 */
class Server(private val password: String, private val answers: Answers, private val media: Media) {
    private val workers = Executors.newCachedThreadPool { work -> Thread(work, "files").apply { isDaemon = true } }
    private val socket = ServerSocket()

    /** Fails when something else holds the port. */
    fun start() {
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(InetAddress.getByName(HOST), PORT), 64)
        workers.execute {
            while (!socket.isClosed) try {
                val caller = socket.accept()
                workers.execute { serve(caller) }
            } catch (error: IOException) {
                if (!socket.isClosed) Log.w(TAG, "a caller was lost", error)
            }
        }
    }

    fun stop() {
        socket.close()
        workers.shutdown()
    }

    private fun serve(caller: Socket) = try {
        caller.use {
            caller.soTimeout = PATIENCE
            val request = readRequest(BufferedInputStream(caller.getInputStream()))
            if (request != null) answer(request, caller.getOutputStream())
        }
    } catch (error: IOException) {
        // The core hangs up on a song that was skipped.
        Log.d(TAG, "a caller hung up: ${error.message}")
    } catch (error: RuntimeException) {
        Log.w(TAG, "a request failed", error)
    }

    private fun answer(request: Request, out: OutputStream) {
        val call = request.path.removePrefix("/rest/").removeSuffix(".view")
        if (!request.path.startsWith("/rest/")) return out.head("404 Not Found", "text/plain", 0)
        val asked = request.asked
        val reply = try {
            if (!signed(asked, Answers.USER, password)) throw Refusal(40, "wrong username or password")
            when (call) {
                "stream", "download" -> return song(request, out)
                "getCoverArt" -> return cover(asked, out)
                else -> envelope("ok", answers.to(call, asked))
            }
        } catch (refusal: Refusal) {
            envelope("failed", JSONObject().put("error", JSONObject().put("code", refusal.code).put("message", refusal.message)))
        }
        val body = reply.toString().toByteArray()
        out.head("200 OK", "application/json", body.size.toLong())
        out.write(body)
    }

    private fun song(request: Request, out: OutputStream) {
        val (file, type) = media.open(request.asked["id"]) ?: throw Refusal(70, "the song is gone")
        file.use {
            val length = file.statSize
            val span = span(request.range, length) ?: return out.head("416 Range Not Satisfiable", type, 0, "Content-Range: bytes */$length")
            val size = span.last - span.first + 1
            if (request.range == null) out.head("200 OK", type, size, "Accept-Ranges: bytes")
            else out.head("206 Partial Content", type, size, "Accept-Ranges: bytes", "Content-Range: bytes ${span.first}-${span.last}/$length")
            if (request.method == "HEAD") return
            FileInputStream(file.fileDescriptor).use { from ->
                from.channel.position(span.first)
                val chunk = ByteArray(64 * 1024)
                var left = size
                while (left > 0) {
                    val read = from.read(chunk, 0, minOf(left, chunk.size.toLong()).toInt())
                    if (read < 0) return
                    out.write(chunk, 0, read)
                    left -= read
                }
            }
        }
    }

    private fun cover(asked: Asked, out: OutputStream) {
        val picture = media.cover(asked["id"], asked.number("size")) ?: return out.head("404 Not Found", "text/plain", 0)
        out.head("200 OK", "image/jpeg", picture.size.toLong())
        out.write(picture)
    }

    private fun envelope(status: String, held: JSONObject) = JSONObject().put(
        "subsonic-response",
        held.put("status", status).put("version", "1.16.1").put("type", "sonora").put("serverVersion", "1").put("openSubsonic", true),
    )

    private fun OutputStream.head(status: String, type: String, length: Long, vararg more: String) = write(
        (listOf("HTTP/1.1 $status", "Content-Type: $type", "Content-Length: $length", "Connection: close") + more)
            .joinToString("\r\n", postfix = "\r\n\r\n").toByteArray(),
    )

    companion object {
        private const val TAG = "Sonora"
        private const val HOST = "127.0.0.1"
        /** Fixed, since the core keeps the address with the account. */
        private const val PORT = 47_533
        private const val PATIENCE = 30_000
        const val ADDRESS = "http://$HOST:$PORT"
    }
}
