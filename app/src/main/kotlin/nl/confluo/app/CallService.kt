package nl.confluo.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Keeps a call in the Apps tab going while the screen is off or another app is in front. Runs only during a call. */
class CallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != START) {
            stop()
            return START_NOT_STICKY
        }
        val video = intent.getBooleanExtra(VIDEO, false) && allowed(Manifest.permission.CAMERA)
        val type = (if (allowed(Manifest.permission.RECORD_AUDIO)) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or
            (if (video) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0)
        // Android can refuse this when Confluo is not in front; the call itself then just follows the normal rules.
        runCatching { ServiceCompat.startForeground(this, ID, notification(intent.getStringExtra(APP).orEmpty()), type) }.onFailure { stop() }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) = stop()

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun allowed(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun notification(app: String): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("call", "Lopend gesprek", NotificationManager.IMPORTANCE_LOW))
        val open = packageManager.getLaunchIntentForPackage(packageName)?.putExtra(APP, app)?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return NotificationCompat.Builder(this, "call")
            .setSmallIcon(nl.confluo.core.R.drawable.ic_stat)
            .setContentTitle("Gesprek of opname bezig")
            .setContentText("Je microfoon of camera staat aan. Tik om terug te gaan")
            .setContentIntent(open?.let { PendingIntent.getActivity(this, ID, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) })
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .build()
    }

    companion object {
        /** Name of the WebService whose call is going on. */
        const val APP = "webapp"
        private const val START = "start"
        private const val VIDEO = "video"
        private const val ID = 7001

        fun start(context: Context, app: String, video: Boolean) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, CallService::class.java).setAction(START).putExtra(APP, app).putExtra(VIDEO, video)) }
        }

        // Sent as a command and not with stopService, which crashes when the service was only just started.
        fun end(context: Context) {
            runCatching { context.startService(Intent(context, CallService::class.java)) }
        }
    }
}
