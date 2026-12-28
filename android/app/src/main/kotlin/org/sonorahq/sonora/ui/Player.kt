package org.sonorahq.sonora.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.times
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Lyrics
import org.sonorahq.sonora.core.LyricsAnswer
import org.sonorahq.sonora.core.LyricsLine
import org.sonorahq.sonora.core.LyricsListener
import org.sonorahq.sonora.core.Playback
import org.sonorahq.sonora.core.Queued
import org.sonorahq.sonora.core.QueuedAs
import org.sonorahq.sonora.core.Repeat
import org.sonorahq.sonora.core.SleepTimer
import org.sonorahq.sonora.core.Status
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.model.Core
import org.sonorahq.sonora.model.Position
import org.sonorahq.sonora.model.of
import org.sonorahq.sonora.model.sounds

/** Where [from] has got to by [now], since the core reports a playing song only now and then. */
internal fun current(from: Position, status: Status?, now: Long): Long {
    val moved = if (status == Status.PLAYING) now - from.at else 0
    val at = from.ms + moved
    return if (from.durationMs > 0) at.coerceIn(0, from.durationMs) else at.coerceAtLeast(0)
}

@Composable
private fun position(every: Long): State<Long> {
    val status = Core.playback.collectAsStateWithLifecycle().value?.status
    val from by Core.position.collectAsStateWithLifecycle()
    return produceState(from.ms, from, status, every) {
        while (true) {
            value = current(from, status, SystemClock.elapsedRealtime())
            if (status != Status.PLAYING) break
            delay(every)
        }
    }
}

/** The bar above the tabs with the playing song. */
@Composable
fun MiniPlayer(playback: Playback, open: () -> Unit) {
    val track = playback.track ?: return
    val at by position(500)
    Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClickLabel = stringResource(R.string.open_player), onClick = open)) {
        val length = playback.durationMs.toLong()
        LinearProgressIndicator(
            progress = { if (length > 0) at.toFloat() / length else 0f },
            modifier = Modifier.fillMaxWidth().height(2.dp), gapSize = 0.dp, drawStopIndicator = {},
        )
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.cover, Modifier.size(42.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(track.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                SourceLine(track.provider, track.artists)
            }
            PlayPause(playback, small = true)
            GlyphButton(R.drawable.ic_skip_forward, R.string.next, enabled = playback.hasNext) { Core.tap { next() } }
        }
    }
}

@Composable
private fun PlayPause(playback: Playback, small: Boolean) {
    val sounds = playback.sounds
    val icon = if (sounds) R.drawable.ic_pause_filled else R.drawable.ic_play_filled
    val label = if (sounds) R.string.pause else R.string.play
    if (small) return GlyphButton(icon, label) { Core.tap { togglePlay() } }
    Box(contentAlignment = Alignment.Center) {
        FilledIconButton({ Core.tap { togglePlay() } }, Modifier.size(68.dp), shape = CircleShape) {
            Glyph(icon, stringResource(label), size = 28.dp)
        }
        if (playback.status == Status.LOADING) CircularProgressIndicator(Modifier.size(76.dp), strokeWidth = 2.dp)
    }
}

private enum class Side { Cover, Lyrics, Queue }

/** The player over the whole screen: the cover, the lyrics or the queue above the controls. */
@Composable
fun FullPlayer(close: () -> Unit) {
    BackHandler(onBack = close)
    val playback = Core.playback.collectAsStateWithLifecycle().value
    val track = playback?.track
    LaunchedEffect(track == null) { if (track == null) close() }
    if (playback == null || track == null) return
    val navigator = LocalNavigator.current
    var side by rememberSaveable { mutableStateOf(Side.Cover) }
    var pulled by remember { mutableFloatStateOf(0f) }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(4.dp).pointerInput(Unit) {
                detectVerticalDragGestures(onDragStart = { pulled = 0f }, onDragEnd = { if (pulled > size.height) close() }) { _, by -> pulled += by }
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphButton(R.drawable.ic_chevron_down, R.string.close_player, onClick = close)
            Text(
                playback.origin?.name?.ifEmpty { null } ?: stringResource(R.string.now_playing), Modifier.weight(1f),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
            )
            GlyphButton(R.drawable.ic_ellipsis, R.string.more) { navigator.menu = track }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // A wide window puts the two halves beside each other.
            val wide = maxWidth > maxHeight
            val top = @Composable { modifier: Modifier ->
                Box(modifier, Alignment.Center) {
                    when (side) {
                        Side.Cover -> BigCover(track)
                        Side.Lyrics -> LyricsSheet(track)
                        Side.Queue -> QueueList()
                    }
                }
            }
            val bottom = @Composable { modifier: Modifier ->
                Controls(playback, track, side, { side = if (side == it) Side.Cover else it }, modifier)
            }
            if (wide) Row(verticalAlignment = Alignment.CenterVertically) {
                top(Modifier.weight(1f).fillMaxSize())
                bottom(Modifier.weight(1f))
            } else Column {
                top(Modifier.weight(1f).fillMaxWidth())
                bottom(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun BigCover(track: Track) = BoxWithConstraints(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
    // The small cover shows until the large one is found.
    val address by produceState(track.cover, track.provider, track.id) {
        value = track.cover
        val cover = track.cover ?: return@produceState
        try {
            value = Core.sonora?.songCover(track.provider, cover, track.albumId) ?: cover
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (_: Exception) {
            // The small one stays.
        }
    }
    Artwork(address, Modifier.size(min(maxWidth, maxHeight)), MaterialTheme.shapes.large)
}

@Composable
private fun Controls(playback: Playback, track: Track, side: Side, turn: (Side) -> Unit, modifier: Modifier) =
    Column(modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
        val navigator = LocalNavigator.current
        val kept by Core.kept.collectAsStateWithLifecycle()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                val artist = track.artistRefs.firstNotNullOfOrNull { it.id }
                Muted(track.artists, if (artist == null) Modifier else Modifier.clickable { navigator.open(Screen.Artist(track.provider, artist)) })
                SourceLine(track.provider, published(track))
            }
            if (Core.account(track.provider)?.authenticated == true) {
                val liked = track.id in kept.of(track.provider).songs
                GlyphButton(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart, if (liked) R.string.unlike else R.string.like) {
                    Core.like(track, !liked)
                }
            }
        }
        Timeline(playback)
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Toggle(R.drawable.ic_shuffle, R.string.shuffle, playback.shuffle) { Core.tap { setShuffle(!playback.shuffle) } }
            GlyphButton(R.drawable.ic_skip_back, R.string.previous, size = 30.dp) { Core.tap { previous() } }
            PlayPause(playback, small = false)
            GlyphButton(R.drawable.ic_skip_forward, R.string.next, size = 30.dp, enabled = playback.hasNext) { Core.tap { next() } }
            Toggle(
                if (playback.repeat == Repeat.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                when (playback.repeat) {
                    Repeat.OFF -> R.string.repeat_off
                    Repeat.ALL -> R.string.repeat_all
                    Repeat.ONE -> R.string.repeat_one
                },
                playback.repeat != Repeat.OFF,
            ) {
                val following = when (playback.repeat) {
                    Repeat.OFF -> Repeat.ALL
                    Repeat.ALL -> Repeat.ONE
                    Repeat.ONE -> Repeat.OFF
                }
                Core.tap { setRepeat(following) }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Toggle(R.drawable.ic_mic_vocal, R.string.lyrics, side == Side.Lyrics) { turn(Side.Lyrics) }
            SleepButton(playback.sleep)
            Toggle(R.drawable.ic_list_music, R.string.queue, side == Side.Queue) { turn(Side.Queue) }
        }
    }

/** A button that is on or off, which shows by how strong it is drawn. */
@Composable
private fun Toggle(icon: Int, label: Int, on: Boolean, onClick: () -> Unit) = GlyphButton(
    icon, label, Modifier.background(if (on) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent, CircleShape),
    tint = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, onClick = onClick,
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun Timeline(playback: Playback) {
    val length = playback.durationMs.toLong()
    val at by position(250)
    val touch = remember { MutableInteractionSource() }
    val dragged by touch.collectIsDraggedAsState()
    var wanted by remember { mutableStateOf<Float?>(null) }
    val shown = wanted ?: if (length > 0) at.toFloat() / length else 0f
    Slider(
        value = shown.coerceIn(0f, 1f),
        onValueChange = { wanted = it },
        onValueChangeFinished = {
            wanted?.let { Core.seek((it * length).toLong()) }
            wanted = null
        },
        enabled = length > 0,
        interactionSource = touch,
        colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant),
        thumb = { Box(Modifier.size(if (dragged) 18.dp else 12.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) },
        track = { SliderDefaults.Track(it, Modifier.height(4.dp), thumbTrackGapSize = 0.dp, drawStopIndicator = null) },
    )
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Muted(clock((shown * length).toLong()))
        playback.quality?.let { Muted(it) }
        Muted(clock(length))
    }
}

@Composable
private fun SleepButton(sleep: SleepTimer?) = Box {
    var open by remember { mutableStateOf(false) }
    Toggle(R.drawable.ic_clock, R.string.sleep_timer, sleep != null) { open = true }
    DropdownMenu(open, { open = false }) {
        @Composable
        fun choice(text: String, action: org.sonorahq.sonora.core.Sonora.() -> Playback) = DropdownMenuItem({ Text(text) }, {
            open = false
            Core.tap(action)
        })
        if (sleep != null) {
            val left = (sleep as? SleepTimer.At)?.let { (it.millis.toLong() - System.currentTimeMillis()) / 60_000 + 1 }
            choice(if (left == null) stringResource(R.string.sleep_cancel) else stringResource(R.string.sleep_cancel_in, left)) { cancelSleep() }
        }
        for (minutes in listOf(15, 30, 45, 60)) choice(stringResource(R.string.sleep_minutes, minutes)) { sleepAfter(minutes.toUInt()) }
        choice(stringResource(R.string.sleep_end)) { sleepAtEndOfTrack() }
    }
}

@Composable
private fun QueueList() {
    val queue by Core.queue.collectAsStateWithLifecycle()
    val playback by Core.playback.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(start = Edge, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.up_next), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton({ Core.tap { setAutoplay(playback?.autoplay != true) } }) {
                    Text(stringResource(if (playback?.autoplay == true) R.string.autoplay_on else R.string.autoplay_off))
                }
                if (queue.upcoming.isNotEmpty()) TextButton({ Core.act { clearUpcoming() } }) { Text(stringResource(R.string.clear)) }
            }
        }
        if (queue.upcoming.isEmpty()) item { Muted(stringResource(R.string.queue_empty), Modifier.padding(Edge), lines = 3) }
        itemsIndexed(queue.upcoming, key = { _, song -> song.uid }) { index, song ->
            Column(Modifier.animateItem()) {
                if (index == 0 || queue.upcoming[index - 1].reason != song.reason) Muted(
                    when (song.reason) {
                        QueuedAs.ASKED -> stringResource(R.string.queued_asked)
                        QueuedAs.CONTEXT -> queue.source?.name?.ifEmpty { null }?.let { stringResource(R.string.queued_from, it) }
                            ?: stringResource(R.string.queued_context)
                        QueuedAs.SIMILAR -> stringResource(R.string.queued_similar)
                    },
                    Modifier.padding(horizontal = Edge, vertical = 8.dp),
                )
                QueueRow(song, index, queue.upcoming.lastIndex)
            }
        }
    }
}

@Composable
private fun QueueRow(song: Queued, index: Int, last: Int) {
    var menu by remember { mutableStateOf(false) }
    ItemRow(
        song.track.name, song.track.artists, source = song.track.provider, lead = { Artwork(song.track.cover, Modifier.size(42.dp)) },
        onLongClick = { menu = true }, onClick = { Core.tap { jump(song.uid) } },
    ) {
        Box {
            GlyphButton(R.drawable.ic_ellipsis, R.string.more) { menu = true }
            DropdownMenu(menu, { menu = false }) {
                @Composable
                fun choice(text: Int, action: org.sonorahq.sonora.core.Sonora.() -> Unit) = DropdownMenuItem({ Text(stringResource(text)) }, {
                    menu = false
                    Core.act { action() }
                })
                // A gap is counted before the song leaves its place, so one down lies two gaps on.
                if (index > 0) choice(R.string.move_first) { moveUpcoming(index.toUInt(), 0u) }
                if (index > 0) choice(R.string.move_up) { moveUpcoming(index.toUInt(), (index - 1).toUInt()) }
                if (index < last) choice(R.string.move_down) { moveUpcoming(index.toUInt(), (index + 2).toUInt()) }
                choice(R.string.remove) { removeQueued(song.uid) }
            }
        }
    }
}

/** The line that is sung at [at], or -1 before the first. */
internal fun sung(lines: List<LyricsLine>, at: Long): Int = lines.indexOfLast { it.startMs.toLong() <= at }

@Composable
private fun LyricsSheet(track: Track) {
    val answer by produceState<Result<LyricsAnswer>?>(null, track.provider, track.id) {
        value = null
        val early = object : LyricsListener {
            override fun early(answer: LyricsAnswer) {
                value = Result.success(answer)
            }
        }
        try {
            Core.sonora?.lyrics(track.provider, track.id, early)?.let { value = Result.success(it) }
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (error: Exception) {
            // Lyrics that came early stay when the better ones do not.
            if (value == null) value = Result.failure(error)
        }
    }
    val found = answer
    val error = found?.exceptionOrNull()
    when {
        found == null -> Waiting()
        error != null -> Empty(describe(error), R.drawable.ic_circle_alert)
        else -> when (val sheet = found.getOrThrow()) {
            is LyricsAnswer.Found -> LyricsLines(sheet.lyrics)
            LyricsAnswer.Instrumental -> Empty(stringResource(R.string.instrumental))
            LyricsAnswer.Missing -> Empty(stringResource(R.string.no_lyrics), R.drawable.ic_mic_vocal)
        }
    }
}

@Composable
private fun LyricsLines(lyrics: Lyrics) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val prefer = remember(lyrics) { Core.sonora?.lyricsPreferences() }
    val size = (prefer?.scale?.toInt() ?: 100) / 100f * MaterialTheme.typography.headlineSmall.fontSize
    val list = rememberLazyListState()
    val at by position(60)
    // Only a line that moved on draws the sheet again, not every step of the clock.
    val active by remember(lyrics) { derivedStateOf { if (lyrics.synced) sung(lyrics.lines, at) else -1 } }
    val touched = list.interactionSource.collectIsDraggedAsState().value
    val lead = maxHeight / 3
    LaunchedEffect(active, touched) {
        // A sheet the listener moved comes back to the sung line a little later.
        if (touched || active < 0) return@LaunchedEffect
        if (list.lastScrolledBackward || list.lastScrolledForward) delay(200)
        list.animateScrollToItem(active)
    }
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 24.dp, end = 24.dp, top = lead, bottom = 2 * lead)) {
        itemsIndexed(lyrics.lines) { index, line ->
            val lit = !lyrics.synced || index == active
            val on = MaterialTheme.colorScheme.onBackground
            val dim = on.copy(alpha = if (index < active) 0.3f else 0.45f)
            val align = if (line.counter) TextAlign.End else TextAlign.Start
            Column(
                Modifier.fillMaxWidth()
                    .then(if (lyrics.synced) Modifier.clickable { Core.seek(line.startMs.toLong()) } else Modifier)
                    .padding(vertical = if (lyrics.synced) 10.dp else 3.dp),
            ) {
                val text = when {
                    lit && prefer?.karaoke == true && lyrics.synced && line.words.isNotEmpty() -> buildAnnotatedString {
                        for (word in line.words) withStyle(SpanStyle(if (word.startMs.toLong() <= at) on else dim)) { append(word.text) }
                    }
                    else -> buildAnnotatedString { append(line.text.ifBlank { "♪" }) }
                }
                Text(
                    text, Modifier.fillMaxWidth(), color = if (lit) on else dim, fontSize = size, lineHeight = size * 1.25f,
                    fontWeight = FontWeight.Bold, textAlign = align,
                )
                if (prefer?.romanized == true) line.under?.let { Text(it.text, Modifier.fillMaxWidth(), if (lit) on else dim, textAlign = align) }
                for (voice in line.backing) Text(voice.text, Modifier.fillMaxWidth(), if (lit) on.copy(alpha = 0.7f) else dim, textAlign = align)
            }
        }
        item { Muted(stringResource(R.string.lyrics_from, lyrics.source), Modifier.padding(top = 24.dp)) }
    }
}
