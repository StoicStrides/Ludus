package app.ludus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

/**
 * Keeps Ludus awake while there's a table with somebody far away at it. Otherwise Android would freeze it a few seconds
 * after its host looked at a message, and everybody else's game with it. It does nothing itself, and ends with the table.
 */
class Away : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Tables far away", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val back = PendingIntent.getActivity(this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.icon_plain).setContentTitle("Your table’s still going").setContentText("Tap to go back to it").setContentIntent(back).setOngoing(true).build()
        runCatching { startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    /** Swiped away, which means that they're done. */
    override fun onTaskRemoved(rootIntent: Intent?) = stopSelf()

    companion object {
        private const val CHANNEL = "away"
        private var on = false

        fun keep(context: Context, yes: Boolean) {
            if (yes == on) return
            on = yes
            val what = Intent(context, Away::class.java)
            // Android only allows it while Ludus is on the screen, which is when tables are joined. If it doesn't, the game still works.
            runCatching { if (yes) context.startForegroundService(what) else context.stopService(what) }
        }
    }
}
