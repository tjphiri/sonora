package org.sonorahq.sonora.files

import android.Manifest
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import org.sonorahq.sonora.R

/** The songs on the phone as a source of their own. */
object PhoneFiles : OwnSource("files", 47_533, R.string.this_phone) {
    /** How long the index has to be quiet before it is read again. A copied album changes it often. */
    private const val SETTLE = 1_500L

    /** What the listener has to allow before the songs can be read. */
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    private const val FOLDERS = "files.folders"

    private var held: Catalogue? = null
    /** Every audio file, those in folders that are not used too. */
    private var scanned: List<Song>? = null
    private var allowed = false

    fun allowed(): Boolean = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun server(port: Int, password: String): Server {
        watch
        val media = Media(context, ::catalogue)
        val answers = Answers(::catalogue, Shelf(context.filesDir.resolve("files.json")), context.getString(R.string.various_artists))
        return Server(port, password, answers::to, media::send, media::cover)
    }

    /** Reads the songs anew once they may be read, or no longer may. */
    override fun look() {
        if (allowed() != allowed) rescan()
    }

    @Synchronized
    override fun reset() {
        held = null
        scanned = null
    }

    @Synchronized
    private fun catalogue(): Catalogue = held ?: Catalogue(files().filter(folders()::takes)).also { held = it }

    /** Every audio file there is, whether its folder is used or not. Reads the index at first. */
    @Synchronized
    fun files(): List<Song> = scanned ?: run {
        allowed = allowed()
        Media(context, ::catalogue).scan().also { scanned = it }
    }

    /** Which folders the library is made of. */
    @Synchronized
    fun folders(): Folders = Folders.read(settings.getString(FOLDERS, null))

    /** Chooses other folders. Hearts and playlists keep the songs of those left out. */
    fun choose(change: (Folders) -> Folders) {
        synchronized(this) {
            settings.edit().putString(FOLDERS, change(folders()).written()).apply()
            held = null
        }
        changed()
    }

    private fun rescan() {
        reset()
        changed()
    }

    /** Listens for songs that come and go, from its first use on. */
    private val watch: Handler by lazy {
        val thread = HandlerThread("files-watch").apply { start() }
        val handler = Handler(thread.looper)
        val again = Runnable { if (slug.value != null) rescan() }
        context.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true,
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    handler.removeCallbacks(again)
                    handler.postDelayed(again, SETTLE)
                }
            },
        )
        handler
    }
}
