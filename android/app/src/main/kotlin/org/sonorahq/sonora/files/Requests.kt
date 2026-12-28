package org.sonorahq.sonora.files

import java.io.InputStream
import java.net.URLDecoder

/** A request as it came in, with the parameters of its address and of a form in its body together. */
class Request(val method: String, val path: String, val asked: Asked, val range: String?)

private const val LONGEST_LINE = 1 shl 20
private const val LONGEST_BODY = 4 shl 20

/** Reads one request, or nothing when the other side sends none that makes sense. */
fun readRequest(from: InputStream): Request? {
    val (method, target) = from.line()?.split(' ')?.takeIf { it.size == 3 } ?: return null
    val headers = HashMap<String, String>()
    while (true) {
        val line = from.line() ?: return null
        if (line.isEmpty()) break
        headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
    }
    val length = headers["content-length"]?.toIntOrNull() ?: 0
    if (length !in 0..LONGEST_BODY) return null
    val body = ByteArray(length)
    var read = 0
    while (read < length) read += from.read(body, read, length - read).also { if (it < 0) return null }
    val form = if (headers["content-type"]?.startsWith("application/x-www-form-urlencoded") == true) String(body) else ""
    return Request(method, target.substringBefore('?'), Asked(parameters(target.substringAfter('?', "") + "&" + form)), headers["range"])
}

private fun InputStream.line(): String? {
    val line = StringBuilder()
    while (true) {
        when (val byte = read()) {
            -1 -> return null
            '\n'.code -> return line.toString().removeSuffix("\r")
            else -> line.append(byte.toChar())
        }
        if (line.length > LONGEST_LINE) return null
    }
}

internal fun parameters(query: String): Map<String, List<String>> = query.split('&').filter(String::isNotEmpty)
    .groupBy({ decoded(it.substringBefore('=')) }, { decoded(it.substringAfter('=', "")) })

private fun decoded(text: String): String = try {
    URLDecoder.decode(text, "UTF-8")
} catch (error: IllegalArgumentException) {
    text
}

/**
 * The bytes a `Range` header asks for of a file [length] bytes long. The whole file when it asks
 * for none or in a form that is not understood, and nothing when it starts past the end.
 */
internal fun span(header: String?, length: Long): LongRange? {
    val whole = 0 until length
    val (from, to) = Regex("""bytes=(\d*)-(\d*)""").matchEntire(header ?: return whole)?.destructured ?: return whole
    val first = from.toLongOrNull()
    val last = to.toLongOrNull()
    return when {
        first == null && last == null -> whole
        first == null -> (length - last!!).coerceAtLeast(0) until length
        first >= length -> null
        else -> first..minOf(last ?: Long.MAX_VALUE, length - 1)
    }
}

/** Whether a request is signed with [password], as the protocol does it: its hash with a salt. */
internal fun signed(asked: Asked, user: String, password: String): Boolean {
    val salt = asked["s"] ?: return false
    val token = asked["t"] ?: return false
    return asked["u"] == user && java.security.MessageDigest.isEqual(md5(password + salt).toByteArray(), token.lowercase().toByteArray())
}
