package org.sonorahq.sonora.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import java.text.DateFormat
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.CoreException
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.PlaylistException
import org.sonorahq.sonora.core.Shelf
import org.sonorahq.sonora.core.ShelfLink
import org.sonorahq.sonora.core.SignInProblem
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.core.BrowsePage
import org.sonorahq.sonora.files.Podcasts
import org.sonorahq.sonora.model.Core
import org.sonorahq.sonora.model.Cover
import org.sonorahq.sonora.model.of
import org.sonorahq.sonora.model.plays

val Edge = 16.dp
private val CardWidth = 148.dp

@Composable
fun Glyph(@DrawableRes icon: Int, label: String?, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = LocalContentColor.current) =
    Icon(painterResource(icon), label, modifier.size(size), tint)

@Composable
fun GlyphButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    enabled: Boolean = true,
    tint: Color = LocalContentColor.current,
    onClick: () -> Unit,
) = IconButton(onClick, modifier, enabled) {
    Glyph(icon, stringResource(label), size = size, tint = if (enabled) tint else tint.copy(alpha = 0.35f))
}

/** A cover, over the plain tile that stands in for one that is missing or still on its way. */
@Composable
fun Artwork(address: String?, modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.small, @DrawableRes empty: Int = R.drawable.ic_music) =
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
        Glyph(empty, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (address != null) AsyncImage(Cover(address), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, lines: Int = 1) = Text(
    text, modifier,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyMedium,
    maxLines = lines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, source: String? = null, open: (() -> Unit)? = null) = Row(
    modifier
        .fillMaxWidth()
        .then(if (open != null) Modifier.clickable(onClick = open) else Modifier)
        .padding(horizontal = Edge, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (source != null) SourceLine(source)
    }
    if (open != null) Glyph(R.drawable.ic_chevron_right, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Bar(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    val navigator = LocalNavigator.current
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = {
            if (LocalEntry.current.screen !is Screen.Root) GlyphButton(R.drawable.ic_chevron_left, R.string.back) { navigator.back() }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
    )
}

/** The usual row of a list: a picture, two lines and what sits at the end. The second names the [source]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemRow(
    title: String,
    detail: String?,
    modifier: Modifier = Modifier,
    source: String? = null,
    enabled: Boolean = true,
    active: Boolean = false,
    lead: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    end: @Composable RowScope.() -> Unit = {},
) = Row(
    modifier
        .fillMaxWidth()
        .combinedClickable(enabled = enabled, onLongClick = onLongClick, onClick = onClick)
        .heightIn(min = 60.dp)
        .alpha(if (enabled) 1f else 0.4f)
        .padding(start = Edge, end = 4.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (lead != null) {
        lead()
        Spacer(Modifier.width(12.dp))
    }
    Column(Modifier.weight(1f)) {
        Text(
            title, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, style = MaterialTheme.typography.bodyLarge,
        )
        if (source != null) SourceLine(source, detail) else if (!detail.isNullOrEmpty()) Muted(detail)
    }
    end()
}

/** A song. Its menu opens from the button at the end or a long press. */
@Composable
fun TrackRow(track: Track, number: Boolean = false, onClick: () -> Unit) {
    val navigator = LocalNavigator.current
    val playback by Core.playback.collectAsStateWithLifecycle()
    val kept by Core.kept.collectAsStateWithLifecycle()
    val active = track.id.isNotEmpty() && playback?.track?.let { it.id == track.id && it.provider == track.provider } == true
    ItemRow(
        title = track.name,
        detail = listOf(published(track), track.artists).joined(),
        source = track.provider,
        enabled = track.plays,
        active = active,
        lead = {
            when {
                !number -> Artwork(track.cover, Modifier.size(46.dp))
                active -> Glyph(R.drawable.ic_play_filled, null, Modifier.width(28.dp), 16.dp)
                else -> Muted(track.trackNumber.takeIf { it > 0u }?.toString().orEmpty(), Modifier.width(28.dp))
            }
        },
        onLongClick = { navigator.menu = track },
        onClick = onClick,
    ) {
        if (track.explicit) Glyph(R.drawable.ic_explicit, stringResource(R.string.explicit), size = 16.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (track.id in kept.of(track.provider).songs) Glyph(R.drawable.ic_heart_filled, stringResource(R.string.liked), Modifier.padding(start = 8.dp), 14.dp)
        if (track.durationMs > 0uL) Muted(clock(track.durationMs.toLong()), Modifier.padding(start = 8.dp))
        GlyphButton(R.drawable.ic_ellipsis, R.string.more) { navigator.menu = track }
    }
}

/** Songs that play from the one tapped on. */
fun LazyListScope.tracks(tracks: List<Track>, origin: Origin?, numbered: Boolean = false) =
    itemsIndexed(tracks, contentType = { _, _ -> "track" }) { index, track ->
        TrackRow(track, numbered) { playFrom(tracks, index, origin) }
    }

fun playFrom(tracks: List<Track>, index: Int, origin: Origin?) {
    val chosen = tracks.getOrNull(index) ?: return
    // Rows the service cannot play have no place in the queue, so the index moves up past them.
    val playable = tracks.filter(Track::plays)
    if (playable.any { it.provider != chosen.provider }) return Core.playMixed(tracks.drop(index).filter(Track::plays), origin)
    Core.play(chosen.provider, playable.map(Track::id), tracks.take(index).count(Track::plays), origin)
}

/** Plays songs in a random order, from whichever sources they are. */
fun shuffled(tracks: List<Track>, origin: Origin) {
    val whole = tracks.filter(Track::plays)
    val playable = whole.filter { it.provider !in Core.unpaid.value }.ifEmpty { whole }
    val provider = playable.firstOrNull()?.provider ?: return
    if (playable.any { it.provider != provider }) Core.playMixed(playable.shuffled(), origin)
    else Core.playAll(provider, playable.map(Track::id), true, origin)
}

/** When an episode of a podcast came out. Nothing for a song. */
@Composable
fun published(track: Track): String? {
    if (LocalSources.current[track.provider]?.podcasts != true) return null
    return remember(track.id) {
        Podcasts.episode(track.id)?.published?.takeIf { it > 0 }?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(it) }
    }
}

fun play(item: Item) {
    when (item) {
        is Item.Track -> playFrom(listOf(item.track), 0, Origin(OriginKind.HOME, "", ""))
        is Item.Station -> Core.act {
            startCollectionRadio(item.station.provider, Origin(OriginKind.STATION, item.station.id, item.station.name))
        }
        else -> Unit
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Card(item: Item, modifier: Modifier = Modifier) {
    val navigator = LocalNavigator.current
    val shown = shown(item)
    val round = item is Item.Artist
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(
                onLongClick = (item as? Item.Track)?.let { { navigator.menu = it.track } },
                onClick = { navigator.open(item) },
            )
            .padding(4.dp),
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Artwork(
            shown.cover, Modifier.fillMaxWidth().aspectRatio(1f),
            if (round) CircleShape else MaterialTheme.shapes.medium, shown.icon,
        )
        Text(
            shown.title, Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium,
        )
        if (!shown.detail.isNullOrEmpty()) Muted(shown.detail)
        SourceLine(item.provider)
    }
}

class Shown(val title: String, val detail: String?, val cover: String?, @DrawableRes val icon: Int)

fun shown(item: Item): Shown = when (item) {
    is Item.Track -> Shown(item.track.name, item.track.artists, item.track.cover, R.drawable.ic_music)
    is Item.Album -> Shown(item.album.name, item.album.artists, item.album.cover, R.drawable.ic_disc_3)
    is Item.Playlist -> Shown(item.playlist.name, item.playlist.owner, item.playlist.cover, R.drawable.ic_list_music)
    is Item.Artist -> Shown(item.artist.name, null, item.artist.cover, R.drawable.ic_user_round)
    is Item.Genre -> Shown(item.genre.name, null, item.genre.cover, R.drawable.ic_music)
    is Item.Station -> Shown(item.station.name, null, item.station.cover, R.drawable.ic_radio)
    is Item.Account -> Shown(item.account.name, null, item.account.cover, R.drawable.ic_user_round)
}

fun LazyListScope.shelf(@StringRes title: Int, items: List<Item>) = shelf(items) { Heading(stringResource(title)) }

fun LazyListScope.shelf(title: String, items: List<Item>, source: String? = null, key: String? = null, open: (() -> Unit)? = null) =
    shelf(items, key) { if (title.isNotEmpty()) Heading(title, source = source, open = open) }

private fun LazyListScope.shelf(items: List<Item>, key: String? = null, heading: @Composable () -> Unit) {
    if (items.isEmpty()) return
    item(key?.let { "$it heading" }, contentType = "heading") { heading() }
    item(key, contentType = "shelf") {
        LazyRow(contentPadding = PaddingValues(horizontal = Edge - 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(items) { _, item -> Card(item, Modifier.width(CardWidth)) }
        }
    }
}

/** A shelf as [provider] puts it together. Its heading names the source where a page has [several]. */
fun LazyListScope.shelf(provider: String, shelf: Shelf, navigator: Navigator, several: Boolean = false, key: String? = null) {
    val open: (() -> Unit)? = when (val more = shelf.more) {
        is ShelfLink.Shelf -> ({ navigator.open(Screen.Browse(provider, BrowsePage.Shelf(more.id), shelf.title)) })
        ShelfLink.Picks -> ({ navigator.open(Screen.Browse(provider, BrowsePage.Picks, shelf.title)) })
        ShelfLink.Recents -> ({ navigator.open(Screen.History(provider)) })
        // The feed of new releases has no page here yet.
        ShelfLink.Releases, null -> null
    }
    shelf(shelf.title, shelf.items, provider.takeIf { several }, key, open)
}

@Composable
fun Waiting(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxSize().padding(48.dp), Alignment.Center) { CircularProgressIndicator() }

@Composable
fun Empty(text: String, @DrawableRes icon: Int = R.drawable.ic_music, action: String? = null, onAction: () -> Unit = {}) = Column(
    Modifier.fillMaxSize().padding(32.dp),
    Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    Alignment.CenterHorizontally,
) {
    Glyph(icon, null, size = 36.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (action != null) OutlinedButton(onAction) { Text(action) }
}

/** The page of a [loader]: what it brought, that it is on its way, or why it did not come. */
@Composable
fun <T : Any> Content(loader: Loader<T>, content: @Composable (T) -> Unit) {
    val value = loader.value
    val error = loader.error
    when {
        value != null -> content(value)
        error != null -> Empty(describe(error), R.drawable.ic_circle_alert, action = stringResource(R.string.retry), onAction = loader::load)
        loader.loading -> Waiting()
        else -> Empty(stringResource(R.string.nothing_here))
    }
}

@Composable
fun PlayButtons(modifier: Modifier = Modifier, play: () -> Unit, shuffle: () -> Unit) =
    Row(modifier, Arrangement.spacedBy(8.dp)) {
        Button(play, Modifier.weight(1f)) {
            Glyph(R.drawable.ic_play_filled, null, size = 16.dp)
            Text(stringResource(R.string.play), Modifier.padding(start = 8.dp), maxLines = 1)
        }
        OutlinedButton(shuffle, Modifier.weight(1f)) {
            Glyph(R.drawable.ic_shuffle, null, size = 16.dp)
            Text(stringResource(R.string.shuffle), Modifier.padding(start = 8.dp), maxLines = 1)
        }
    }

/** What a failed call means to the listener. */
@Composable
fun describe(error: Throwable): String = stringResource(
    when (error) {
        is CoreException.NotSignedIn -> R.string.error_signed_out
        is CoreException.Offline, is PlaylistException.Offline -> R.string.error_offline
        is CoreException.Busy -> R.string.error_busy
        is CoreException.Blocked -> R.string.error_blocked
        is CoreException.SignIn -> describe(error.problem)
        // Now and then an earlier sign-in keeps the port the browser is sent back to until the app ends.
        else -> if ("Address already in use" in error.message.orEmpty()) R.string.sign_in_restart else R.string.error_failed
    },
)

@StringRes
fun describe(problem: SignInProblem): Int = when (problem) {
    SignInProblem.PREMIUM -> R.string.sign_in_premium
    SignInProblem.SUBSCRIPTION -> R.string.sign_in_subscription
    SignInProblem.REGION -> R.string.sign_in_region
    SignInProblem.CREDENTIALS -> R.string.sign_in_credentials
    SignInProblem.PASSWORD -> R.string.sign_in_password
    SignInProblem.NETWORK -> R.string.error_offline
    SignInProblem.BLOCKED -> R.string.error_blocked
    SignInProblem.CANCELLED -> R.string.sign_in_cancelled
    SignInProblem.REFUSED -> R.string.sign_in_refused
}

/** A length or a position as `3:07` or `1:02:45`. */
fun clock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val (hours, minutes, rest) = Triple(seconds / 3600, seconds / 60 % 60, seconds % 60)
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, rest) else "%d:%02d".format(minutes, rest)
}
