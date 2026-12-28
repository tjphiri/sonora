package org.sonorahq.sonora.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.R
import org.sonorahq.sonora.files.Folder
import org.sonorahq.sonora.files.Folders
import org.sonorahq.sonora.files.PRIMARY
import org.sonorahq.sonora.files.PhoneFiles
import org.sonorahq.sonora.files.Song
import org.sonorahq.sonora.model.Core

/** What the page shows: every audio file, and which folders of them are used. */
private class Held(val songs: List<Song>, val folders: Folders)

/** The folders of the phone with audio in them. A switch uses one with all that is inside, a tap looks into it. */
@Composable
fun FoldersPage(screen: Screen.Folders) = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val changes by Core.libraryChanges.collectAsStateWithLifecycle()
    var held by remember { mutableStateOf<Held?>(null) }
    suspend fun read() {
        held = withContext(Dispatchers.IO) { Held(PhoneFiles.files(), PhoneFiles.folders()) }
    }
    LaunchedEffect(changes) { read() }
    fun choose(change: (Folders) -> Folders) = scope.launch {
        withContext(Dispatchers.IO) { PhoneFiles.choose(change) }
        read()
    }

    Bar(screen.name ?: stringResource(R.string.phone_folders))
    val now = held ?: return@Column Waiting()
    val roots = now.folders.inside(null, now.songs)
    // A phone without a card has one storage, whose folders say more than its name.
    val parent = screen.path ?: roots.singleOrNull()?.path?.takeIf { root -> now.songs.none { it.folder == root } }
    val inside = now.folders.inside(parent, now.songs)
    if (inside.isEmpty()) return@Column Empty(stringResource(R.string.no_folders), R.drawable.ic_folder)
    LazyColumn(Modifier.fillMaxSize()) {
        if (screen.path == null) item {
            SwitchRow(R.string.new_folders, R.string.new_folders_hint, now.folders.fresh) { on -> choose { it.withFresh(on, now.songs) } }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
        }
        items(inside, key = Folder::path) { folder ->
            val name = when {
                '/' in folder.path -> folder.name
                folder.path == PRIMARY -> stringResource(R.string.phone_storage)
                else -> stringResource(R.string.sd_card)
            }
            val turn = { on: Boolean -> choose { it.with(folder.path, on) }; Unit }
            ItemRow(
                name, stringResource(R.string.folder_used, folder.used, pluralStringResource(R.plurals.songs, folder.songs, folder.songs)),
                lead = { Glyph(R.drawable.ic_folder, null, size = 28.dp) },
                onClick = { if (folder.opens) navigator.open(Screen.Folders(folder.path, name)) else turn(folder.used == 0) },
            ) {
                if (folder.opens) Glyph(R.drawable.ic_chevron_right, stringResource(R.string.folder_open, name), Modifier.padding(end = 12.dp), 18.dp)
                Switch(folder.used > 0, turn, Modifier.padding(end = 12.dp).semantics { contentDescription = name })
            }
        }
    }
}
