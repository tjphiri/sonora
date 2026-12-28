package org.sonorahq.sonora

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.core.CoreException
import org.sonorahq.sonora.core.LinkAnswer
import org.sonorahq.sonora.core.PlayerNotice
import org.sonorahq.sonora.core.PlaylistException
import org.sonorahq.sonora.core.Problem
import org.sonorahq.sonora.model.Core
import org.sonorahq.sonora.model.Message
import org.sonorahq.sonora.playback.PlaybackService
import org.sonorahq.sonora.ui.AlbumPage
import org.sonorahq.sonora.ui.ArtistPage
import org.sonorahq.sonora.ui.BrowsePageView
import org.sonorahq.sonora.ui.Empty
import org.sonorahq.sonora.ui.FoldersPage
import org.sonorahq.sonora.ui.EqualizerPage
import org.sonorahq.sonora.ui.FolderPage
import org.sonorahq.sonora.ui.FullPlayer
import org.sonorahq.sonora.ui.Glyph
import org.sonorahq.sonora.ui.HistoryPage
import org.sonorahq.sonora.ui.HomePage
import org.sonorahq.sonora.ui.LibraryPage
import org.sonorahq.sonora.ui.LicencesPage
import org.sonorahq.sonora.ui.LocalEntry
import org.sonorahq.sonora.ui.LocalNavigator
import org.sonorahq.sonora.ui.LocalSources
import org.sonorahq.sonora.ui.LyricsSettingsPage
import org.sonorahq.sonora.ui.MiniPlayer
import org.sonorahq.sonora.ui.Navigator
import org.sonorahq.sonora.ui.PlaylistPage
import org.sonorahq.sonora.ui.PlaylistPicker
import org.sonorahq.sonora.ui.Screen
import org.sonorahq.sonora.ui.SearchPage
import org.sonorahq.sonora.ui.ServicesPage
import org.sonorahq.sonora.ui.SettingsPage
import org.sonorahq.sonora.ui.SonoraTheme
import org.sonorahq.sonora.ui.Tab
import org.sonorahq.sonora.ui.TrackMenu
import org.sonorahq.sonora.ui.Waiting
import org.sonorahq.sonora.ui.sources
import org.sonorahq.sonora.web.Minter

class MainActivity : ComponentActivity() {
    private val navigator by viewModels<Navigator>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) take(intent)
        setContent {
            SonoraTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App(navigator) }
            }
        }
    }

    /** The activity lives through a change of theme, so the icons of the system bars have to follow. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    override fun onStart() {
        super.onStart()
        Core.foreground()
    }

    /** Opens a link that another app shared. */
    private fun take(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val link = Regex("""https?://\S+""").find(text)?.value ?: text
        navigator.link = link
    }
}

private val following = AtomicBoolean()

@Composable
private fun App(navigator: Navigator) {
    val ready by Core.ready.collectAsStateWithLifecycle()
    val failed by Core.failed.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    LaunchedEffect(ready) {
        val sonora = Core.sonora
        if (!ready || sonora == null || !following.compareAndSet(false, true)) return@LaunchedEffect
        PlaybackService.follow(context)
        Minter(context).follow(sonora)
    }
    when {
        failed != null -> Empty(stringResource(R.string.core_failed), R.drawable.ic_circle_alert)
        !ready -> Waiting()
        else -> CompositionLocalProvider(LocalNavigator provides navigator, LocalSources provides sources()) { Shell(navigator) }
    }
}

@Composable
private fun Shell(navigator: Navigator) {
    val sources = LocalSources.current
    val playback by Core.playback.collectAsStateWithLifecycle()
    val pages = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    // Before the pages are drawn, so none reads from an account that is gone.
    remember(sources.keys) { sources.keys.also(navigator::follow) }
    Messages(snackbar)

    navigator.link?.let { link ->
        LaunchedEffect(link) {
            navigator.link = null
            Core.act {
                when (val answer = openLink(link)) {
                    is LinkAnswer.Item -> withContext(Dispatchers.Main) { navigator.open(answer.item) }
                    is LinkAnswer.SignIn -> Core.say(Message.Text(R.string.link_needs, answer.service))
                    LinkAnswer.Nowhere -> Core.say(Message.Text(R.string.link_nowhere))
                    LinkAnswer.Bare -> Unit
                }
            }
        }
    }

    BackHandler(navigator.canGoBack) { navigator.back() }
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            // What the player covers is not there for a screen reader either.
            modifier = if (navigator.playerOpen) Modifier.clearAndSetSemantics {} else Modifier,
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                Column {
                    playback?.let { MiniPlayer(it) { navigator.playerOpen = true } }
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                        for (tab in Tab.entries) NavigationBarItem(
                            navigator.tab == tab, { navigator.select(tab) },
                            icon = { Glyph(tab.icon, null) }, label = { Text(stringResource(tab.title)) },
                        )
                    }
                }
            },
        ) { inner ->
            Box(Modifier.fillMaxSize().padding(inner)) {
                val entry = navigator.current
                pages.SaveableStateProvider(entry.key) {
                    CompositionLocalProvider(LocalEntry provides entry) { Page(entry.screen) }
                }
            }
        }
        AnimatedVisibility(navigator.playerOpen, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            // A surface keeps taps from reaching the page below.
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                FullPlayer { navigator.playerOpen = false }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).padding(top = 48.dp))
    }
    navigator.menu?.let { TrackMenu(it) { navigator.menu = null } }
    navigator.adding?.let { PlaylistPicker(it) { navigator.adding = null } }
}

@Composable
private fun Page(screen: Screen) = when (screen) {
    is Screen.Root -> when (screen.tab) {
        Tab.Home -> HomePage()
        Tab.Search -> SearchPage()
        Tab.Library -> LibraryPage()
    }
    is Screen.Album -> AlbumPage(screen)
    is Screen.Artist -> ArtistPage(screen)
    is Screen.Playlist -> PlaylistPage(screen)
    is Screen.Folder -> FolderPage(screen)
    is Screen.Browse -> BrowsePageView(screen)
    is Screen.History -> HistoryPage(screen)
    Screen.Settings -> SettingsPage()
    Screen.Services -> ServicesPage()
    is Screen.Folders -> FoldersPage(screen)
    Screen.Equalizer -> EqualizerPage()
    Screen.LyricsSettings -> LyricsSettingsPage()
    Screen.Licences -> LicencesPage()
}

/** Shows what the core has to say, with a way to take a removal from the queue back. */
@Composable
private fun Messages(host: SnackbarHostState) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        Core.messages.collect { message ->
            val undo = ((message as? Message.Notice)?.notice).let {
                (it as? PlayerNotice.QueueRemoved)?.undo ?: (it as? PlayerNotice.QueueCleared)?.undo
            }
            host.currentSnackbarData?.dismiss()
            val answer = host.showSnackbar(
                message.text(context), undo?.let { context.getString(R.string.undo) }, duration = SnackbarDuration.Short,
            )
            if (undo != null) when (answer) {
                SnackbarResult.ActionPerformed -> Core.act { undoQueue(undo) }
                SnackbarResult.Dismissed -> Core.act { settleQueue(undo) }
            }
        }
    }
}

private fun Message.text(context: android.content.Context): String = when (this) {
    is Message.Text -> if (argument == null) context.getString(text) else context.getString(text, argument)
    is Message.Unpaid -> context.getString(if (others) R.string.unpaid_others else R.string.unpaid, service)
    is Message.Lapsed -> context.getString(R.string.account_lapsed, service)
    is Message.Failure -> context.getString(
        when (error) {
            is CoreException.NotSignedIn -> R.string.error_signed_out
            is CoreException.Offline, is PlaylistException.Offline -> R.string.error_offline
            is CoreException.Busy -> R.string.error_busy
            is CoreException.Blocked -> R.string.error_blocked
            else -> R.string.error_failed
        },
    )
    is Message.Notice -> when (val said = notice) {
        PlayerNotice.SleepEnded -> context.getString(R.string.sleep_ended)
        is PlayerNotice.QueueRemoved -> context.resources.getQuantityString(R.plurals.removed, said.count.toInt(), said.count.toInt(), said.name)
        is PlayerNotice.QueueCleared -> context.getString(R.string.queue_cleared)
        is PlayerNotice.KeyRefused -> context.getString(R.string.key_refused, said.service)
    }
    is Message.Trouble -> when (val trouble = problem) {
        Problem.Unavailable -> context.getString(R.string.problem_unavailable)
        Problem.TimedOut -> context.getString(R.string.problem_timed_out)
        Problem.Throttled -> context.getString(R.string.error_busy)
        Problem.Refused, Problem.Gated -> context.getString(R.string.problem_refused)
        Problem.Denied -> context.getString(R.string.problem_denied)
        Problem.Blocked -> context.getString(R.string.error_blocked)
        Problem.Offline -> context.getString(R.string.error_offline)
        is Problem.DeviceLost -> context.getString(R.string.problem_device, trouble.device)
        is Problem.Unsubscribed -> context.getString(R.string.sign_in_subscription)
        is Problem.Stopped -> context.getString(R.string.problem_stopped)
        is Problem.NoRadio -> context.getString(R.string.problem_no_radio, trouble.name)
        is Problem.Failed -> context.getString(R.string.problem_failed)
    }
}
