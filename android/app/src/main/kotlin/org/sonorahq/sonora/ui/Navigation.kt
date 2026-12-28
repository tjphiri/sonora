package org.sonorahq.sonora.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.BrowsePage
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.model.Core
import org.sonorahq.sonora.model.Message

enum class Tab(val title: Int, val icon: Int) {
    Home(R.string.home, R.drawable.ic_house),
    Search(R.string.search, R.drawable.ic_search),
    Library(R.string.library, R.drawable.ic_library_big),
}

/** Every page the app has. A page of a service names the account it is read from. */
sealed interface Screen {
    /** The account the page is read from, for one that needs it to be there. */
    val provider: String? get() = null

    data class Root(val tab: Tab) : Screen
    data class Album(override val provider: String, val id: String) : Screen
    data class Artist(override val provider: String, val id: String) : Screen
    data class Playlist(override val provider: String, val id: String) : Screen
    data class Folder(override val provider: String, val id: String, val name: String) : Screen
    data class Browse(override val provider: String, val page: BrowsePage, val title: String?) : Screen
    /** What was played, on one account or on all of them. */
    data class History(override val provider: String?) : Screen
    data object Settings : Screen
    /** The folders of the phone inside [path], or its storages. */
    data class Folders(val path: String?, val name: String?) : Screen
    data object Services : Screen
    data object Equalizer : Screen
    data object LyricsSettings : Screen
    data object Licences : Screen
}

/** Names what a page keeps of one account, apart from what it keeps of the others. */
data class Of(val slug: String, val key: Any)

/** A page on the stack. What it loaded stays with it until the listener goes back past it. */
class Entry(val screen: Screen) {
    val key = next++
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val memory = HashMap<Any, Any>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> remember(key: Any, make: (CoroutineScope) -> T): T = memory.getOrPut(key) { make(scope) } as T

    /** Drops what was read from accounts that are gone. Another listener may sign in to the same one. */
    fun leave(present: Set<String>) {
        memory.keys.removeAll { it is Of && it.slug !in present }
    }

    fun close() = scope.cancel()

    private companion object {
        var next = 0
    }
}

val LocalEntry = staticCompositionLocalOf<Entry> { error("no page") }
val LocalNavigator = staticCompositionLocalOf<Navigator> { error("no navigator") }

/**
 * Where the listener is: a stack of pages for every tab, and what lies over them. Only the main
 * thread may move it, since drawing the pages after an account left moves it too.
 */
class Navigator : ViewModel() {
    private val stacks: Map<Tab, SnapshotStateList<Entry>> =
        Tab.entries.associateWith { mutableStateListOf(Entry(Screen.Root(it))) }

    var tab by mutableStateOf(Tab.Home)
        private set
    var playerOpen by mutableStateOf(false)
    /** A link another app shared, until it is opened. */
    var link by mutableStateOf<String?>(null)
    var menu by mutableStateOf<Track?>(null)
    /** The songs that look for a playlist to go into. */
    var adding by mutableStateOf<List<Track>?>(null)

    val stack: List<Entry> get() = stacks.getValue(tab)
    val current: Entry get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1 || tab != Tab.Home

    /** Shows a tab. A tap on the one on show goes back to its first page. */
    fun select(to: Tab) {
        playerOpen = false
        if (to == tab) shrink(to, 1) else tab = to
    }

    fun open(screen: Screen) {
        playerOpen = false
        menu = null
        if (current.screen != screen) stacks.getValue(tab) += Entry(screen)
    }

    fun open(item: Item) {
        when (item) {
            is Item.Album -> open(Screen.Album(item.album.provider, item.album.id))
            is Item.Artist -> open(Screen.Artist(item.artist.provider, item.artist.id))
            is Item.Playlist -> open(Screen.Playlist(item.playlist.provider, item.playlist.id))
            is Item.Genre -> open(Screen.Browse(item.genre.provider, BrowsePage.Genre(item.genre.id, item.genre.name), item.genre.name))
            is Item.Track, is Item.Station -> play(item)
            // The profiles of other listeners have no page here yet.
            is Item.Account -> Core.say(Message.Text(R.string.link_nowhere))
        }
    }

    fun back() {
        if (stack.size > 1) shrink(tab, stack.size - 1) else tab = Tab.Home
    }

    /** Closes the pages of accounts that are gone. */
    fun follow(present: Set<String>) {
        for ((tab, stack) in stacks) {
            val gone = stack.indexOfFirst { entry -> entry.screen.provider.let { it != null && it !in present } }
            if (gone > 0) shrink(tab, gone)
            stack.forEach { it.leave(present) }
        }
    }

    private fun shrink(tab: Tab, size: Int) {
        val stack = stacks.getValue(tab)
        while (stack.size > size) stack.removeAt(stack.lastIndex).close()
    }

    override fun onCleared() = stacks.values.forEach { it.forEach(Entry::close) }
}

/** Reads something for a page. What arrives early or again replaces what is there. */
class Loader<T : Any>(
    private val scope: CoroutineScope,
    private val read: suspend Sonora.(emit: (T) -> Unit) -> Unit,
) {
    var value by mutableStateOf<T?>(null)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    private var job: Job? = null

    init {
        load()
    }

    fun load() {
        job?.cancel()
        loading = true
        error = null
        job = scope.launch {
            try {
                val sonora = checkNotNull(Core.sonora) { "the core is not there" }
                sonora.read { value = it }
                loading = false
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (failure: Exception) {
                error = failure
                loading = false
            }
        }
    }
}

/** What `read` brings, kept with the page it was read for. */
@Composable
fun <T : Any> loaded(key: Any, read: suspend Sonora.(emit: (T) -> Unit) -> Unit): Loader<T> =
    LocalEntry.current.remember(key) { scope -> Loader(scope, read) }
