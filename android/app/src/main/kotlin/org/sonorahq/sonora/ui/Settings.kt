package org.sonorahq.sonora.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.sonorahq.sonora.BuildConfig
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.DownloadUsage
import org.sonorahq.sonora.core.EqualizerPreset
import org.sonorahq.sonora.core.EqualizerSound
import org.sonorahq.sonora.core.Preferences
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.StreamAsk
import org.sonorahq.sonora.core.StreamLevel
import org.sonorahq.sonora.core.StreamNetwork
import org.sonorahq.sonora.model.Core

/** The settings as the core has them, read again after every change made through [change]. */
private class Dials(private val sonora: Sonora) {
    var now by mutableStateOf(sonora.preferences())
        private set

    fun change(work: Sonora.() -> Unit) {
        sonora.work()
        now = sonora.preferences()
    }
}

@Composable
private fun dials(): Dials? {
    val sonora = Core.sonora ?: return null
    val accounts by Core.accounts.collectAsStateWithLifecycle()
    // What depends on the service is there once its account is back.
    return remember(accounts) { Dials(sonora) }
}

@Composable
internal fun SwitchRow(title: Int, detail: Int?, on: Boolean, change: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change).heightIn(min = 56.dp).padding(horizontal = Edge, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(stringResource(title))
        if (detail != null) Muted(stringResource(detail), lines = 3)
    }
    Switch(on, null)
}

@Composable
private fun LinkRow(title: String, detail: String? = null, onClick: () -> Unit) =
    ItemRow(title, detail, onClick = onClick) { Glyph(R.drawable.ic_chevron_right, null, Modifier.padding(end = 12.dp), 18.dp) }

@Composable
fun SettingsPage() = Column(Modifier.fillMaxSize()) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val dials = dials() ?: return@Column
    val preferences = dials.now
    Bar(stringResource(R.string.settings))
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        AccountRows()
        PlaybackRows(preferences, dials::change)
        if (preferences.equalizer != null) LinkRow(
            stringResource(R.string.equalizer), stringResource(if (preferences.equalizer?.on == true) R.string.on else R.string.off),
        ) { navigator.open(Screen.Equalizer) }
        LinkRow(stringResource(R.string.lyrics), stringResource(if (preferences.lyrics.on) R.string.on else R.string.off)) { navigator.open(Screen.LyricsSettings) }
        DownloadRows()
        Heading(stringResource(R.string.about))
        ItemRow(stringResource(R.string.version, BuildConfig.VERSION_NAME), stringResource(R.string.unofficial), onClick = {
            context.browse("https://github.com/sonorahq/sonora")
        })
        LinkRow(stringResource(R.string.licences)) { navigator.open(Screen.Licences) }
    }
}

@Composable
private fun AccountRows() {
    val navigator = LocalNavigator.current
    Heading(stringResource(R.string.accounts))
    for (source in LocalSources.current.values) {
        val account = source.account
        var menu by remember { mutableStateOf(false) }
        val own = source.phone || source.podcasts
        ItemRow(
            if (own) source.name else account.service,
            when {
                account.opening -> stringResource(R.string.connecting)
                account.away -> stringResource(R.string.account_away)
                !account.authenticated -> stringResource(R.string.guest)
                source.phone -> stringResource(R.string.phone_files)
                source.podcasts -> stringResource(R.string.podcasts_from_feeds)
                else -> account.name
            },
            lead = { SourceGlyph(source, 26.dp, MaterialTheme.colorScheme.onSurface) },
            onClick = {
                Core.narrow(account.slug)
                navigator.select(Tab.Library)
            },
        ) {
            Box {
                GlyphButton(R.drawable.ic_ellipsis, R.string.more) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    if (source.phone) DropdownMenuItem({ Text(stringResource(R.string.choose_folders)) }, {
                        menu = false
                        navigator.open(Screen.Folders(null, null))
                    }, leadingIcon = { Glyph(R.drawable.ic_folder, null, size = 18.dp) })
                    DropdownMenuItem({ Text(stringResource(if (own) R.string.remove else R.string.sign_out)) }, {
                        menu = false
                        Core.signOut(account.slug)
                    }, leadingIcon = { Glyph(R.drawable.ic_log_out, null, size = 18.dp) })
                }
            }
        }
    }
    LinkRow(stringResource(R.string.add_account)) { navigator.open(Screen.Services) }
    if (LocalSources.current.values.any { it.phone }) LinkRow(
        stringResource(R.string.phone_folders), stringResource(R.string.phone_folders_hint),
    ) { navigator.open(Screen.Folders(null, null)) }
}

@Composable
private fun PlaybackRows(now: Preferences, change: (Sonora.() -> Unit) -> Unit) {
    Heading(stringResource(R.string.playback))
    now.stream?.let { stream ->
        if (stream.offers.size > 1) for ((network, ask) in listOf(StreamNetwork.WIFI to stream.wifi, StreamNetwork.MOBILE to stream.mobile)) {
            var open by remember { mutableStateOf(false) }
            Box {
                ItemRow(
                    stringResource(if (network == StreamNetwork.WIFI) R.string.quality_wifi else R.string.quality_mobile),
                    stringResource(ask.level.title), onClick = { open = true },
                )
                DropdownMenu(open, { open = false }) {
                    for (offer in stream.offers) DropdownMenuItem(
                        {
                            Column {
                                Text(stringResource(offer.level.title))
                                Muted(offer.encoding)
                            }
                        },
                        {
                            open = false
                            change { setStream(stream.kind, network, StreamAsk(offer.level, ask.format, ask.bitrate)) }
                        },
                        trailingIcon = { if (offer.level == ask.level) Glyph(R.drawable.ic_check, null, size = 16.dp) },
                    )
                }
            }
        }
    }
    now.gapless?.let { on -> SwitchRow(R.string.gapless, null, on) { change { setGapless(it) } } }
    now.normalisation?.let { on -> SwitchRow(R.string.normalisation, R.string.normalisation_hint, on) { change { setNormalisation(it) } } }
    now.sponsorblock?.let { on -> SwitchRow(R.string.sponsorblock, R.string.sponsorblock_hint, on) { change { setSponsorblock(it) } } }
    now.blockAi?.let { on -> SwitchRow(R.string.block_ai, null, on) { change { setBlockAi(it) } } }
}

private val StreamLevel.title: Int
    get() = when (this) {
        StreamLevel.HI_RES -> R.string.level_hi_res
        StreamLevel.LOSSLESS -> R.string.level_lossless
        StreamLevel.HIGH -> R.string.level_high
        StreamLevel.NORMAL -> R.string.level_normal
        StreamLevel.LOW -> R.string.level_low
    }

@Composable
private fun DownloadRows() {
    val sonora = Core.sonora ?: return
    val context = LocalContext.current
    var settings by remember { mutableStateOf(sonora.downloadSettings()) }
    var counted by remember { mutableIntStateOf(0) }
    val usage by produceState<DownloadUsage?>(null, counted) { value = withContext(Dispatchers.IO) { sonora.downloadUsage() } }
    Heading(stringResource(R.string.downloads))
    SwitchRow(R.string.wifi_only, null, settings.wifiOnly) {
        settings = settings.copy(wifiOnly = it)
        sonora.setDownloadSettings(settings)
    }
    SwitchRow(R.string.keep_played, R.string.keep_played_hint, settings.keepsPlayed) {
        settings = settings.copy(keepsPlayed = it)
        sonora.setDownloadSettings(settings)
        counted++
    }
    usage?.let {
        fun size(bytes: ULong) = Formatter.formatShortFileSize(context, bytes.toLong())
        ItemRow(stringResource(R.string.clear_played), stringResource(R.string.space_played, size(it.played)), enabled = it.played > 0uL, onClick = {
            Core.act { clearPlayed() }.invokeOnCompletion { counted++ }
        })
        ItemRow(stringResource(R.string.downloads), stringResource(R.string.space_downloads, size(it.downloads)), enabled = false, onClick = {})
    }
}

@Composable
fun EqualizerPage() = Column(Modifier.fillMaxSize()) {
    Bar(stringResource(R.string.equalizer))
    val dials = dials() ?: return@Column
    val sound = dials.now.equalizer ?: return@Column Empty(stringResource(R.string.no_equalizer))
    val reach = remember { Core.sonora?.toneReach() ?: 12.0 }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        SwitchRow(R.string.equalizer, null, sound.on) { dials.change { setEqualizer(it) } }
        SwitchRow(R.string.limiter, R.string.limiter_hint, sound.limiter) { dials.change { setLimiter(it) } }
        Heading(stringResource(R.string.presets))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Edge), Arrangement.spacedBy(8.dp)) {
            if (sound.drawn) FilterChip(sound.preset == null, { dials.change { playDrawnCurve() } }, { Text(stringResource(R.string.preset_own)) })
            for (preset in EqualizerPreset.entries) FilterChip(sound.preset == preset, { dials.change { playPreset(preset) } }, { Text(stringResource(preset.title)) })
        }
        Heading(stringResource(R.string.tone))
        Gain(stringResource(R.string.bass), sound.bass, reach) { gain, settled -> dials.change { setTone(gain, sound.treble, settled) } }
        Gain(stringResource(R.string.treble), sound.treble, reach) { gain, settled -> dials.change { setTone(sound.bass, gain, settled) } }
        Heading(stringResource(R.string.bands))
        Bands(sound, reach, dials::change)
    }
}

@Composable
private fun Bands(sound: EqualizerSound, reach: Double, change: (Sonora.() -> Unit) -> Unit) {
    sound.gains.forEachIndexed { band, gain ->
        // A band is an octave wide and the first is centred on 31.25 Hz.
        val hertz = 31.25 * (1 shl band)
        val label = if (hertz < 1000) "%.0f Hz".format(hertz) else "%.0f kHz".format(hertz / 1000)
        Gain(label, gain, reach) { value, settled ->
            change { drawCurve(sound.gains.toMutableList().also { it[band] = value }, settled) }
        }
    }
}

@Composable
private fun Gain(label: String, gain: Double, reach: Double, change: (Double, Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = Edge), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(64.dp), style = MaterialTheme.typography.bodyMedium)
        Slider(
            gain.toFloat(), { change(it.toDouble(), false) }, Modifier.weight(1f).semantics { contentDescription = label },
            valueRange = -reach.toFloat()..reach.toFloat(), onValueChangeFinished = { change(gain, true) },
        )
        Muted("%+.1f dB".format(gain), Modifier.width(72.dp).padding(start = 8.dp))
    }

private val EqualizerPreset.title: Int
    get() = when (this) {
        EqualizerPreset.FLAT -> R.string.preset_flat
        EqualizerPreset.BASS_BOOST -> R.string.preset_bass_boost
        EqualizerPreset.BASS_REDUCER -> R.string.preset_bass_reducer
        EqualizerPreset.TREBLE_BOOST -> R.string.preset_treble_boost
        EqualizerPreset.VOCAL -> R.string.preset_vocal
        EqualizerPreset.ROCK -> R.string.preset_rock
        EqualizerPreset.POP -> R.string.preset_pop
        EqualizerPreset.JAZZ -> R.string.preset_jazz
        EqualizerPreset.CLASSICAL -> R.string.preset_classical
        EqualizerPreset.ELECTRONIC -> R.string.preset_electronic
        EqualizerPreset.ACOUSTIC -> R.string.preset_acoustic
        EqualizerPreset.LOUDNESS -> R.string.preset_loudness
    }

@Composable
fun LyricsSettingsPage() = Column(Modifier.fillMaxSize()) {
    Bar(stringResource(R.string.lyrics))
    val dials = dials() ?: return@Column
    val now = dials.now.lyrics
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        SwitchRow(R.string.lyrics_show, null, now.on) { dials.change { setLyrics(it) } }
        SwitchRow(R.string.karaoke, R.string.karaoke_hint, now.karaoke) { dials.change { setKaraoke(it) } }
        SwitchRow(R.string.romanized, null, now.romanized) { dials.change { setRomanizedLyrics(it) } }
        Row(Modifier.fillMaxWidth().padding(start = Edge, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.text_size, now.scale.toInt()), Modifier.weight(1f))
            GlyphButton(R.drawable.ic_chevron_down, R.string.smaller, enabled = now.smaller) { dials.change { stepLyricsScale(false) } }
            GlyphButton(R.drawable.ic_plus, R.string.larger, enabled = now.larger) { dials.change { stepLyricsScale(true) } }
        }
        Heading(stringResource(R.string.sources))
        for (source in now.sources) Row(
            Modifier.fillMaxWidth().toggleable(source.on, role = Role.Switch) { dials.change { setLyricsSource(source.name, it) } }
                .padding(horizontal = Edge, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(source.title, Modifier.weight(1f))
            Switch(source.on, null)
        }
    }
}

@Composable
fun LicencesPage() = Column(Modifier.fillMaxSize()) {
    val context = LocalContext.current
    Bar(stringResource(R.string.licences))
    val crates by produceState(emptyList<Pair<String, String>>()) {
        value = withContext(Dispatchers.IO) {
            val list = JSONObject(context.assets.open("crates.json").bufferedReader().use { it.readText() }).getJSONArray("crates")
            List(list.length()) { list.getJSONObject(it).run { "${getString("name")} ${getString("version")}" to optString("licence") } }
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { Muted(stringResource(R.string.licence_text), Modifier.padding(Edge), lines = 20) }
        item {
            Text(
                stringResource(R.string.licence_open), Modifier.clickable { context.browse("https://www.gnu.org/licenses/gpl-3.0.html") }.padding(Edge),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        items(crates) { (name, licence) ->
            Column(Modifier.padding(horizontal = Edge, vertical = 6.dp)) {
                Text(name)
                Muted(licence)
            }
        }
    }
}
