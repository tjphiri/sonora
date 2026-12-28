package org.sonorahq.sonora.files

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore.Audio.AudioColumns
import android.provider.MediaStore.Audio.Media as Files
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream

/** Reads the songs on the phone, their audio and their pictures from the system's index of media. */
class Media(private val context: Context, private val catalogue: () -> Catalogue) {
    /** Every audio file, or none while the listener has not let the app read them. */
    fun scan(): List<Song> {
        val rich = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        // Before Android 11 the index names no genre, and keeps the disc in the thousands of the track.
        val columns = listOf(
            Files._ID, AudioColumns.TITLE, AudioColumns.ARTIST, AudioColumns.ALBUM, AudioColumns.ALBUM_ID, AudioColumns.TRACK,
            AudioColumns.YEAR, AudioColumns.DURATION, AudioColumns.SIZE, AudioColumns.MIME_TYPE, AudioColumns.DATE_ADDED, AudioColumns.IS_MUSIC,
        ) + if (Build.VERSION.SDK_INT >= 29) listOf(AudioColumns.VOLUME_NAME, AudioColumns.RELATIVE_PATH) else {
            @Suppress("DEPRECATION") // Nothing else names the folder before Android 10.
            listOf(AudioColumns.DATA)
        } + if (rich) listOf(AudioColumns.ALBUM_ARTIST, AudioColumns.GENRE, AudioColumns.DISC_NUMBER) else emptyList()
        val found = try {
            context.contentResolver.query(Files.EXTERNAL_CONTENT_URI, columns.toTypedArray(), null, null, null)
        } catch (error: SecurityException) {
            null
        }
        return found?.use { rows ->
            val at = columns.associateWith(rows::getColumnIndexOrThrow)
            fun text(name: String) = at[name]?.let(rows::getString)?.trim()?.takeIf { it.isNotEmpty() && it != UNKNOWN }
            fun number(name: String) = at[name]?.let(rows::getLong) ?: 0
            // A tag may say `3/12`, which the index hands on as it is.
            fun place(name: String) = text(name)?.substringBefore('/')?.trim()?.toIntOrNull() ?: 0
            List(rows.count) {
                rows.moveToPosition(it)
                val track = place(AudioColumns.TRACK)
                Song(
                    number = number(Files._ID),
                    title = text(AudioColumns.TITLE).orEmpty(),
                    artist = text(AudioColumns.ARTIST),
                    album = text(AudioColumns.ALBUM),
                    albumNumber = number(AudioColumns.ALBUM_ID),
                    albumArtist = text(AudioColumns.ALBUM_ARTIST),
                    track = track % 1000,
                    disc = (if (rich) place(AudioColumns.DISC_NUMBER) else track / 1000).coerceAtLeast(1),
                    year = number(AudioColumns.YEAR).toInt(),
                    genre = text(AudioColumns.GENRE),
                    seconds = number(AudioColumns.DURATION) / 1000,
                    bytes = number(AudioColumns.SIZE),
                    type = text(AudioColumns.MIME_TYPE) ?: "application/octet-stream",
                    added = number(AudioColumns.DATE_ADDED),
                    folder = if (Build.VERSION.SDK_INT >= 29) listOfNotNull(text(AudioColumns.VOLUME_NAME), text(AudioColumns.RELATIVE_PATH)?.trim('/')?.ifEmpty { null }).joinToString("/")
                    else folder(@Suppress("DEPRECATION") text(AudioColumns.DATA).orEmpty()),
                    music = number(AudioColumns.IS_MUSIC) != 0L,
                )
            }
        }.orEmpty()
    }

    /** Answers a request for the audio of a song, or for a part of it. */
    fun send(request: Request, out: OutputStream) {
        val (file, type) = open(request.asked["id"]) ?: throw Refusal(70, "the song is gone")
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

    /** The file of a song and what kind it is. The caller closes it. */
    private fun open(id: String?): Pair<ParcelFileDescriptor, String>? {
        val song = catalogue().song(id) ?: return null
        return try {
            context.contentResolver.openFileDescriptor(song.uri, "r")?.to(song.type)
        } catch (error: IOException) {
            null
        } catch (error: SecurityException) {
            null
        }
    }

    /** The picture in the files of a song, album or artist as a JPEG, or nothing when there is none. */
    fun cover(id: String?, edge: Int?): ByteArray? {
        val held = catalogue()
        val songs = held.song(id)?.let(::listOf) ?: held.album(id)?.songs
            ?: held.artist(id)?.albums?.map { it.songs.first() }.orEmpty()
        val picture = songs.take(LOOKED_AT).firstNotNullOfOrNull(::embedded) ?: return null
        return shrunk(picture, edge)
    }

    private fun embedded(song: Song): ByteArray? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(context, song.uri)
            reader.embeddedPicture
        } catch (error: RuntimeException) {
            // How it says that a file is broken, gone or not to be read.
            null
        } finally {
            reader.release()
        }
    }

    private val Song.uri get() = ContentUris.withAppendedId(Files.EXTERNAL_CONTENT_URI, number)

    /** The folder of a file from its path, with the storage named the way newer versions of Android do. */
    private fun folder(path: String): String {
        val inside = path.substringBeforeLast('/', "")
        val own = android.os.Environment.getExternalStorageDirectory().path
        return if (inside.startsWith(own)) PRIMARY + inside.removePrefix(own) else inside.removePrefix("/storage/")
    }

    private companion object {
        const val UNKNOWN = "<unknown>"
        /** How many songs are opened in search of a picture. */
        const val LOOKED_AT = 4
    }
}

private const val LARGEST = 1200

/** What Android calls the storage built into the phone. */
const val PRIMARY = "external_primary"

/** A picture as a JPEG no longer than [edge] on either side, or nothing when it cannot be read. */
internal fun shrunk(picture: ByteArray, edge: Int?): ByteArray? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(picture, 0, picture.size, size)
    val largest = maxOf(size.outWidth, size.outHeight)
    val wanted = (edge ?: LARGEST).coerceIn(1, LARGEST)
    if (largest <= 0) return null
    // Halved while it is read, which keeps a huge scan out of memory, and brought to size after.
    val read = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((largest / wanted).coerceAtLeast(1)) }
    val bitmap = BitmapFactory.decodeByteArray(picture, 0, picture.size, read) ?: return null
    val scale = minOf(1f, wanted.toFloat() / maxOf(bitmap.width, bitmap.height))
    val scaled = Bitmap.createScaledBitmap(
        bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true,
    )
    return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
}
