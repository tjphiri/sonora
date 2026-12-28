package org.sonorahq.sonora.files

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Log
import java.io.IOException
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Account
import org.sonorahq.sonora.core.SignInRequest

/**
 * The songs on the phone as one more account of the core. To the core it is a Subsonic server like
 * any other, so its library, queue, search and equalizer work on them without knowing of files.
 */
object PhoneFiles {
    private const val TAG = "Sonora"
    private const val SLUG = "files.slug"
    private const val PASSWORD = "files.password"
    /** How long the index has to be quiet before it is read again. A copied album changes it often. */
    private const val SETTLE = 1_500L

    /** What the listener has to allow before the songs can be read. */
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    private lateinit var context: Context
    private lateinit var settings: SharedPreferences
    private var server: Server? = null
    private var held: Catalogue? = null
    private var allowed = false
    /** Called from a thread of its own once songs came or went. */
    private var changed: () -> Unit = {}

    private val _slug = MutableStateFlow<String?>(null)
    /** Which account of the core the songs on the phone are, when they were added. */
    val slug: StateFlow<String?> = _slug.asStateFlow()

    fun allowed(): Boolean = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Runs before the core starts, which asks its accounts at once whether they are there. */
    fun open(context: Context, settings: SharedPreferences, changed: () -> Unit) {
        this.context = context
        this.settings = settings
        this.changed = changed
        _slug.value = settings.getString(SLUG, null)
        if (_slug.value != null) try {
            serve()
        } catch (error: IOException) {
            // The account shows as out of reach until `foreground` gets the port.
            Log.w(TAG, "the songs on the phone cannot be served", error)
        }
    }

    /**
     * Brings what this knows in line with the accounts the core kept. The app may have ended between
     * the two of them writing a sign-in or a sign-out down.
     */
    fun settle(accounts: List<Account>) {
        val known = _slug.value
        if (known != null && accounts.none { it.slug == known }) disconnect()
        if (_slug.value != null || !settings.contains(PASSWORD)) return
        // Only the app names an account so. The form for servers asks for no name.
        accounts.find { it.kind == "subsonic" && it.name == context.getString(R.string.this_phone) }?.let {
            connected(it)
            foreground()
        }
    }

    /** Takes the port when it was held before, and reads the songs anew once they may be read. */
    fun foreground() {
        if (_slug.value == null) return
        try {
            serve()
        } catch (error: IOException) {
            Log.w(TAG, "the songs on the phone cannot be served", error)
        }
        if (allowed() != allowed) rescan()
    }

    /** Starts serving and answers what to sign in to the core with. Fails when the port is taken. */
    fun connect(): SignInRequest {
        serve()
        synchronized(this) { held = null }
        return SignInRequest.Credentials(Server.ADDRESS, Answers.USER, password(), context.getString(R.string.this_phone))
    }

    fun connected(account: Account) {
        settings.edit().putString(SLUG, account.slug).apply()
        _slug.value = account.slug
    }

    /** Stops serving. Hearts and playlists stay for the day the songs are added again. */
    fun disconnect() {
        settings.edit().remove(SLUG).apply()
        _slug.value = null
        synchronized(this) {
            server?.stop()
            server = null
            held = null
        }
    }

    @Synchronized
    private fun serve() {
        if (server != null) return
        val media = Media(context, ::catalogue)
        val answers = Answers(::catalogue, Shelf(context.filesDir.resolve("files.json")), context.getString(R.string.various_artists))
        Server(password(), answers, media).also { it.start() }.let { server = it }
        watch
    }

    @Synchronized
    private fun catalogue(): Catalogue = held ?: run {
        allowed = allowed()
        Catalogue(Media(context, ::catalogue).scan()).also { held = it }
    }

    private fun rescan() {
        synchronized(this) { held = null }
        changed()
    }

    /** Listens for songs that come and go, from its first use on. */
    private val watch: Handler by lazy {
        val thread = HandlerThread("files-watch").apply { start() }
        val handler = Handler(thread.looper)
        val again = Runnable { if (_slug.value != null) rescan() }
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

    @SuppressLint("ApplySharedPref") // The core keeps the password at once, so this has to as well.
    private fun password(): String = settings.getString(PASSWORD, null) ?: run {
        val fresh = ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        settings.edit().putString(PASSWORD, fresh).commit()
        fresh
    }
}
