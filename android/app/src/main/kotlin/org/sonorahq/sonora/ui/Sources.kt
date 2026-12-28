package org.sonorahq.sonora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Account
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.PlaylistRow
import org.sonorahq.sonora.files.PhoneFiles
import org.sonorahq.sonora.files.Podcasts
import org.sonorahq.sonora.model.Core

/** Where something comes from, as the listener knows it. */
data class Source(val account: Account, val name: String, val icon: Int, val colourful: Boolean, val phone: Boolean, val podcasts: Boolean) {
    val slug get() = account.slug
    /** A guest browses and plays, but keeps nothing. An account that is away still shows what was read of it. */
    val library get() = account.authenticated || account.away
}

/** Every source there is, by the slug of its account. */
val LocalSources = staticCompositionLocalOf<Map<String, Source>> { emptyMap() }

@Composable
fun sources(): Map<String, Source> {
    val accounts by Core.accounts.collectAsStateWithLifecycle()
    val phone by PhoneFiles.slug.collectAsStateWithLifecycle()
    val podcasts by Podcasts.slug.collectAsStateWithLifecycle()
    val names = stringResource(R.string.this_phone) to stringResource(R.string.podcasts)
    return remember(accounts, phone, podcasts, names) {
        accounts.associate { account ->
            val several = accounts.count { it.kind == account.kind && it.slug != phone && it.slug != podcasts } > 1
            val own = account.slug == phone || account.slug == podcasts
            account.slug to Source(
                account,
                when (account.slug) {
                    phone -> names.first
                    podcasts -> names.second
                    // Two servers of a kind are told apart by their own names.
                    else -> if (several && account.name.isNotEmpty()) account.name else account.service
                },
                when (account.slug) {
                    phone -> R.drawable.ic_folder
                    podcasts -> R.drawable.ic_mic_vocal
                    else -> serviceIcon(account.kind)
                },
                account.kind == "subsonic" && !own, account.slug == phone, account.slug == podcasts,
            )
        }
    }
}

/** The sources the pages show: all of them, or the one the listener narrowed them down to. */
@Composable
fun shownSources(): List<Source> {
    val only by Core.only.collectAsStateWithLifecycle()
    val all = LocalSources.current
    return remember(all, only) { all[only]?.let(::listOf) ?: all.values.toList() }
}

@Composable
fun SourceGlyph(source: Source, size: Dp = 13.dp, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Glyph(source.icon, null, size = size, tint = if (source.colourful) Color.Unspecified else tint)

/** Says where something comes from, and [detail] after it. */
@Composable
fun SourceLine(slug: String, detail: String? = null, modifier: Modifier = Modifier) = Row(
    modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
) {
    val source = LocalSources.current[slug]
    if (source != null) SourceGlyph(source)
    Muted(listOf(source?.name ?: slug, detail).joined())
}

internal fun List<String?>.joined() = filterNot { it.isNullOrBlank() }.joinToString(" · ")

/** Narrows the pages down to one source and back. There is nothing to choose with a single one. */
@Composable
fun SourceChips() {
    val all = LocalSources.current.values.toList()
    val only by Core.only.collectAsStateWithLifecycle()
    if (all.size < 2) return
    LazyRow(contentPadding = PaddingValues(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(only == null, { Core.narrow(null) }, { Text(stringResource(R.string.all_sources)) }) }
        items(all, key = Source::slug) { source ->
            FilterChip(
                only == source.slug, { Core.narrow(source.slug.takeIf { it != only }) }, { Text(source.name) },
                leadingIcon = { SourceGlyph(source, 16.dp, MaterialTheme.colorScheme.onSurface) },
            )
        }
    }
}

/** Says that one source brought nothing while the others did, and asks it again on a tap. */
@Composable
fun SourceTrouble(source: Source, error: Throwable, retry: () -> Unit) {
    ItemRow(describe(error), stringResource(R.string.tap_to_retry), source = source.slug, lead = { Glyph(R.drawable.ic_circle_alert, null) }, onClick = retry)
}

/** Reads a page again by itself once the account that did not answer is back. */
@Composable
fun Again(source: Source, loader: Loader<*>) = LaunchedEffect(source.slug, source.account.away, loader) {
    if (!source.account.away && loader.error != null) loader.load()
}

val Item.provider: String
    get() = when (this) {
        is Item.Track -> track.provider
        is Item.Album -> album.provider
        is Item.Playlist -> playlist.provider
        is Item.Artist -> artist.provider
        is Item.Genre -> genre.provider
        is Item.Station -> station.provider
        is Item.Account -> account.provider
    }

val PlaylistRow.provider: String
    get() = when (this) {
        is PlaylistRow.Folder -> folder.provider
        is PlaylistRow.Playlist -> playlist.provider
    }
