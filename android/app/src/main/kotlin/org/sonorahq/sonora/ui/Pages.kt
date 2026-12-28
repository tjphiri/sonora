package org.sonorahq.sonora.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Album
import org.sonorahq.sonora.core.AlbumDetail
import org.sonorahq.sonora.core.AlbumMore
import org.sonorahq.sonora.core.Arrangement as Wanted
import org.sonorahq.sonora.core.ArtistCard
import org.sonorahq.sonora.core.ArtistDetail
import org.sonorahq.sonora.core.ArtistMore
import org.sonorahq.sonora.core.ArtistSink
import org.sonorahq.sonora.core.BrowseDetail
import org.sonorahq.sonora.core.BrowseSink
import org.sonorahq.sonora.core.CollectionKind
import org.sonorahq.sonora.core.CoreException
import org.sonorahq.sonora.core.DownloadList
import org.sonorahq.sonora.core.DownloadState
import org.sonorahq.sonora.core.Genre
import org.sonorahq.sonora.core.HomeFeed
import org.sonorahq.sonora.core.HomeSink
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.LinkAnswer
import org.sonorahq.sonora.core.ListState
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.PlayLog
import org.sonorahq.sonora.core.PlaylistDetail
import org.sonorahq.sonora.core.PlaylistRow
import org.sonorahq.sonora.core.SavedKind
import org.sonorahq.sonora.core.SearchResults
import org.sonorahq.sonora.core.SearchSink
import org.sonorahq.sonora.core.Sieve
import org.sonorahq.sonora.core.SortChoice
import org.sonorahq.sonora.core.SortField
import org.sonorahq.sonora.core.Sorting
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.files.Podcasts
import org.sonorahq.sonora.files.isWeb
import org.sonorahq.sonora.model.Core
import org.sonorahq.sonora.model.Message
import org.sonorahq.sonora.model.arranged
import org.sonorahq.sonora.model.interleaved
import org.sonorahq.sonora.model.of
import org.sonorahq.sonora.model.plays
import org.sonorahq.sonora.model.sortable
import org.sonorahq.sonora.model.timeline

/** The button that leads to the settings, where the accounts are. */
@Composable
fun AccountButton() {
    val navigator = LocalNavigator.current
    GlyphButton(R.drawable.ic_settings, R.string.settings) { navigator.open(Screen.Settings) }
}

@Composable
fun SignInFirst() {
    val navigator = LocalNavigator.current
    Empty(stringResource(R.string.welcome), R.drawable.ic_sonora, action = stringResource(R.string.add_account)) {
        navigator.open(Screen.Services)
    }
}

/** What every source suggests on one page. Their shelves take turns, so none hides the others. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomePage() = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    Bar(stringResource(R.string.home)) { AccountButton() }
    val sources = shownSources()
    if (sources.isEmpty()) return@Column SignInFirst()
    SourceChips()
    val feeds = sources.map { source ->
        source to loaded<HomeFeed>(Of(source.slug, "home")) { emit ->
            home(source.slug, object : HomeSink {
                override fun feed(feed: HomeFeed) = emit(feed)
                override fun settled(feed: HomeFeed) = emit(feed)
            })
        }.also { Again(source, it) }
    }
    val loading = feeds.any { (_, feed) -> feed.loading }
    val brought = feeds.mapNotNull { (source, feed) -> feed.value?.let { source to it } }
    val nothing = brought.all { (_, home) -> home.quickPicks.isEmpty() && home.shelves.isEmpty() }
    PullToRefreshBox(loading && !nothing, { feeds.forEach { (_, feed) -> feed.load() } }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            // Holds the top of the page still while sources that take longer come in above the others.
            item("top") { Spacer(Modifier.height(4.dp)) }
            for ((source, feed) in feeds) feed.error?.let { error ->
                item("${source.slug} trouble") { SourceTrouble(source, error, feed::load) }
            }
            shelf(
                R.string.quick_picks,
                interleaved(brought.filterNot { (source) -> source.podcasts }.map { (_, home) -> home.quickPicks }),
            )
            shelf(R.string.new_episodes, brought.filter { (source) -> source.podcasts }.flatMap { (_, home) -> home.quickPicks })
            val shelves = brought.map { (source, home) -> home.shelves.mapIndexed { at, shelf -> Triple(source, at, shelf) } }
            for ((source, at, shelf) in interleaved(shelves)) shelf(source.slug, shelf, navigator, several = sources.size > 1, key = "${source.slug} $at")
            if (nothing) item {
                if (loading) Waiting() else if (feeds.none { (_, feed) -> feed.error != null }) Empty(stringResource(R.string.home_empty))
            }
        }
    }
}

/** What a search has brought so far, by source. The words it was for stay with it. */
private class Finds(val words: String, val results: Map<String, SearchResults>, val errors: Map<String, Throwable>, val done: Set<String>)

/** One search over every source. */
@Composable
fun SearchPage() = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val entry = LocalEntry.current
    Bar(stringResource(R.string.search)) { AccountButton() }
    val sources = shownSources()
    if (sources.isEmpty()) return@Column SignInFirst()
    val query = entry.remember("query") { mutableStateOf("") }
    val finds = entry.remember("finds") { mutableStateOf(Finds("", emptyMap(), emptyMap(), emptySet())) }
    val whole = entry.remember("whole") { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }

    OutlinedTextField(
        query.value, { query.value = it },
        Modifier.fillMaxWidth().padding(horizontal = Edge),
        placeholder = { Text(stringResource(if (sources.any { it.podcasts }) R.string.search_hint_podcasts else R.string.search_hint)) },
        leadingIcon = { Glyph(R.drawable.ic_search, null, size = 18.dp) },
        trailingIcon = {
            if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else if (query.value.isNotEmpty()) GlyphButton(R.drawable.ic_x, R.string.clear, size = 18.dp) { query.value = "" }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
    SourceChips()
    LaunchedEffect(query.value.trim(), sources.map(Source::slug), again) {
        val words = query.value.trim()
        // Sources that already answered these words are not asked a second time.
        val before = finds.value.takeIf { it.words == words }
        val left = sources.filter { it.slug !in before?.done.orEmpty() }
        if (words.isEmpty() || left.isEmpty()) return@LaunchedEffect
        if (before == null) delay(TYPING)
        searching = true
        try {
            search(words, left, before ?: Finds(words, emptyMap(), emptyMap(), emptySet())) { finds.value = it }
        } finally {
            searching = false
        }
    }

    if (query.value.isBlank()) {
        val genres = sources.filterNot { it.podcasts }.map { source ->
            loaded<List<Genre>>(Of(source.slug, "genres")) { emit -> emit(genres(source.slug)) }.value.orEmpty()
        }
        val all = interleaved(genres)
        if (all.isNotEmpty()) CardGrid(all.map { Item.Genre(it) })
        return@Column
    }
    val found = finds.value
    val here = sources.mapNotNull { source -> found.results[source.slug]?.let { source to it } }
    val music = here.filterNot { (source) -> source.podcasts }.map { it.second }
    val podcasts = here.filter { (source) -> source.podcasts }.map { it.second }
    val nothing = here.all { (_, results) -> results.isEmpty }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        for (source in sources) found.errors[source.slug]?.let { error ->
            item("${source.slug} trouble") {
                SourceTrouble(source, error) {
                    finds.value = Finds(found.words, found.results, found.errors - source.slug, found.done - source.slug)
                    again++
                }
            }
        }
        if (nothing) {
            item {
                if (searching || found.words != query.value.trim()) Waiting()
                else if (found.errors.isEmpty()) Empty(stringResource(R.string.no_results, query.value.trim()), R.drawable.ic_search)
            }
            return@LazyColumn
        }
        val best = here.mapNotNull { (_, results) -> results.best }
        if (best.isNotEmpty()) item { Heading(stringResource(R.string.best_match)) }
        items(best) { BestMatch(it) }
        // Every source brings dozens of songs, which would push the albums of all of them far down.
        val open = sources.size == 1 || whole.value == found.words
        val songs = interleaved(music.map { if (open) it.tracks else it.tracks.take(FEW) })
        if (songs.isNotEmpty()) {
            item { Heading(stringResource(R.string.songs)) }
            tracks(songs, Origin(OriginKind.SEARCH, "", found.words))
            if (music.sumOf { it.tracks.size } > songs.size) item {
                TextButton({ whole.value = found.words }, Modifier.padding(horizontal = 4.dp)) { Text(stringResource(R.string.all_songs)) }
            }
        }
        shelf(R.string.albums, interleaved(music.map { it.albums }).map { Item.Album(it) })
        shelf(R.string.artists, interleaved(music.map { it.artists }).map { Item.Artist(it) })
        shelf(R.string.podcasts, podcasts.flatMap { it.albums }.map { Item.Album(it) })
        val episodes = podcasts.flatMap { it.tracks }.let { if (open) it else it.take(FEW) }
        if (episodes.isNotEmpty()) {
            item { Heading(stringResource(R.string.episodes)) }
            tracks(episodes, Origin(OriginKind.SEARCH, "", found.words))
        }
        shelf(R.string.playlists, interleaved(here.map { it.second.playlists }).map { Item.Playlist(it) })
    }
}

/**
 * Searches [sources] one after the other, since the core stops a search when the next one starts.
 * What the app serves itself answers at once and goes first.
 */
private suspend fun search(words: String, sources: List<Source>, before: Finds, show: (Finds) -> Unit) {
    val sonora = Core.sonora ?: return
    val lock = Any()
    var now = before
    fun change(work: (Finds) -> Finds) = synchronized(lock) {
        now = work(now)
        show(now)
    }
    // A link leads to one thing on one service. The others would only look for its letters.
    if (isWeb(words)) {
        val answer = try {
            sonora.openLink(words)
        } catch (failure: CoreException) {
            return change { Finds(words, it.results, sources.associate { source -> source.slug to failure }, sources.map(Source::slug).toSet()) }
        }
        if (answer is LinkAnswer.SignIn) Core.say(Message.Text(R.string.link_needs, answer.service))
        val item = (answer as? LinkAnswer.Item)?.item
        if (item != null) change { Finds(words, mapOf(item.provider to SearchResults(item, emptyList(), emptyList(), emptyList(), emptyList())), emptyMap(), emptySet()) }
    }
    val asked = sources.filter { !isWeb(words) || it.podcasts && now.results.isEmpty() }
    for (source in asked.sortedByDescending { it.phone }) {
        val sink = object : SearchSink {
            override fun results(results: SearchResults) = change { Finds(words, it.results + (source.slug to results), it.errors, it.done) }
        }
        val failure = try {
            val answered = withTimeoutOrNull(PATIENCE) { sonora.search(source.slug, words, sink) } != null
            // A source that is slow to end still counts by what it brought.
            if (answered || source.slug in now.results) null else CoreException.Offline()
        } catch (failure: CoreException) {
            failure
        }
        change { finds ->
            Finds(words, finds.results, failure?.let { finds.errors + (source.slug to it) } ?: finds.errors, finds.done + source.slug)
        }
    }
    change { Finds(words, it.results, it.errors, it.done + sources.map(Source::slug)) }
}

/** How long the listener has to stop typing before the search goes out. */
private const val TYPING = 300L

/** How long one source may keep the next from being searched. */
private const val PATIENCE = 12_000L

/** How many songs of each source a search shows at first. */
private const val FEW = 5

private val SearchResults.isEmpty get() = best == null && tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()

@Composable
private fun BestMatch(item: Item) {
    val navigator = LocalNavigator.current
    val shown = shown(item)
    ItemRow(shown.title, shown.detail, source = item.provider, lead = {
        Artwork(shown.cover, Modifier.size(72.dp), if (item is Item.Artist) CircleShape else MaterialTheme.shapes.medium, shown.icon)
    }, onClick = { navigator.open(item) })
}

@Composable
fun CardGrid(items: List<Item>) = LazyVerticalGrid(
    GridCells.Adaptive(150.dp), Modifier.fillMaxSize(),
    contentPadding = PaddingValues(Edge - 4.dp),
) {
    items(items) { Card(it) }
}

/** The lists of the library. Podcasts have two of their own, so no episode turns up among the songs. */
private enum class Part(val title: Int, val sorts: List<SortField> = emptyList()) {
    Playlists(R.string.playlists, listOf(SortField.NAME, SortField.OWNER, SortField.TRACKS)),
    Songs(R.string.songs, listOf(SortField.TITLE, SortField.ARTIST, SortField.ALBUM, SortField.LENGTH)),
    Albums(R.string.albums, listOf(SortField.NAME, SortField.ARTIST, SortField.YEAR, SortField.TRACKS)),
    Artists(R.string.artists, listOf(SortField.NAME)),
    Podcasts(R.string.podcasts),
    Episodes(R.string.episodes),
    Downloads(R.string.downloads);

    /** Whether [source] has anything to put into this list. */
    fun takes(source: Source): Boolean = when (this) {
        Playlists -> true
        Songs, Albums, Artists -> !source.podcasts
        Podcasts, Episodes -> source.podcasts
        Downloads -> source.account.downloads && !source.phone
    }
}

/** One list of the library, whichever kind of thing it holds. */
private class Listing(val state: ListState?, val songs: List<Track> = emptyList(), val rows: List<PlaylistRow> = emptyList(), val cards: List<Item> = emptyList()) {
    val isEmpty get() = songs.isEmpty() && rows.isEmpty() && cards.isEmpty()
}

/** The lists of several sources as one, by [sorting] or else with the sources taking turns. */
private fun collated(lists: List<Listing>, sorting: Sorting?): Listing {
    val whole = Listing(null, interleaved(lists.map { it.songs }), interleaved(lists.map { it.rows }), interleaved(lists.map { it.cards }))
    if (sorting == null || lists.size < 2) return whole
    val down = sorting.descending
    fun albums(key: (Album) -> Int) = whole.cards.arranged(down) { (it as? Item.Album)?.album?.let(key) ?: 0 }
    val songs = when (sorting.field) {
        SortField.TITLE -> whole.songs.arranged(down) { sortable(it.name) }
        SortField.ARTIST -> whole.songs.arranged(down) { sortable(it.artists) }
        SortField.ALBUM -> whole.songs.arranged(down) { sortable(it.album) }
        SortField.LENGTH -> whole.songs.arranged(down) { it.durationMs }
        else -> whole.songs
    }
    val rows = when (sorting.field) {
        SortField.NAME -> whole.rows.arranged(down) { sortable(if (it is PlaylistRow.Folder) it.folder.name else (it as PlaylistRow.Playlist).playlist.name) }
        SortField.OWNER -> whole.rows.arranged(down) { sortable((it as? PlaylistRow.Playlist)?.playlist?.owner.orEmpty()) }
        SortField.TRACKS -> whole.rows.arranged(down) { (it as? PlaylistRow.Playlist)?.playlist?.trackCount ?: 0u }
        else -> whole.rows
    }
    val cards = when (sorting.field) {
        SortField.NAME -> whole.cards.arranged(down) { sortable(shown(it).title) }
        SortField.ARTIST -> whole.cards.arranged(down) { sortable(shown(it).detail.orEmpty()) }
        SortField.YEAR -> albums { it.year }
        SortField.TRACKS -> albums { it.trackCount.toInt() }
        else -> whole.cards
    }
    return Listing(null, songs, rows, cards)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryPage() = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val shown = shownSources()
    val libraries = shown.filter { it.library }
    val parts = Part.entries.filter { part -> libraries.any(part::takes) }
    var chosen by rememberSaveable { mutableStateOf(Part.Playlists) }
    val part = chosen.takeIf { it in parts } ?: parts.firstOrNull() ?: Part.Playlists
    val sortings = LocalEntry.current.remember("sortings") { mutableStateOf(mapOf<Pair<Part, Boolean>, Sorting>()) }
    val sources = libraries.filter(part::takes)
    val several = sources.size > 1
    val sorting = sortings.value[part to several]
    // Lists of several sources are sorted here, where all of them are known.
    val asked = sorting.takeUnless { several }

    // Every tab keeps its own lists, so going back and forth between them shows them at once.
    val lists = sources.map { source ->
        source to loaded<Listing>(Of(source.slug, part to asked)) { emit ->
            emit(read(source.slug, part, Wanted(asked, Sieve(null, null, null, false, false, false), SEED)))
        }.also { Again(source, it) }
    }
    val changes by Core.libraryChanges.collectAsStateWithLifecycle()
    val downloads by Core.downloadChanges.collectAsStateWithLifecycle()
    LaunchedEffect(lists.map { it.second }, changes, if (part == Part.Downloads) downloads else 0) {
        delay(SETTLE)
        lists.forEach { (_, list) -> list.load() }
    }
    val values = lists.mapNotNull { (_, list) -> list.value }
    val listing by produceState<Listing?>(null, values, sorting) { value = withContext(Dispatchers.Default) { collated(values, sorting) } }

    Bar(stringResource(R.string.library)) {
        if (shown.isNotEmpty()) {
            GlyphButton(R.drawable.ic_clock, R.string.history) { navigator.open(Screen.History(shown.singleOrNull()?.slug)) }
            val sorts = if (several) part.sorts.map { SortChoice(it, it == SortField.YEAR || it == SortField.TRACKS, true) }
            else values.singleOrNull()?.state?.choices?.sorts.orEmpty().takeUnless { part == Part.Episodes }.orEmpty()
            SortMenu(sorts, sorting, mixed = several) { choice ->
                sortings.value = if (choice == null) sortings.value - (part to several) else sortings.value + ((part to several) to choice)
            }
        }
        AccountButton()
    }
    if (shown.isEmpty()) return@Column SignInFirst()
    SourceChips()
    if (libraries.isEmpty()) return@Column Empty(
        stringResource(R.string.guest_library), R.drawable.ic_library_big, action = stringResource(R.string.add_account),
    ) { navigator.open(Screen.Services) }

    LazyRow(
        contentPadding = PaddingValues(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(parts) { choice ->
            FilterChip(part == choice, { chosen = choice }, { Text(stringResource(choice.title)) })
        }
    }
    val waiting = lists.any { (_, list) -> list.loading && list.value == null || list.value?.state?.loading == true }
    PullToRefreshBox(false, { Core.refresh(sources.map(Source::slug)) }, Modifier.fillMaxSize()) {
        val held = listing ?: Listing(null)
        val troubles = lists.filter { (_, list) -> list.error != null && list.value == null }
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            fun wide(key: Any? = null, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }
            for ((source, list) in troubles) wide("${source.slug} trouble") { SourceTrouble(source, list.error!!, list::load) }
            if (held.isEmpty) wide {
                if (waiting || listing == null) Waiting()
                else if (troubles.isEmpty()) Empty(
                    stringResource(if (part == Part.Podcasts || part == Part.Episodes) R.string.podcasts_empty else R.string.library_empty),
                    if (part == Part.Podcasts || part == Part.Episodes) R.drawable.ic_mic_vocal else R.drawable.ic_library_big,
                )
            }
            items(held.rows, span = { GridItemSpan(maxLineSpan) }, contentType = { "row" }) { PlaylistItem(it) }
            if (part == Part.Downloads) items(held.cards, span = { GridItemSpan(maxLineSpan) }, contentType = { "match" }) { BestMatch(it) }
            else items(held.cards, contentType = { "card" }) { Card(it, Modifier.padding(horizontal = 8.dp)) }
            if (held.songs.isNotEmpty()) {
                val origin = Origin(OriginKind.LIBRARY, "", "")
                // Episodes are listened to one by one, the newest first.
                if (part != Part.Episodes) wide {
                    PlayButtons(
                        Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 8.dp),
                        play = { playFrom(held.songs, first(held.songs), origin) },
                        shuffle = { shuffled(held.songs, origin) },
                    )
                }
                itemsIndexed(held.songs, span = { _, _ -> GridItemSpan(maxLineSpan) }, contentType = { _, _ -> "track" }) { index, track ->
                    TrackRow(track) { playFrom(held.songs, index, origin) }
                }
            }
        }
    }
}

/** Where a list starts by itself: at its first song that an account can play in full, if there is one. */
private fun first(songs: List<Track>): Int =
    songs.indexOfFirst { it.plays && it.provider !in Core.unpaid.value }.takeIf { it >= 0 } ?: songs.indexOfFirst(Track::plays)

/** Changes of the library come in bursts, and one read after them is enough. */
private const val SETTLE = 150L

/** Keys the random order of a list, so it holds still while the app runs. */
private val SEED = kotlin.random.Random.nextLong(Long.MAX_VALUE).toULong()

private suspend fun Sonora.read(slug: String, part: Part, wanted: Wanted): Listing = when (part) {
    Part.Playlists -> libraryPlaylists(slug, wanted).let { Listing(it.state, rows = it.rows) }
    Part.Songs -> librarySongs(slug, wanted).let { Listing(it.state, songs = it.rows) }
    Part.Albums, Part.Podcasts -> libraryAlbums(slug, wanted).let { list -> Listing(list.state, cards = list.rows.map { Item.Album(it) }) }
    Part.Artists -> libraryArtists(slug, wanted).let { list -> Listing(list.state, cards = list.rows.map { Item.Artist(it) }) }
    Part.Episodes -> librarySongs(slug, wanted).let { list ->
        Listing(list.state, songs = list.rows.arranged(descending = true) { Podcasts.episode(it.id)?.published ?: 0 })
    }
    Part.Downloads -> downloads(slug).let { list: DownloadList ->
        Listing(null, songs = list.songs, cards = list.collections.map { it.item })
    }
}

/** The orders a list can be in. One of several sources can also have them take turns, which is `null`. */
@Composable
private fun SortMenu(sorts: List<SortChoice>, sorting: Sorting?, mixed: Boolean, choose: (Sorting?) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    if (sorts.isEmpty()) return@Box
    GlyphButton(R.drawable.ic_arrow_up_down, R.string.sort) { open = true }
    DropdownMenu(open, { open = false }) {
        if (mixed) DropdownMenuItem(
            text = { Text(stringResource(R.string.sort_mixed)) },
            trailingIcon = { if (sorting == null) Glyph(R.drawable.ic_check, null, size = 16.dp) },
            onClick = {
                open = false
                choose(null)
            },
        )
        for (choice in sorts) DropdownMenuItem(
            text = { Text(stringResource(choice.field.title)) },
            trailingIcon = { if (sorting?.field == choice.field) Glyph(R.drawable.ic_check, null, size = 16.dp) },
            onClick = {
                open = false
                // The order that is already chosen turns around.
                val turned = sorting?.takeIf { it.field == choice.field && choice.directed }?.descending?.not()
                choose(Sorting(choice.field, turned ?: choice.descendsFirst))
            },
        )
    }
}

private val SortField.title: Int
    get() = when (this) {
        SortField.TITLE -> R.string.sort_title
        SortField.ARTIST -> R.string.sort_artist
        SortField.ALBUM -> R.string.sort_album
        SortField.GENRE -> R.string.sort_genre
        SortField.DATE_ADDED -> R.string.sort_added
        SortField.DATE_LIKED -> R.string.sort_liked
        SortField.ADDED_BY -> R.string.sort_added_by
        SortField.LENGTH -> R.string.sort_length
        SortField.NAME -> R.string.sort_name
        SortField.OWNER -> R.string.sort_owner
        SortField.YEAR -> R.string.sort_year
        SortField.MODIFIED -> R.string.sort_modified
        SortField.TRACKS -> R.string.sort_tracks
        SortField.RANDOM -> R.string.sort_random
    }

@Composable
private fun PlaylistItem(row: PlaylistRow) {
    val navigator = LocalNavigator.current
    when (row) {
        is PlaylistRow.Folder -> ItemRow(
            row.folder.name, songsAnd(row.folder.playlists, R.plurals.playlists), source = row.folder.provider,
            lead = { Artwork(null, Modifier.size(52.dp), empty = R.drawable.ic_folder) },
            onClick = { navigator.open(Screen.Folder(row.folder.provider, row.folder.id, row.folder.name)) },
        )
        is PlaylistRow.Playlist -> ItemRow(
            row.playlist.name, listOf(row.playlist.owner, songsAnd(row.playlist.trackCount, R.plurals.songs)).joined(), source = row.playlist.provider,
            lead = { Artwork(row.playlist.cover, Modifier.size(52.dp), empty = R.drawable.ic_list_music) },
            onClick = { navigator.open(Screen.Playlist(row.playlist.provider, row.playlist.id)) },
        )
    }
}

/** A count with its noun, or nothing for the zero that stands for an unknown one. */
@Composable
private fun songsAnd(count: UInt, noun: Int): String? =
    if (count == 0u) null else pluralStringResource(noun, count.toInt(), count.toInt())

@Composable
fun FolderPage(screen: Screen.Folder) = Column(Modifier.fillMaxSize()) {
    Bar(screen.name)
    val rows = loaded<List<PlaylistRow>>("folder") { emit -> emit(folderPlaylists(screen.provider, screen.id).orEmpty()) }
    Content(rows) { list -> LazyColumn(Modifier.fillMaxSize()) { items(list) { PlaylistItem(it) } } }
}

/** The top of an album, artist or playlist: its picture, name and what can be done with it. */
@Composable
private fun Header(
    provider: String, title: String, detail: String, cover: String?, origin: Origin, tracks: List<Track>,
    saved: Boolean, kind: SavedKind?, download: CollectionKind?, round: Boolean = false, whole: Boolean = true,
    openDetail: (() -> Unit)? = null,
) = Column(Modifier.fillMaxWidth().padding(horizontal = Edge), horizontalAlignment = Alignment.CenterHorizontally) {
    val sonora = Core.sonora
    val large = remember(cover) { cover?.let { sonora?.coverLarge(provider, it) } }
    val canPlay = tracks.any(Track::plays)
    val podcast = LocalSources.current[provider]?.podcasts == true
    Artwork(large, Modifier.padding(top = 8.dp).size(220.dp), if (round) CircleShape else MaterialTheme.shapes.large)
    Text(title, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    SourceLine(provider, modifier = Modifier.padding(top = 4.dp))
    if (detail.isNotEmpty()) Muted(
        detail, (if (openDetail != null) Modifier.clickable(onClick = openDetail) else Modifier).padding(top = 4.dp), lines = 2,
    )
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val signedIn = Core.account(provider)?.authenticated == true
        if (kind != null && signedIn) GlyphButton(
            if (saved) R.drawable.ic_heart_filled else R.drawable.ic_heart, when {
                podcast -> if (saved) R.string.unfollow else R.string.follow
                else -> if (saved) R.string.unsave else R.string.save
            },
        ) { Core.save(provider, kind, origin.id, !saved) }
        if (download != null) DownloadButton(provider, download, origin.id)
        if (!podcast && sonora?.abilities(provider)?.radio == true) GlyphButton(R.drawable.ic_radio, R.string.start_radio) {
            Core.act { startCollectionRadio(provider, origin) }
        }
    }
    if (canPlay) {
        val start = { shuffle: Boolean ->
            // A list that is not read to its end is read by the core first.
            if (whole) Core.playAll(provider, tracks.filter(Track::plays).map(Track::id), shuffle, origin)
            else Core.act { playCollection(provider, origin, shuffle) }
        }
        PlayButtons(Modifier.fillMaxWidth().padding(bottom = 8.dp), play = {
            if (whole) playFrom(tracks, tracks.indexOfFirst(Track::plays), origin) else start(false)
        }, shuffle = { start(true) })
    }
}

@Composable
private fun DownloadButton(provider: String, kind: CollectionKind, id: String) {
    val sonora = Core.sonora ?: return
    if (!sonora.offersDownloads(provider) || LocalSources.current[provider]?.phone == true) return
    val changes by Core.downloadChanges.collectAsStateWithLifecycle()
    val state = remember(changes) { sonora.collectionDownload(provider, kind, id) }
    when (state?.state) {
        null, DownloadState.FAILED -> GlyphButton(R.drawable.ic_download, R.string.download) {
            Core.act { downloadCollection(provider, kind, id) }
        }
        DownloadState.DONE -> GlyphButton(R.drawable.ic_circle_check, R.string.remove_download) {
            Core.act { removeDownloadedCollection(provider, kind, id) }
        }
        else -> Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator({ state.share }, Modifier.size(28.dp), strokeWidth = 2.dp)
            GlyphButton(R.drawable.ic_x, R.string.cancel_download, size = 14.dp) {
                Core.act { removeDownloadedCollection(provider, kind, id) }
            }
        }
    }
}

@Composable
fun AlbumPage(screen: Screen.Album) = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val kept by Core.kept.collectAsStateWithLifecycle()
    val podcast = LocalSources.current[screen.provider]?.podcasts == true
    val detail = loaded<AlbumDetail>("album") { emit -> emit(album(screen.provider, screen.id)) }
    Bar("")
    Content(detail) { (album, tracks) ->
        val artist = album.artistRefs.firstNotNullOfOrNull { it.id }
        val more = loaded<AlbumMore>("more") { emit -> emit(albumMore(screen.provider, screen.id, artist)) }
        val origin = Origin(OriginKind.ALBUM, album.id, album.name)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Header(
                    screen.provider, album.name, listOf(album.artists, album.year.takeIf { it > 0 && !podcast }?.toString()).joined(), album.cover,
                    origin, tracks, album.id in kept.of(screen.provider).albums, SavedKind.ALBUM, CollectionKind.ALBUM,
                    openDetail = artist?.let { { navigator.open(Screen.Artist(screen.provider, it)) } },
                )
            }
            tracks(tracks, origin, numbered = !podcast)
            album.rights?.let { rights -> item { Muted(rights, Modifier.padding(Edge), lines = 3) } }
            more.value?.let {
                shelf(R.string.also_like, it.alsoLike.map { album -> Item.Album(album) })
                shelf(R.string.similar, it.similar.map { artist -> Item.Artist(artist) })
            }
        }
    }
}

@Composable
fun PlaylistPage(screen: Screen.Playlist) = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val kept by Core.kept.collectAsStateWithLifecycle()
    val whole = LocalEntry.current.remember("whole") { mutableStateOf(false) }
    val detail = loaded<PlaylistDetail>("playlist") { emit ->
        val first = playlist(screen.provider, screen.id)
        emit(first)
        finishPlaylist(screen.provider, screen.id)
        // The rest is sorted by nothing, which is the playlist's own order.
        val all = playlistRows(screen.provider, screen.id, Wanted(null, Sieve(null, null, null, false, false, false), 0uL))
        if (all.rows.size >= first.tracks.size) emit(first.copy(tracks = all.rows))
        whole.value = true
    }
    Bar("")
    Content(detail) { (playlist, tracks) ->
        val origin = Origin(OriginKind.PLAYLIST, playlist.id, playlist.name)
        val count = maxOf(playlist.trackCount, tracks.size.toUInt())
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Header(
                    screen.provider, playlist.name, listOf(playlist.owner, songsAnd(count, R.plurals.songs)).joined(), playlist.cover,
                    origin, tracks, playlist.id in kept.of(screen.provider).playlists, SavedKind.PLAYLIST.takeUnless { playlist.owned },
                    CollectionKind.PLAYLIST, whole = whole.value,
                )
            }
            tracks(tracks, origin)
            if (detail.loading) item { Waiting() }
            if (tracks.isEmpty() && !detail.loading) item { Empty(stringResource(R.string.playlist_empty), R.drawable.ic_list_music) }
        }
    }
    // The first songs stay on screen when the rest does not come, so say why the list ends there.
    val error = detail.error
    if (detail.value != null && error != null) LaunchedEffect(error) { Core.say(Message.Failure(error)) }
}

@Composable
fun ArtistPage(screen: Screen.Artist) = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val kept by Core.kept.collectAsStateWithLifecycle()
    val detail = loaded<ArtistDetail>("artist") { emit -> emit(artist(screen.provider, screen.id)) }
    Bar("")
    Content(detail) { artist ->
        val more = loaded<ArtistMore>("more") { emit ->
            val sink = object : ArtistSink {
                override fun more(more: ArtistMore) = emit(more)
            }
            emit(artistMore(screen.provider, screen.id, artist.albums.map { it.id }, artist.albums.firstOrNull()?.id, sink))
        }
        val rest = more.value
        val songs = artist.topTracks.ifEmpty { rest?.topTracks.orEmpty() }
        val origin = Origin(OriginKind.ARTIST, artist.id, artist.name)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                val listeners = artist.monthlyListeners?.let { stringResource(R.string.monthly_listeners, "%,d".format(it.toLong())) }
                Header(
                    screen.provider, artist.name, listeners.orEmpty(), artist.cover, origin, songs,
                    artist.id in kept.of(screen.provider).artists, SavedKind.ARTIST, null, round = true,
                )
            }
            if (songs.isNotEmpty()) {
                item { Heading(stringResource(R.string.popular)) }
                tracks(songs.take(TOP), origin)
            }
            shelf(R.string.albums, rest?.albums.orEmpty().ifEmpty { artist.albums }.map { Item.Album(it) })
            shelf(R.string.appears_on, rest?.appearsOn.orEmpty().map { Item.Album(it) })
            shelf(R.string.playlists, rest?.playlists.orEmpty().map { Item.Playlist(it) })
            shelf(R.string.similar, rest?.similar.orEmpty().map { card: ArtistCard -> Item.Artist(card) })
            artist.biography?.takeIf(String::isNotBlank)?.let { biography ->
                item { Heading(stringResource(R.string.about_artist)) }
                item { Muted(biography, Modifier.padding(horizontal = Edge), lines = 40) }
            }
        }
    }
}

private const val TOP = 10

@Composable
fun BrowsePageView(screen: Screen.Browse) = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val detail = loaded<BrowseDetail>("browse") { emit ->
        emit(browse(screen.provider, screen.page, object : BrowseSink {
            override fun page(page: BrowseDetail) = emit(page)
        }))
    }
    Bar(detail.value?.name?.ifEmpty { null } ?: screen.title.orEmpty())
    Content(detail) { page ->
        val single = page.shelves.singleOrNull()
        when {
            page.shelves.isEmpty() && page.featured.isEmpty() -> if (detail.loading) Waiting() else Empty(stringResource(R.string.nothing_here))
            // A page of one shelf is that shelf in full, which reads better as a grid.
            single != null && page.featured.isEmpty() && single.items.none { it is Item.Track } -> CardGrid(single.items)
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                shelf("", page.featured.map { it.item })
                for (shelf in page.shelves) shelf(screen.provider, shelf, navigator)
            }
        }
    }
}

/** What was played, the latest first, whichever source it came from. */
@Composable
fun HistoryPage(screen: Screen.History) = Column(Modifier.fillMaxSize()) {
    Bar(stringResource(R.string.history))
    val sources = LocalSources.current.values.filter { screen.provider == null || it.slug == screen.provider }
    val logs = sources.map { source ->
        source to loaded<PlayLog>(Of(source.slug, "history")) { emit -> emit(recents(source.slug)) }.also { Again(source, it) }
    }
    val plays = logs.mapNotNull { (_, log) -> log.value?.plays }
    val songs = remember(plays) { timeline(plays) { it.at } }.map { it.track }
    LazyColumn(Modifier.fillMaxSize()) {
        for ((source, log) in logs) log.error?.let { error -> item { SourceTrouble(source, error, log::load) } }
        if (songs.isEmpty()) item {
            if (logs.any { (_, log) -> log.loading }) Waiting()
            else if (logs.all { (_, log) -> log.error == null }) Empty(stringResource(R.string.history_empty), R.drawable.ic_clock)
        }
        items(songs) { track -> TrackRow(track) { playFrom(listOf(track), 0, null) } }
    }
}
