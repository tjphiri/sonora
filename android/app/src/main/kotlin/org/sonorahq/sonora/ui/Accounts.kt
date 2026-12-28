package org.sonorahq.sonora.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.MainActivity
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Account
import org.sonorahq.sonora.core.CoreException
import org.sonorahq.sonora.core.Service
import org.sonorahq.sonora.core.SignInMethod
import org.sonorahq.sonora.core.SignInProblem
import org.sonorahq.sonora.core.SignInPrompt
import org.sonorahq.sonora.core.SignInPrompts
import org.sonorahq.sonora.core.SignInRequest
import org.sonorahq.sonora.files.PhoneFiles
import org.sonorahq.sonora.files.Podcasts
import org.sonorahq.sonora.model.Core
import org.sonorahq.sonora.web.SignInService
import org.sonorahq.sonora.web.WebSignInPage

/**
 * Apple Music plays only through a player of Apple's, which the app does not carry. A sign-in that
 * leads to songs which never start is left out.
 */
private val UNPLAYABLE = setOf("apple")

val Service.icon: Int get() = serviceIcon(kind)

fun serviceIcon(kind: String): Int = when (kind) {
    "youtube" -> R.drawable.ic_youtubemusic
    "spotify" -> R.drawable.ic_spotify
    "tidal" -> R.drawable.ic_tidal
    "deezer" -> R.drawable.ic_deezer
    "soundcloud" -> R.drawable.ic_soundcloud
    "subsonic" -> R.drawable.ic_subsonic
    "jellyfin" -> R.drawable.ic_jellyfin
    "plex" -> R.drawable.ic_plex
    else -> R.drawable.ic_music
}

/** A sign-in under way, which outlives a trip to the browser and back. */
private class SignIn(private val scope: CoroutineScope) : SignInPrompts {
    var service by mutableStateOf<Service?>(null)
        private set
    var prompt by mutableStateOf<SignInPrompt?>(null)
    var error by mutableStateOf<Throwable?>(null)
    var running by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start(service: Service, request: SignInRequest, done: (Account) -> Unit) = start(service, { request }, done)

    /** Signs in with what [ask] answers, which may take a while and runs beside the screen. */
    fun start(service: Service, ask: () -> SignInRequest, done: (Account) -> Unit) {
        job?.cancel()
        this.service = service
        prompt = null
        error = null
        running = true
        // The pages change for the new account, which only the thread that draws them may do.
        job = scope.launch(Dispatchers.Main) {
            try {
                val request = withContext(Dispatchers.IO) { ask() }
                val account = checkNotNull(Core.sonora).signIn(service.slug, request, this@SignIn)
                done(account)
                Core.welcome(account)
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (failure: Exception) {
                val cancelled = failure is CoreException.SignIn && failure.problem == SignInProblem.CANCELLED
                if (!cancelled) error = failure
            } finally {
                running = false
                prompt = null
            }
        }
    }

    override fun prompt(prompt: SignInPrompt) {
        this.prompt = prompt
    }

    fun answer(text: String) {
        prompt = null
        service?.let { Core.sonora?.answerSignIn(it.slug, text) }
    }

    fun cancel() {
        prompt = null
        service?.let { Core.sonora?.cancelSignIn(it.slug) }
    }
}

@Composable
fun ServicesPage() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val signIn = LocalEntry.current.remember("sign-in") { SignIn(it) }
    val accounts by Core.accounts.collectAsStateWithLifecycle()
    val services = remember(accounts) { Core.sonora?.services().orEmpty().filter { it.kind !in UNPLAYABLE } }
    var form by remember { mutableStateOf<Service?>(null) }
    val done = { _: Account -> navigator.select(Tab.Home) }

    val prompt = signIn.prompt
    val web = signIn.service?.web
    // The service's page takes the whole screen, since its forms are made for one.
    if (prompt == SignInPrompt.Secret && web != null) return Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        androidx.activity.compose.BackHandler { signIn.cancel() }
        TextButton({ signIn.cancel() }) { Text(stringResource(R.string.cancel)) }
        WebSignInPage(web, signIn::answer)
    }

    Column(Modifier.fillMaxSize()) {
        Bar(stringResource(R.string.add_account))
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Muted(stringResource(R.string.services_hint), Modifier.padding(horizontal = Edge, vertical = 8.dp), lines = 6)
            services.find { it.kind == "subsonic" }?.let {
                PhoneRow(it, signIn, done)
                PodcastRow(it, signIn, done)
            }
            for (service in services) {
                val account = accounts.find { it.kind == service.kind && it.slug != PhoneFiles.slug.value && it.slug != Podcasts.slug.value }
                val taken = account != null && !service.several
                ItemRow(
                    service.name,
                    when {
                        taken -> stringResource(if (account.authenticated) R.string.signed_in else R.string.guest)
                        SignInMethod.CREDENTIALS in service.methods -> stringResource(R.string.own_server)
                        else -> null
                    },
                    lead = { Glyph(service.icon, null, size = 28.dp, tint = if (service.kind == "subsonic") Color.Unspecified else MaterialTheme.colorScheme.onSurface) },
                    enabled = !signIn.running,
                    onClick = {
                        when {
                            SignInMethod.CREDENTIALS in service.methods -> form = service
                            SignInMethod.SECRET in service.methods -> signIn.start(service, SignInRequest.Secret, done)
                            else -> signIn.start(service, SignInRequest.Default, done)
                        }
                    },
                ) {
                    if (signIn.running && signIn.service?.kind == service.kind) CircularProgressIndicator(Modifier.padding(12.dp), strokeWidth = 2.dp)
                    else if (SignInMethod.ANONYMOUS in service.methods && !taken) TextButton(
                        { signIn.start(service, SignInRequest.Anonymous, done) }, enabled = !signIn.running,
                    ) { Text(stringResource(R.string.as_guest)) }
                }
            }
        }
    }

    form?.let { service ->
        ServerForm(service, { form = null }) { request ->
            form = null
            signIn.start(service, request, done)
        }
    }
    signIn.error?.let { error ->
        AlertDialog(
            { signIn.error = null },
            confirmButton = { TextButton({ signIn.error = null }) { Text(stringResource(R.string.ok)) } },
            title = { Text(stringResource(R.string.sign_in_failed, signIn.service?.name.orEmpty())) },
            text = { Text(describe(error)) },
        )
    }
    when (prompt) {
        is SignInPrompt.Url -> Outside(prompt.url, null, signIn)
        is SignInPrompt.Window -> Outside(prompt.url, null, signIn)
        is SignInPrompt.Code -> Outside(prompt.url, prompt.code, signIn)
        is SignInPrompt.Accounts -> AlertDialog(
            signIn::cancel,
            confirmButton = {},
            dismissButton = { TextButton(signIn::cancel) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.which_account)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (choice in prompt.choices) ItemRow(choice.name, choice.detail, onClick = { signIn.answer(choice.id) })
                }
            },
        )
        SignInPrompt.Secret -> SecretForm(signIn)
        null -> Unit
    }
    LaunchedEffect(prompt) { if (prompt is SignInPrompt.Url) context.visit(prompt.url) }
    // However a sign-in in the browser ended, its page goes and the app is in front again.
    val outside = prompt is SignInPrompt.Url || prompt is SignInPrompt.Window || prompt is SignInPrompt.Code
    if (outside) DisposableEffect(Unit) {
        SignInService.start(context)
        onDispose {
            SignInService.stop(context)
            // Closing the app ends the sign-in too, and must not open it again.
            val closed = (context as? ComponentActivity)?.lifecycle?.currentState == Lifecycle.State.DESTROYED
            if (!closed) context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }
}

/** Adds podcasts, which need no account. */
@Composable
private fun PodcastRow(subsonic: Service, signIn: SignIn, done: (Account) -> Unit) {
    val navigator = LocalNavigator.current
    val slug by Podcasts.slug.collectAsStateWithLifecycle()
    ItemRow(
        stringResource(R.string.podcasts),
        stringResource(if (slug == null) R.string.podcasts_hint else R.string.phone_files_added),
        lead = { Glyph(R.drawable.ic_mic_vocal, null, size = 28.dp) },
        enabled = !signIn.running,
        onClick = {
            if (slug != null) navigator.show(slug) else signIn.start(subsonic, Podcasts::connect) { account ->
                Podcasts.connected(account)
                done(account)
            }
        },
    )
}

/** Opens the library with only what [slug] holds. */
private fun Navigator.show(slug: String?) {
    Core.narrow(slug)
    select(Tab.Library)
}

/** Adds the songs on the phone, which takes the listener's leave to read them. */
@Composable
private fun PhoneRow(subsonic: Service, signIn: SignIn, done: (Account) -> Unit) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val slug by PhoneFiles.slug.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    val add = {
        signIn.start(subsonic, PhoneFiles::connect) { account ->
            PhoneFiles.connected(account)
            done(account)
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) add() else denied = true
    }
    ItemRow(
        stringResource(R.string.this_phone),
        stringResource(if (slug == null) R.string.phone_files else R.string.phone_files_added),
        lead = { Glyph(R.drawable.ic_folder, null, size = 28.dp) },
        enabled = !signIn.running,
        onClick = {
            when {
                !PhoneFiles.allowed() -> ask.launch(PhoneFiles.permission)
                slug == null -> add()
                else -> navigator.show(slug)
            }
        },
    )
    if (denied) AlertDialog(
        { denied = false },
        // Android asks twice at most, and after that only its settings can change the answer.
        confirmButton = {
            Button({
                denied = false
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }) { Text(stringResource(R.string.open_settings)) }
        },
        dismissButton = { TextButton({ denied = false }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.this_phone)) },
        text = { Text(stringResource(R.string.phone_files_denied)) },
    )
}

/** Waits for a sign-in in the browser. The core notices by itself when it went through. */
@Composable
private fun Outside(url: String, code: String?, signIn: SignIn) {
    val context = LocalContext.current
    AlertDialog(
        {},
        confirmButton = { Button({ context.visit(url) }) { Text(stringResource(R.string.open_browser)) } },
        dismissButton = { TextButton(signIn::cancel) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.finish_in_browser)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (code == null) R.string.browser_hint else R.string.code_hint))
                if (code != null) SelectionContainer(Modifier.align(Alignment.CenterHorizontally)) {
                    Text(code, style = MaterialTheme.typography.headlineMedium)
                }
            }
        },
    )
}

@Composable
private fun SecretForm(signIn: SignIn) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        signIn::cancel,
        confirmButton = { TextButton({ signIn.answer(text.trim()) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.sign_in)) } },
        dismissButton = { TextButton(signIn::cancel) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.paste_token)) },
        text = { OutlinedTextField(text, { text = it }, visualTransformation = PasswordVisualTransformation(), singleLine = true) },
    )
}

@Composable
private fun ServerForm(service: Service, close: () -> Unit, send: (SignInRequest) -> Unit) {
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    // A server with quick connect hands out a code when nobody is named.
    val ready = server.isNotBlank() && (service.quickConnect || username.isNotBlank() && password.isNotEmpty())
    AlertDialog(
        close,
        confirmButton = {
            Button({ send(SignInRequest.Credentials(address(server), username.trim(), password, null)) }, enabled = ready) {
                Text(stringResource(R.string.sign_in))
            }
        },
        dismissButton = { OutlinedButton(close) { Text(stringResource(R.string.cancel)) } },
        title = { Text(service.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    server, { server = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.server)) },
                    placeholder = { Text("https://music.example.com") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.username)) }, singleLine = true)
                OutlinedTextField(
                    password, { password = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                if (service.quickConnect) Muted(stringResource(R.string.quick_connect), lines = 4)
            }
        },
    )
}

/** A server's address as typed, with https where no scheme was named. */
internal fun address(typed: String): String = typed.trim().let { if ("://" in it) it else "https://$it" }

/**
 * Opens a page to sign in on in a tab of the browser that lies on top of the app. The app can take
 * the listener back from there, which it could not from the browser itself.
 */
private fun Context.visit(url: String) {
    val browser = CustomTabsClient.getPackageName(this, null) ?: return browse(url)
    val tab = CustomTabsIntent.Builder().setShareState(CustomTabsIntent.SHARE_STATE_OFF).build()
    tab.intent.setPackage(browser)
    try {
        tab.launchUrl(this, Uri.parse(url))
    } catch (error: ActivityNotFoundException) {
        browse(url)
    }
}

fun Context.browse(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (error: ActivityNotFoundException) {
        Core.say(org.sonorahq.sonora.model.Message.Text(R.string.no_browser))
    }
}
