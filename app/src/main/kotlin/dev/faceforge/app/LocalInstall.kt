package dev.faceforge.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import dev.faceforge.core.FaceServer
import kotlinx.coroutines.flow.MutableStateFlow

/** The one face currently offered to Zepp. Lives as long as the process, not the screen. */
object LocalInstall {
    val event = MutableStateFlow<FaceServer.Event?>(null)
    private var server: FaceServer? = null

    /** Starts offering [zpk] and returns the text for the QR code. */
    @Synchronized
    fun offer(zpk: ByteArray): String {
        server?.close()
        event.value = null
        return FaceServer(zpk) { event.value = it }.also { server = it }.installLink
    }
}

/** Android pauses apps in the background. This keeps the face available while Zepp is on screen. */
class KeepAliveService : Service() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Installing a face", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_settings).setContentTitle("Face ready for Zepp")
            .setContentText("Scan the QR code in Zepp to install it.").setContentIntent(open).build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stopSelf() }, KEEP_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() = handler.removeCallbacksAndMessages(null)

    companion object {
        private const val CHANNEL = "install"
        private const val KEEP_MS = 20 * 60 * 1000L
        fun start(context: Context) { context.startForegroundService(Intent(context, KeepAliveService::class.java)) }
    }
}
