package org.sonorahq.sonora.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Arrangement
import org.sonorahq.sonora.core.DownloadState
import org.sonorahq.sonora.core.ItemKind
import org.sonorahq.sonora.core.Playlist
import org.sonorahq.sonora.core.PlaylistRow
import org.sonorahq.sonora.core.QueuePlace
import org.sonorahq.sonora.core.Sieve
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.model.Core
import org.sonorahq.sonora.model.Message
import org.sonorahq.sonora.model.of

@Composable
private fun Choice(icon: Int, text: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Glyph(icon, null)
    Text(text, Modifier.padding(start = 20.dp))
}

/** Everything that can be done with one song. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackMenu(track: Track, close: () -> Unit) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val sonora = Core.sonora ?: return
    val kept by Core.kept.collectAsStateWithLifecycle()
    val source = LocalSources.current[track.provider]
    val abilities = remember(track) { sonora.abilities(track.provider) }
    val signedIn = Core.account(track.provider)?.authenticated == true
    fun act(work: () -> Unit) {
        close()
        work()
    }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            ItemRow(track.name, listOf(published(track), track.artists).joined(), source = track.provider, lead = { Artwork(track.cover, Modifier.size(52.dp)) }, onClick = close)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            if (track.playable && track.id.isNotEmpty()) {
                Choice(R.drawable.ic_list_start, stringResource(R.string.play_next)) { act { queue(track, QueuePlace.NEXT) } }
                Choice(R.drawable.ic_list_end, stringResource(R.string.add_to_queue)) { act { queue(track, QueuePlace.END) } }
                if (abilities.radio && source?.podcasts != true) Choice(R.drawable.ic_radio, stringResource(R.string.start_radio)) {
                    act { Core.tap { startRadio(track.provider, track.id) } }
                }
            }
            if (signedIn) {
                val liked = track.id in kept.of(track.provider).songs
                Choice(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart, stringResource(if (liked) R.string.unlike else R.string.like)) {
                    act { Core.like(track, !liked) }
                }
            }
            if (abilities.playlists) Choice(R.drawable.ic_list_plus, stringResource(R.string.add_to_playlist)) { act { navigator.adding = listOf(track) } }
            if (sonora.offersDownloads(track.provider) && source?.phone != true && track.playable) when (sonora.trackDownload(track.provider, track.id)) {
                null, DownloadState.FAILED -> Choice(R.drawable.ic_download, stringResource(R.string.download)) {
                    act { Core.act { downloadTracks(track.provider, listOf(track.id)) } }
                }
                DownloadState.DONE -> Choice(R.drawable.ic_trash_2, stringResource(R.string.remove_download)) {
                    act { Core.act { removeDownloadedTracks(track.provider, listOf(track.id)) } }
                }
                else -> Choice(R.drawable.ic_x, stringResource(R.string.cancel_download)) {
                    act { Core.act { removeDownloadedTracks(track.provider, listOf(track.id)) } }
                }
            }
            track.albumId?.let { Choice(R.drawable.ic_disc_3, stringResource(if (source?.podcasts == true) R.string.go_to_podcast else R.string.go_to_album)) { navigator.open(Screen.Album(track.provider, it)) } }
            // The maker of a podcast is on its page, and an episode names the podcast itself.
            if (source?.podcasts != true) for (artist in track.artistRefs) artist.id?.let {
                Choice(R.drawable.ic_user_round, artist.name) { navigator.open(Screen.Artist(track.provider, it)) }
            }
            val ways = remember(track) { sonora.shareWays(track.provider, ItemKind.TRACK, track.id) }
            if (ways.page != null || ways.onRequest) Choice(R.drawable.ic_link, stringResource(R.string.share)) {
                act { Core.act { context.share(ways.page ?: shareLink(track.provider, ItemKind.TRACK, track.id, false)) } }
            }
        }
    }
}

private fun queue(track: Track, place: QueuePlace) = Core.act {
    val answer = queueTracks(track.provider, listOf(track.id), place)
    if (!answer.started && answer.count > 0u) Core.say(Message.Text(R.string.queued, track.name))
}

private fun Context.share(link: String) = startActivity(
    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), null)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)

/** The playlists of the library that take songs, the ones in folders too. */
private suspend fun Sonora.editable(provider: String): List<Playlist> {
    suspend fun flat(rows: List<PlaylistRow>): List<Playlist> = rows.flatMap {
        when (it) {
            is PlaylistRow.Playlist -> listOf(it.playlist)
            is PlaylistRow.Folder -> flat(folderPlaylists(provider, it.folder.id).orEmpty())
        }
    }
    val plain = Arrangement(null, Sieve(null, null, null, false, false, false), 0uL)
    return flat(libraryPlaylists(provider, plain).rows).filter { it.rights.songs }
}

/** Asks which playlist songs go into, or makes a new one of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistPicker(tracks: List<Track>, close: () -> Unit) {
    val provider = tracks.firstOrNull()?.provider ?: return close()
    val ids = tracks.map(Track::id)
    var naming by remember { mutableStateOf(false) }
    val lists by produceState<Result<List<Playlist>>?>(null, provider) {
        value = try {
            Result.success(Core.sonora?.editable(provider).orEmpty())
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
    if (naming) return NewPlaylist(close) { name ->
        close()
        Core.act {
            createPlaylist(provider, name, ids)
            Core.say(Message.Text(R.string.added_to, name))
        }
    }
    ModalBottomSheet(close) {
        // A playlist belongs to one service, so only its own songs go into it.
        Heading(stringResource(R.string.add_to_playlist), source = provider)
        LazyColumn {
            item { Choice(R.drawable.ic_plus, stringResource(R.string.new_playlist)) { naming = true } }
            val found = lists
            when {
                found == null -> item { Waiting() }
                found.isFailure -> item { Empty(describe(found.exceptionOrNull()!!), R.drawable.ic_circle_alert) }
                else -> items(found.getOrThrow()) { list ->
                    ItemRow(list.name, list.owner, source = provider, lead = { Artwork(list.cover, Modifier.size(46.dp), empty = R.drawable.ic_list_music) }, onClick = {
                        close()
                        Core.act {
                            val missing = ids - playlistHolds(provider, list.id, ids).toSet()
                            if (missing.isEmpty()) return@act Core.say(Message.Text(R.string.already_in, list.name))
                            addToPlaylist(provider, list.id, missing)
                            Core.say(Message.Text(R.string.added_to, list.name))
                        }
                    })
                }
            }
        }
    }
}

@Composable
private fun NewPlaylist(close: () -> Unit, make: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        close,
        confirmButton = { TextButton({ make(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.create)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.new_playlist)) },
        text = { OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true) },
    )
}
