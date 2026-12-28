package org.sonorahq.sonora.model

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.sonorahq.sonora.core.Account
import org.sonorahq.sonora.core.AccountWatcher
import org.sonorahq.sonora.core.DownloadsListener
import org.sonorahq.sonora.core.LibraryListener
import org.sonorahq.sonora.core.Listener
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.Playback
import org.sonorahq.sonora.core.PlayerNotice
import org.sonorahq.sonora.core.Problem
import org.sonorahq.sonora.core.Queue
import org.sonorahq.sonora.core.QueuePlace
import org.sonorahq.sonora.core.SavedKind
import org.sonorahq.sonora.core.SessionNotice
import org.sonorahq.sonora.core.SignInProblem
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Status
import org.sonorahq.sonora.core.Together
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.files.PhoneFiles
import org.sonorahq.sonora.files.Podcasts

/** Where the song was at the moment [at] of the phone's clock since boot. */
data class Position(val ms: Long = 0, val durationMs: Long = 0, val at: Long = SystemClock.elapsedRealtime())

/** Something to tell the listener in passing. */
sealed interface Message {
    data class Trouble(val problem: Problem) : Message
    data class Notice(val notice: PlayerNotice) : Message
    data class Lapsed(val service: String) : Message
    /** The plan of an account at [service] plays no full songs. [others] go on without it. */
    data class Unpaid(val service: String, val others: Boolean) : Message
    data class Failure(val error: Throwable) : Message
    data class Text(val text: Int, val argument: Any? = null) : Message
}

/** What an account holds, for the hearts on songs and pages. */
data class Kept(
    val songs: Set<String> = emptySet(),
    val albums: Set<String> = emptySet(),
    val playlists: Set<String> = emptySet(),
    val artists: Set<String> = emptySet(),
)

/** What is kept in the account [slug]. Two services may give their songs the same id. */
fun Map<String, Kept>.of(slug: String): Kept = this[slug] ?: Kept()

/**
 * The one core of the app and its state as flows. The core decides everything about accounts,
 * the queue and playback. This only remembers what it last said.
 */
object Core {
    private const val TAG = "Sonora"
    /** Sources the app itself serves to the core. */
    private val OWN = listOf(PhoneFiles, Podcasts)
    /** How many songs of a list from several sources go into the queue. */
    private const val LONGEST_MIX = 200

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The core once it runs. Nothing on screen asks for it before [ready]. */
    @Volatile
    var sonora: Sonora? = null
        private set

    private lateinit var app: Application
    private val settings by lazy { app.getSharedPreferences("app", Context.MODE_PRIVATE) }

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _failed = MutableStateFlow<Throwable?>(null)
    /** Why the core could not start, which leaves the app nothing to show. */
    val failed: StateFlow<Throwable?> = _failed.asStateFlow()

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    val accounts: StateFlow<List<Account>> = _accounts.asStateFlow()

    private val _only = MutableStateFlow<String?>(null)
    /** The slug of the one account the pages are narrowed down to, or nothing while they show all. */
    val only: StateFlow<String?> = _only.asStateFlow()

    private val _playback = MutableStateFlow<Playback?>(null)
    val playback: StateFlow<Playback?> = _playback.asStateFlow()

    private val _position = MutableStateFlow(Position())
    val position: StateFlow<Position> = _position.asStateFlow()

    private val _queue = MutableStateFlow(Queue(emptyList(), null, emptyList(), null))
    val queue: StateFlow<Queue> = _queue.asStateFlow()

    private val _kept = MutableStateFlow<Map<String, Kept>>(emptyMap())
    /** What every account holds, by its slug. */
    val kept: StateFlow<Map<String, Kept>> = _kept.asStateFlow()

    private val _libraryChanges = MutableStateFlow(0)
    /** Counts the changes of the library, so a page that shows it knows to ask again. */
    val libraryChanges: StateFlow<Int> = _libraryChanges.asStateFlow()

    private val _downloadChanges = MutableStateFlow(0)
    val downloadChanges: StateFlow<Int> = _downloadChanges.asStateFlow()

    private val _unpaid = MutableStateFlow<Set<String>>(emptySet())
    /** Accounts whose plan turned out to play no full songs since the app started. */
    val unpaid: StateFlow<Set<String>> = _unpaid.asStateFlow()
    /** How many songs the app itself is taking out of the queue, which nobody has to be told. */
    private val dropping = AtomicInteger()

    private val _messages = MutableSharedFlow<Message>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<Message> = _messages.asSharedFlow()

    private val starting = AtomicBoolean()
    private val taps = Taps()
    private val openings = ConcurrentHashMap<String, Job>()
    private val mixing = Mutex()
    private val mixes = AtomicInteger()

    fun start(app: Application) {
        if (!starting.compareAndSet(false, true)) return
        this.app = app
        scope.launch(Dispatchers.IO) {
            try {
                open()
            } catch (error: Throwable) {
                Log.e(TAG, "the core did not start", error)
                _failed.value = error
            }
        }
    }

    private fun open() {
        for (own in OWN) own.open(app, settings) { own.slug.value?.let { openLibrary(it, refresh = true) } }
        NativeHost.attach(app, app.filesDir.path, app.cacheDir.path)
        val sonora = Sonora.start(app.cacheDir.resolve("sonora.log").path, app.filesDir.path, Ear)
        this.sonora = sonora
        sonora.watchAccounts(Watcher)
        sonora.watchLibrary(object : LibraryListener {
            override fun changed(provider: String) = _libraryChanges.update { it + 1 }
        })
        sonora.watchDownloads(object : DownloadsListener {
            override fun changed() = _downloadChanges.update { it + 1 }
            override fun progressed() = _downloadChanges.update { it + 1 }
        })
        watchNetwork(sonora)

        val accounts = sonora.accounts()
        _accounts.value = accounts
        for (own in OWN) own.settle(accounts)
        mix()
        _ready.value = true

        for (account in sonora.keptAccounts()) scope.launch {
            attempt { sonora.restore(account.slug) }
            refreshAccounts()
            openLibrary(account.slug)
        }
    }

    /** Asks for accounts that did not answer, as when the app comes to the front. */
    fun foreground() {
        val sonora = sonora ?: return
        scope.launch(Dispatchers.IO) {
            for (own in OWN) own.foreground()
            sonora.checkAccounts()
        }
    }

    fun account(slug: String?): Account? = _accounts.value.find { it.slug == slug }

    /** Shows only what [slug] holds, or everything again. */
    fun narrow(slug: String?) {
        _only.value = slug
    }

    /** Takes in an account that just signed in, which joins the others on the pages. */
    fun welcome(account: Account) {
        _unpaid.update { it - account.slug }
        mix()
        refreshAccounts()
        narrow(null)
        openLibrary(account.slug)
    }

    /**
     * Tells the core that no single account is on show. It takes a sign-in for a move from one
     * account to another and would stop the music and empty the queue.
     */
    private fun mix() {
        sonora?.showAccount(null)
    }

    fun signOut(slug: String) {
        sonora?.signOut(slug)
        OWN.find { it.slug.value == slug }?.disconnect()
        left(slug)
    }

    /** Lets go of an account that is no longer there. */
    private fun left(slug: String) {
        openings.remove(slug)?.cancel()
        _kept.update { it - slug }
        if (_only.value == slug) narrow(null)
        refreshAccounts()
    }

    /** Reads the libraries of [slugs] again, and the feeds of podcasts among them. */
    fun refresh(slugs: List<String>) {
        for (slug in slugs) if (slug == Podcasts.slug.value) Podcasts.refresh(all = true)
        for (slug in slugs) openLibrary(slug, refresh = true)
    }

    fun refreshAccounts() {
        _accounts.value = sonora?.accounts().orEmpty()
    }

    /** Reads the library of an account into the core, and which of its songs and pages are kept. */
    fun openLibrary(slug: String, refresh: Boolean = false) {
        val sonora = sonora ?: return
        if (account(slug)?.authenticated != true) return
        openings.remove(slug)?.cancel()
        openings[slug] = scope.launch {
            launch { attempt { sonora.openLibrary(slug, refresh) } }
            for (fresh in listOf(false, true)) {
                launch {
                    attempt { sonora.likedTracks(slug, fresh) }?.let { liked ->
                        keep(slug) { it.copy(songs = liked.mapTo(HashSet(), Track::id)) }
                    }
                }.also { if (!fresh) it.join() }
                launch {
                    attempt { sonora.savedIds(slug, fresh) }?.let { saved ->
                        keep(slug) {
                            it.copy(
                                albums = saved.albums?.toSet() ?: it.albums,
                                playlists = saved.playlists?.mapTo(HashSet()) { list -> list.id } ?: it.playlists,
                                artists = saved.artists?.toSet() ?: it.artists,
                            )
                        }
                    }
                }.also { if (!fresh) it.join() }
            }
        }
    }

    private fun keep(slug: String, change: (Kept) -> Kept) {
        if (account(slug) != null) _kept.update { it + (slug to change(it.of(slug))) }
    }

    /** Fills the heart at once and empties it again when the service refuses. */
    fun like(track: Track, liked: Boolean) {
        val sonora = sonora ?: return
        fun mark(on: Boolean) = keep(track.provider) { it.copy(songs = it.songs.with(track.id, on)) }
        mark(liked)
        act {
            try {
                sonora.setTrackLiked(track.provider, track.id, liked)
            } catch (error: Exception) {
                mark(!liked)
                throw error
            }
        }
    }

    fun save(provider: String, kind: SavedKind, id: String, saved: Boolean) {
        val sonora = sonora ?: return
        fun mark(on: Boolean) = keep(provider) {
            when (kind) {
                SavedKind.ALBUM -> it.copy(albums = it.albums.with(id, on))
                SavedKind.PLAYLIST -> it.copy(playlists = it.playlists.with(id, on))
                SavedKind.ARTIST -> it.copy(artists = it.artists.with(id, on))
            }
        }
        mark(saved)
        act {
            try {
                sonora.setSaved(provider, kind, id, saved)
            } catch (error: Exception) {
                mark(!saved)
                throw error
            }
        }
    }

    /** Runs a tap on the player and shows at once what the core says it will lead to. */
    fun tap(action: suspend Sonora.() -> Playback?) {
        val sonora = sonora ?: return
        scope.launch {
            val playback = sonora.action() ?: return@launch
            taps.answered(playback.tap) { take(playback) }
        }
    }

    /** Plays songs of one account. They are ones the core handed out. */
    fun play(provider: String, ids: List<String>, index: Int, origin: Origin?) {
        mixes.incrementAndGet()
        tap { play(provider, ids, index.toUInt(), origin) }
    }

    fun playAll(provider: String, ids: List<String>, shuffled: Boolean, origin: Origin?) {
        mixes.incrementAndGet()
        tap { playAll(provider, ids, shuffled, origin) }
    }

    /**
     * Plays songs of several accounts in the order they are in. The core starts a queue from one
     * account and takes the others in behind it, a stretch at a time.
     */
    fun playMixed(tracks: List<Track>, origin: Origin?) {
        val runs = runs(payable(tracks, _unpaid.value).take(LONGEST_MIX))
        val first = runs.firstOrNull() ?: return
        val mine = mixes.incrementAndGet()
        tap {
            mixing.withLock {
                if (mixes.get() != mine) return@withLock null
                val playback = play(first.first().provider, first.map(Track::id), 0u, origin)
                for (run in runs.drop(1)) {
                    // Something else was started meanwhile, and its queue is none of this one's business.
                    if (mixes.get() != mine) break
                    queueTracks(run.first().provider, run.map(Track::id), QueuePlace.LAST)
                }
                playback
            }
        }
    }

    fun seek(ms: Long) {
        _position.update { it.copy(ms = ms, at = SystemClock.elapsedRealtime()) }
        scope.launch { sonora?.seek(ms.coerceAtLeast(0).toULong()) }
    }

    /** Runs something the listener asked for, and tells them when it fails. */
    fun act(work: suspend Sonora.() -> Unit): Job = scope.launch {
        try {
            sonora?.work()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "an action failed", error)
            say(Message.Failure(error))
        }
    }

    fun say(message: Message) {
        _messages.tryEmit(message)
    }

    private suspend fun <T> attempt(work: suspend () -> T): T? = try {
        work()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w(TAG, "a load in the background failed", error)
        null
    }

    private fun take(playback: Playback) {
        _playback.value = playback
        _position.value = Position(playback.positionMs.toLong(), playback.durationMs.toLong())
    }

    /** Tells the core what network the phone is on, which decides on downloads and stream quality. */
    private fun watchNetwork(sonora: Sonora) {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        // The system calls for every change of the signal, and the core only cares about these two.
        var last: Pair<Boolean, Boolean>? = null
        fun tell(reachable: Boolean, metered: Boolean) = synchronized(this) {
            if (last == reachable to metered) return@synchronized
            last = reachable to metered
            sonora.setNetwork(reachable, metered)
        }
        tell(manager.activeNetwork != null, manager.isActiveNetworkMetered)
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                tell(true, !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))

            override fun onLost(network: Network) = tell(false, false)
        })
    }

    /**
     * Goes on with the other sources when a service refuses to play for this account's plan. The
     * core stops there, which is right for a queue of that service and wrong for a mixed one.
     */
    private fun refused(trouble: Problem.Unsubscribed) {
        val sonora = sonora ?: return
        val slug = _playback.value?.track?.provider ?: return say(Message.Trouble(trouble))
        _unpaid.update { it + slug }
        val (dropped, left) = _queue.value.upcoming.partition { it.track.provider == slug }
        val next = left.firstOrNull { it.track.plays }
        say(Message.Unpaid(account(slug)?.service ?: slug, others = next != null))
        if (next == null) return
        dropping.addAndGet(dropped.size)
        for (song in dropped) sonora.removeQueued(song.uid)
        tap { jump(next.uid) }
    }

    /** Hears what the player says, from the core's own threads. */
    private object Ear : Listener {
        override fun playback(playback: Playback) = taps.reported(playback.tap) { take(playback) }

        override fun progress(positionMs: ULong, durationMs: ULong) {
            _position.value = Position(positionMs.toLong(), durationMs.toLong())
        }

        override fun queue(queue: Queue) {
            _queue.value = queue
        }

        override fun problem(problem: Problem) = when (problem) {
            is Problem.Unsubscribed -> refused(problem)
            else -> say(Message.Trouble(problem))
        }

        override fun notice(notice: PlayerNotice) {
            val own = notice is PlayerNotice.QueueRemoved && dropping.getAndUpdate { (it - 1).coerceAtLeast(0) } > 0
            if (own) sonora?.settleQueue((notice as PlayerNotice.QueueRemoved).undo) else say(Message.Notice(notice))
        }

        // Listening together has no page yet, so there is no session to hear of.
        override fun session(together: Together) = Unit
        override fun sessionNotice(notice: SessionNotice) = Unit
        override fun sessionFollows(slug: String) = Unit
    }

    private object Watcher : AccountWatcher {
        override fun returned(slug: String) {
            refreshAccounts()
            openLibrary(slug)
        }

        override fun lapsed(slug: String, problem: SignInProblem) {
            val service = account(slug)?.service ?: slug
            left(slug)
            say(Message.Lapsed(service))
        }
    }
}

private fun Set<String>.with(id: String, present: Boolean) = if (present) this + id else this - id

val Playback?.sounds: Boolean get() = this?.status == Status.PLAYING || this?.status == Status.LOADING
