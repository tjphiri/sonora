package org.sonorahq.sonora.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.AlbumDetail
import org.sonorahq.sonora.core.AlbumMore
import org.sonorahq.sonora.core.ArtistCard
import org.sonorahq.sonora.core.ArtistDetail
import org.sonorahq.sonora.core.ArtistMore
import org.sonorahq.sonora.core.ArtistSink
import org.sonorahq.sonora.core.BrowseDetail
import org.sonorahq.sonora.core.BrowseSink
import org.sonorahq.sonora.core.CollectionKind
import org.sonorahq.sonora.core.DownloadList
import org.sonorahq.sonora.core.DownloadState
import org.sonorahq.sonora.core.Genre
import org.sonorahq.sonora.core.HomeFeed
import org.sonorahq.sonora.core.HomeSink
import org.sonorahq.sonora.core.Item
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
import org.sonorahq.sonora.core.SortField
import org.sonorahq.sonora.core.Sorting
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.files.PhoneFiles
import org.sonorahq.sonora.model.Core

/** The button with the account on show, which leads to the settings. */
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomePage(slug: String?) = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    Bar(stringResource(R.string.home)) { AccountButton() }
    if (slug == null) return@Column SignInFirst()
    val feed = loaded<HomeFeed>("home") { emit ->
        home(slug, object : HomeSink {
            override fun feed(feed: HomeFeed) = emit(feed)
            override fun settled(feed: HomeFeed) = emit(feed)
        })
    }
    PullToRefreshBox(feed.loading && feed.value != null, feed::load, Modifier.fillMaxSize()) {
        Content(feed) { home ->
            if (home.quickPicks.isEmpty() && home.shelves.isEmpty()) return@Content when (feed.loading) {
                true -> Waiting()
                false -> Empty(stringResource(R.string.home_empty))
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                shelf(R.string.quick_picks, home.quickPicks)
                shelves(slug, home.shelves, navigator)
            }
        }
    }
}

@Composable
fun SearchPage(slug: String?) = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val entry = LocalEntry.current
    Bar(stringResource(R.string.search)) { AccountButton() }
    if (slug == null) return@Column SignInFirst()
    val query = entry.remember("query") { mutableStateOf("") }
    val found = entry.remember("found") { mutableStateOf<SearchResults?>(null) }
    val error = entry.remember("error") { mutableStateOf<Throwable?>(null) }
    val asked = entry.remember("asked") { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val genres = loaded<List<Genre>>("genres") { emit -> emit(genres(slug)) }

    OutlinedTextField(
        query.value, { query.value = it },
        Modifier.fillMaxWidth().padding(horizontal = Edge),
        placeholder = { Text(stringResource(R.string.search_hint)) },
        leadingIcon = { Glyph(R.drawable.ic_search, null, size = 18.dp) },
        trailingIcon = {
            if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else if (query.value.isNotEmpty()) GlyphButton(R.drawable.ic_x, R.string.clear, size = 18.dp) { query.value = "" }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
    LaunchedEffect(query.value) {
        val text = query.value.trim()
        if (text == asked.value) return@LaunchedEffect
        error.value = null
        if (text.isEmpty()) {
            asked.value = ""
            found.value = null
            return@LaunchedEffect
        }
        delay(TYPING)
        searching = true
        try {
            Core.sonora?.search(slug, text, object : SearchSink {
                override fun results(results: SearchResults) {
                    if (query.value.trim() == text) found.value = results
                }
            })
            asked.value = text
        } catch (failure: org.sonorahq.sonora.core.CoreException) {
            error.value = failure
        } finally {
            searching = false
        }
    }

    val results = found.value
    val failure = error.value
    when {
        query.value.isBlank() -> genres.value.orEmpty().let { all ->
            if (all.isNotEmpty()) CardGrid(all.map { Item.Genre(it) })
        }
        failure != null -> Empty(describe(failure), R.drawable.ic_circle_alert)
        results == null -> if (searching) Waiting()
        results.isEmpty -> if (!searching) Empty(stringResource(R.string.no_results, query.value.trim()), R.drawable.ic_search)
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            results.best?.let { best ->
                item { Heading(stringResource(R.string.best_match)) }
                item { BestMatch(best) }
            }
            if (results.tracks.isNotEmpty()) {
                item { Heading(stringResource(R.string.songs)) }
                tracks(results.tracks, Origin(OriginKind.SEARCH, "", query.value.trim()))
            }
            shelf(R.string.albums, results.albums.map { Item.Album(it) })
            shelf(R.string.artists, results.artists.map { Item.Artist(it) })
            shelf(R.string.playlists, results.playlists.map { Item.Playlist(it) })
        }
    }
}

/** How long the listener has to stop typing before the search goes out. */
private const val TYPING = 300L

private val SearchResults.isEmpty get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()

@Composable
private fun BestMatch(item: Item) {
    val navigator = LocalNavigator.current
    val shown = shown(item)
    ItemRow(shown.title, shown.detail, lead = {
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

private enum class Part(val title: Int) {
    Playlists(R.string.playlists), Songs(R.string.songs), Albums(R.string.albums), Artists(R.string.artists), Downloads(R.string.downloads)
}

/** One list of the library, whichever kind of thing it holds. */
private class Listing(val state: ListState?, val songs: List<Track> = emptyList(), val rows: List<PlaylistRow> = emptyList(), val cards: List<Item> = emptyList())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryPage(slug: String?) = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val accounts by Core.accounts.collectAsStateWithLifecycle()
    val account = accounts.find { it.slug == slug }
    var part by rememberSaveable { mutableStateOf(Part.Playlists) }
    val sortings = LocalEntry.current.remember("sortings") { mutableStateOf(mapOf<Part, Sorting>()) }
    val sorting = sortings.value[part]
    val phone by PhoneFiles.slug.collectAsStateWithLifecycle()
    val parts = Part.entries.filter { it != Part.Downloads || account?.downloads == true && slug != phone }

    // Every tab keeps its own list, so going back and forth between them shows it at once.
    val list = loaded<Listing>(part to sorting) { emit ->
        if (slug == null) return@loaded
        val wanted = org.sonorahq.sonora.core.Arrangement(sorting, Sieve(null, null, null, false, false, false), SEED)
        emit(read(slug, part, wanted))
    }
    val changes by Core.libraryChanges.collectAsStateWithLifecycle()
    val downloads by Core.downloadChanges.collectAsStateWithLifecycle()
    LaunchedEffect(list, changes, if (part == Part.Downloads) downloads else 0) {
        delay(SETTLE)
        list.load()
    }

    Bar(stringResource(R.string.library)) {
        if (slug != null) {
            GlyphButton(R.drawable.ic_clock, R.string.history) { navigator.open(Screen.History(slug)) }
            list.value?.state?.let { state -> SortMenu(state, sorting) { sortings.value += part to it } }
        }
        AccountButton()
    }
    if (slug == null) return@Column SignInFirst()
    if (account?.authenticated == false && account.away.not()) return@Column Empty(
        stringResource(R.string.guest_library), R.drawable.ic_library_big, action = stringResource(R.string.add_account),
    ) { navigator.open(Screen.Services) }

    LazyRow(
        contentPadding = PaddingValues(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(parts) { choice ->
            FilterChip(part == choice, { part = choice }, { Text(stringResource(choice.title)) })
        }
    }
    PullToRefreshBox(false, { Core.openLibrary(slug, refresh = true) }, Modifier.fillMaxSize()) {
        Content(list) { listing ->
            val empty = listing.songs.isEmpty() && listing.rows.isEmpty() && listing.cards.isEmpty()
            when {
                empty && listing.state?.loading == true -> Waiting()
                empty -> Empty(stringResource(R.string.library_empty), R.drawable.ic_library_big)
                part == Part.Albums || part == Part.Artists -> CardGrid(listing.cards)
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(listing.rows) { PlaylistItem(it) }
                    items(listing.cards) { BestMatch(it) }
                    if (listing.songs.isNotEmpty()) {
                        item {
                            PlayButtons(
                                Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 8.dp),
                                play = { playFrom(listing.songs, 0, Origin(OriginKind.LIBRARY, "", "")) },
                                shuffle = { shuffled(slug, listing.songs, Origin(OriginKind.LIBRARY, "", "")) },
                            )
                        }
                        tracks(listing.songs, Origin(OriginKind.LIBRARY, "", ""))
                    }
                }
            }
        }
    }
}

/** Changes of the library come in bursts, and one read after them is enough. */
private const val SETTLE = 150L

/** Keys the random order of a list, so it holds still while the app runs. */
private val SEED = kotlin.random.Random.nextLong(Long.MAX_VALUE).toULong()

private suspend fun Sonora.read(slug: String, part: Part, wanted: org.sonorahq.sonora.core.Arrangement): Listing = when (part) {
    Part.Playlists -> libraryPlaylists(slug, wanted).let { Listing(it.state, rows = it.rows) }
    Part.Songs -> librarySongs(slug, wanted).let { Listing(it.state, songs = it.rows) }
    Part.Albums -> libraryAlbums(slug, wanted).let { list -> Listing(list.state, cards = list.rows.map { Item.Album(it) }) }
    Part.Artists -> libraryArtists(slug, wanted).let { list -> Listing(list.state, cards = list.rows.map { Item.Artist(it) }) }
    Part.Downloads -> downloads(slug).let { list: DownloadList ->
        Listing(null, songs = list.songs, cards = list.collections.map { it.item })
    }
}

private fun shuffled(provider: String, tracks: List<Track>, origin: Origin) = Core.tap {
    playAll(provider, tracks.filter { it.playable && it.id.isNotEmpty() }.map(Track::id), true, origin)
}

@Composable
private fun SortMenu(state: ListState, sorting: Sorting?, choose: (Sorting) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    if (state.choices.sorts.isEmpty()) return@Box
    GlyphButton(R.drawable.ic_arrow_up_down, R.string.sort) { open = true }
    DropdownMenu(open, { open = false }) {
        for (choice in state.choices.sorts) DropdownMenuItem(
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
            row.folder.name, songsAnd(row.folder.playlists, R.plurals.playlists),
            lead = { Artwork(null, Modifier.size(52.dp), empty = R.drawable.ic_folder) },
            onClick = { navigator.open(Screen.Folder(row.folder.provider, row.folder.id, row.folder.name)) },
        )
        is PlaylistRow.Playlist -> ItemRow(
            row.playlist.name, listOf(row.playlist.owner, songsAnd(row.playlist.trackCount, R.plurals.songs)).joined(),
            lead = { Artwork(row.playlist.cover, Modifier.size(52.dp), empty = R.drawable.ic_list_music) },
            onClick = { navigator.open(Screen.Playlist(row.playlist.provider, row.playlist.id)) },
        )
    }
}

/** A count with its noun, or nothing for the zero that stands for an unknown one. */
@Composable
private fun songsAnd(count: UInt, noun: Int): String? =
    if (count == 0u) null else pluralStringResource(noun, count.toInt(), count.toInt())

private fun List<String?>.joined() = filterNot { it.isNullOrBlank() }.joinToString(" · ")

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
    val canPlay = tracks.any { it.playable && it.id.isNotEmpty() }
    Artwork(large, Modifier.padding(top = 8.dp).size(220.dp), if (round) CircleShape else MaterialTheme.shapes.large)
    Text(title, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    if (detail.isNotEmpty()) Muted(
        detail, (if (openDetail != null) Modifier.clickable(onClick = openDetail) else Modifier).padding(top = 4.dp), lines = 2,
    )
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val signedIn = Core.account(provider)?.authenticated == true
        if (kind != null && signedIn) GlyphButton(
            if (saved) R.drawable.ic_heart_filled else R.drawable.ic_heart, if (saved) R.string.unsave else R.string.save,
        ) { Core.save(provider, kind, origin.id, !saved) }
        if (download != null) DownloadButton(provider, download, origin.id)
        if (sonora?.abilities(provider)?.radio == true) GlyphButton(R.drawable.ic_radio, R.string.start_radio) {
            Core.act { startCollectionRadio(provider, origin) }
        }
    }
    if (canPlay) {
        val start = { shuffle: Boolean ->
            // A list that is not read to its end is read by the core first.
            if (whole) Core.tap { playAll(provider, tracks.filter { it.playable && it.id.isNotEmpty() }.map(Track::id), shuffle, origin) }
            else Core.act { playCollection(provider, origin, shuffle) }
        }
        PlayButtons(Modifier.fillMaxWidth().padding(bottom = 8.dp), play = {
            if (whole) playFrom(tracks, tracks.indexOfFirst { it.playable && it.id.isNotEmpty() }, origin) else start(false)
        }, shuffle = { start(true) })
    }
}

@Composable
private fun DownloadButton(provider: String, kind: CollectionKind, id: String) {
    val sonora = Core.sonora ?: return
    val phone by PhoneFiles.slug.collectAsStateWithLifecycle()
    if (!sonora.offersDownloads(provider) || provider == phone) return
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
    val detail = loaded<AlbumDetail>("album") { emit -> emit(album(screen.provider, screen.id)) }
    Bar("")
    Content(detail) { (album, tracks) ->
        val artist = album.artistRefs.firstNotNullOfOrNull { it.id }
        val more = loaded<AlbumMore>("more") { emit -> emit(albumMore(screen.provider, screen.id, artist)) }
        val origin = Origin(OriginKind.ALBUM, album.id, album.name)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Header(
                    screen.provider, album.name, listOf(album.artists, album.year.takeIf { it > 0 }?.toString()).joined(), album.cover,
                    origin, tracks, album.id in kept.albums, SavedKind.ALBUM, CollectionKind.ALBUM,
                    openDetail = artist?.let { { navigator.open(Screen.Artist(screen.provider, it)) } },
                )
            }
            tracks(tracks, origin, numbered = true)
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
        val all = playlistRows(screen.provider, screen.id, org.sonorahq.sonora.core.Arrangement(null, Sieve(null, null, null, false, false, false), 0uL))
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
                    origin, tracks, playlist.id in kept.playlists, SavedKind.PLAYLIST.takeUnless { playlist.owned },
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
    if (detail.value != null && error != null) LaunchedEffect(error) { Core.say(org.sonorahq.sonora.model.Message.Failure(error)) }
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
                    artist.id in kept.artists, SavedKind.ARTIST, null, round = true,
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
                shelves(screen.provider, page.shelves, navigator)
            }
        }
    }
}

@Composable
fun HistoryPage(screen: Screen.History) = Column(Modifier.fillMaxSize()) {
    Bar(stringResource(R.string.history))
    val log = loaded<PlayLog>("history") { emit -> emit(recents(screen.provider)) }
    Content(log) { history ->
        val songs = history.plays.map { it.track }
        if (songs.isEmpty()) return@Content Empty(stringResource(R.string.history_empty), R.drawable.ic_clock)
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(songs) { _, track -> TrackRow(track) { playFrom(listOf(track), 0, null) } }
        }
    }
}
