package org.sonorahq.sonora.web

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import org.sonorahq.sonora.MainActivity
import org.sonorahq.sonora.R

/**
 * Keeps the app going while the listener signs in on a page in the browser. The core waits for the
 * answer and then asks the service for a session, but Android cuts an app off the network a few
 * seconds after another one covers it, and stops it altogether soon after.
 */
class SignInService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.sign_in), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        val back = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_sonora)
            .setContentTitle(getString(R.string.finish_in_browser))
            .setContentIntent(back)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(ID, notification)
        return START_NOT_STICKY
    }

    /** Android allows this kind of service six hours a day and ends the app if it stays past that. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    companion object {
        private const val CHANNEL = "sign-in"
        private const val ID = 2

        /** Only works while the app is on screen, so it comes before the browser. */
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, SignInService::class.java))
            } catch (error: IllegalStateException) {
                Log.w("Sonora", "a sign-in in the browser goes on without its service", error)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SignInService::class.java))
        }
    }
}
