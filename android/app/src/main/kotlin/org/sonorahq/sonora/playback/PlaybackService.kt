package org.sonorahq.sonora.playback

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.sonorahq.sonora.MainActivity
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Playback
import org.sonorahq.sonora.core.Status
import org.sonorahq.sonora.model.Core
import org.sonorahq.sonora.model.Cover
import org.sonorahq.sonora.model.sounds

/**
 * Keeps the app alive while music plays, and puts the player on the lock screen, into the
 * notification and on headphone buttons. The core plays. This only follows it.
 */
class PlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private lateinit var focus: Focus
    private lateinit var awake: PowerManager.WakeLock
    private lateinit var online: WifiManager.WifiLock
    private var picture: Bitmap? = null
    private var pictureOf: String? = null
    private var painting: Job? = null
    private var leaving: Job? = null

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) Core.tap { standAside() }
        }
    }

    // Both locks are let go as soon as the music pauses, and with the service at the latest.
    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        running = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.playback), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
        awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sonora:playback").apply { setReferenceCounted(false) }
        @Suppress("DEPRECATION")
        online = applicationContext.getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "sonora:playback").apply { setReferenceCounted(false) }
        focus = Focus(getSystemService(AudioManager::class.java))
        session = MediaSession(this, "Sonora").apply {
            setCallback(Buttons)
            setSessionActivity(openApp())
            isActive = true
        }
        registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        // A service started for the foreground has to say so at once, whatever happens next.
        enterForeground(Core.playback.value)
        scope.launch { Core.playback.filterNotNull().collect(::follow) }
        scope.launch {
            // The system counts on from the last position it was told, so only a jump needs saying.
            var last = Core.position.value
            Core.position.collect { now ->
                if (kotlin.math.abs(now.ms - last.ms - (now.at - last.at)) > JUMP) publishState()
                last = now
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            TOGGLE -> Core.tap { togglePlay() }
            NEXT -> Core.tap { next() }
            PREVIOUS -> Core.tap { previous() }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** The listener swiped the app away. Paused music has no reason to stay. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!Core.playback.value.sounds) stopSelf()
    }

    override fun onDestroy() {
        unregisterReceiver(unplugged)
        scope.cancel()
        focus.leave()
        session.release()
        release()
        running = false
        super.onDestroy()
    }

    @SuppressLint("WakelockTimeout")
    private fun follow(playback: Playback) {
        if (playback.status == Status.IDLE || playback.track == null) return stopSelf()
        leaving?.cancel()
        if (playback.sounds) {
            awake.acquire()
            online.acquire()
            if (!focus.take()) Core.tap { standAside() }
        } else {
            release()
            focus.rest()
            leaving = scope.launch {
                delay(REST)
                stopSelf()
            }
        }
        paint(playback)
        publishMetadata(playback)
        publishState()
        enterForeground(playback)
    }

    private fun release() {
        if (awake.isHeld) awake.release()
        if (online.isHeld) online.release()
    }

    /** Loads the cover of the playing song for the lock screen. */
    private fun paint(playback: Playback) {
        val address = playback.track?.cover
        if (address == pictureOf) return
        pictureOf = address
        picture = null
        painting?.cancel()
        if (address == null) return
        painting = scope.launch {
            val request = ImageRequest.Builder(this@PlaybackService).data(Cover(address)).size(PICTURE).allowHardware(false).build()
            val found = SingletonImageLoader.get(this@PlaybackService).execute(request)
            picture = (found as? SuccessResult)?.image?.toBitmap() ?: return@launch
            Core.playback.value?.let {
                publishMetadata(it)
                enterForeground(it)
            }
        }
    }

    private fun publishMetadata(playback: Playback) {
        val track = playback.track ?: return
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track.name)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artists)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, playback.durationMs.toLong())
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, picture)
                .build(),
        )
    }

    private fun publishState() {
        val playback = Core.playback.value ?: return
        val position = Core.position.value
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (playback.hasNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        val (state, speed) = when (playback.status) {
            Status.PLAYING -> PlaybackState.STATE_PLAYING to 1f
            Status.LOADING -> PlaybackState.STATE_BUFFERING to 0f
            Status.PAUSED -> PlaybackState.STATE_PAUSED to 0f
            Status.IDLE -> PlaybackState.STATE_NONE to 0f
        }
        session.setPlaybackState(
            PlaybackState.Builder().setActions(actions).setState(state, position.ms, speed, position.at).build(),
        )
    }

    private fun enterForeground(playback: Playback?) {
        try {
            startForeground(NOTIFICATION, notification(playback))
        } catch (error: IllegalStateException) {
            // Android refuses this to an app in the background it has seen no tap for.
            Log.w("Sonora", "playback: cannot enter the foreground", error)
        }
    }

    private fun notification(playback: Playback?): Notification {
        val sounds = playback.sounds
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_sonora)
            .setContentTitle(playback?.track?.name ?: getString(R.string.app_name))
            .setContentText(playback?.track?.artists)
            .setLargeIcon(picture)
            .setContentIntent(openApp())
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(sounds)
            .addAction(button(R.drawable.ic_skip_back, R.string.previous, PREVIOUS))
            .addAction(
                if (sounds) button(R.drawable.ic_pause_filled, R.string.pause, TOGGLE)
                else button(R.drawable.ic_play_filled, R.string.play, TOGGLE),
            )
            .addAction(button(R.drawable.ic_skip_forward, R.string.next, NEXT))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .apply {
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            .build()
    }

    private fun button(icon: Int, title: Int, action: String): Notification.Action {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        val pending = PendingIntent.getForegroundService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, icon), getString(title), pending).build()
    }

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private object Buttons : MediaSession.Callback() {
        override fun onPlay() = Core.tap { resume() }
        override fun onPause() = Core.tap { pause() }
        override fun onSkipToNext() = Core.tap { next() }
        override fun onSkipToPrevious() = Core.tap { previous() }
        override fun onSeekTo(pos: Long) = Core.seek(pos)
        override fun onStop() = Core.tap { pause() }
    }

    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIFICATION = 1
        private const val TOGGLE = "toggle"
        private const val NEXT = "next"
        private const val PREVIOUS = "previous"
        private const val PICTURE = 512
        private const val JUMP = 1_500L

        /** How long paused music keeps its place in the foreground, where a tap brings it back. */
        private const val REST = 10 * 60 * 1000L

        private var running = false

        /** Starts the service whenever music starts, for as long as the app lives. */
        fun follow(context: Context) {
            Core.scope.launch(Dispatchers.Main) {
                Core.playback.distinctUntilChangedBy { it.sounds }.collect {
                    if (!it.sounds || running) return@collect
                    try {
                        context.startForegroundService(Intent(context, PlaybackService::class.java))
                    } catch (error: IllegalStateException) {
                        Log.w("Sonora", "playback: cannot start the service", error)
                    }
                }
            }
        }
    }
}

/**
 * The phone's audio focus. Music makes way for a call or another player, and comes back by itself
 * when it was only asked to wait.
 */
private class Focus(private val manager: AudioManager) {
    private var held = false
    private var returns = false

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setOnAudioFocusChangeListener(::changed)
        .build()

    fun take(): Boolean {
        if (held) return true
        returns = false
        held = manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return held
    }

    /** Lets go once the listener paused, but not while the music only waits for a call to end. */
    fun rest() {
        if (!returns) leave()
    }

    fun leave() {
        held = false
        returns = false
        manager.abandonAudioFocusRequest(request)
    }

    private fun changed(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                held = true
                if (returns) Core.tap { resume() }
                returns = false
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                returns = Core.playback.value.sounds
                Core.tap { standAside() }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                held = false
                returns = false
                Core.tap { standAside() }
            }
        }
    }
}
