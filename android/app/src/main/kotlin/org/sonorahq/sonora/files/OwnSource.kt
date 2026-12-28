package org.sonorahq.sonora.files

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.IOException
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.sonorahq.sonora.core.Account
import org.sonorahq.sonora.core.SignInRequest

/**
 * A source of the app's own that is one more account of the core. To the core it is a Subsonic
 * server like any other, so its library, queue, search and equalizer work without knowing better.
 * What belongs to it is kept under [key], and the core knows it by [port].
 */
abstract class OwnSource(private val key: String, private val port: Int, private val title: Int) {
    protected lateinit var context: Context
        private set
    protected lateinit var settings: SharedPreferences
        private set
    private var server: Server? = null
    /** Called from a thread of its own once something came or went. */
    protected var changed: () -> Unit = {}
        private set

    private val _slug = MutableStateFlow<String?>(null)
    /** Which account of the core this is, when it was added. */
    val slug: StateFlow<String?> = _slug.asStateFlow()

    /** Makes the server, which is not started yet. */
    protected abstract fun server(port: Int, password: String): Server

    /** Looks for what changed since the app was last in front. Only called while the source is added. */
    protected abstract fun look()

    /** Forgets what was read, so it is read anew. */
    protected open fun reset() = Unit

    /** Runs before the core starts, which asks its accounts at once whether they are there. */
    fun open(context: Context, settings: SharedPreferences, changed: () -> Unit) {
        this.context = context
        this.settings = settings
        this.changed = changed
        _slug.value = settings.getString("$key.slug", null)
        // An account whose port is taken shows as out of reach until `foreground` gets it.
        if (_slug.value != null) tryServing()
    }

    /**
     * Brings what this knows in line with the accounts the core kept. The app may have ended between
     * the two of them writing a sign-in or a sign-out down.
     */
    fun settle(accounts: List<Account>) {
        val known = _slug.value
        if (known != null && accounts.none { it.slug == known }) disconnect()
        if (_slug.value != null || !settings.contains("$key.password")) return
        // Only the app names an account so. The form for servers asks for no name.
        accounts.find { it.kind == "subsonic" && it.name == context.getString(title) }?.let {
            connected(it)
            foreground()
        }
    }

    /** Takes the port when it was held before, and looks for news. */
    fun foreground() {
        if (_slug.value == null) return
        tryServing()
        look()
    }

    /** Starts serving and answers what to sign in to the core with. Fails when the port is taken. */
    fun connect(): SignInRequest {
        serve()
        reset()
        return SignInRequest.Credentials(Server.address(port), Answers.USER, password(), context.getString(title))
    }

    fun connected(account: Account) {
        settings.edit().putString("$key.slug", account.slug).apply()
        _slug.value = account.slug
    }

    /** Stops serving. What the listener made of the source stays for the day it is added again. */
    fun disconnect() {
        settings.edit().remove("$key.slug").apply()
        _slug.value = null
        synchronized(this) {
            server?.stop()
            server = null
        }
        reset()
    }

    private fun tryServing() = try {
        serve()
    } catch (error: IOException) {
        Log.w("Sonora", "$key cannot be served", error)
    }

    @Synchronized
    private fun serve() {
        if (server == null) server = server(port, password()).also(Server::start)
    }

    @SuppressLint("ApplySharedPref") // The core keeps the password at once, so this has to as well.
    private fun password(): String = settings.getString("$key.password", null) ?: run {
        val fresh = ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        settings.edit().putString("$key.password", fresh).commit()
        fresh
    }
}
