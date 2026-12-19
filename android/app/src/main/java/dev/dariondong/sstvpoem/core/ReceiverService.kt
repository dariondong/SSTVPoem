package dev.dariondong.sstvpoem.core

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
import dev.dariondong.sstvpoem.R

/**
 * Foreground service (`microphone` type) that keeps the receive pipe alive with
 * the screen off. It owns the notification; [ReceiverController] owns capture
 * and native handles.
 *
 * Lifecycle:
 *  - ACTION_START: validate permission + request id, call startForeground(),
 *    then hand off to [ReceiverController.beginRx]. A stale request (the user
 *    already stopped or started the demo) stops the service instead.
 *  - ACTION_STOP (notification "停止" action): stop RX, drop the notification,
 *    stopSelf.
 *  - onDestroy: tear down capture so a killed service can never leave the
 *    microphone recording.
 *
 * Failure paths stop the service so no zombie notification is left behind.
 */
class ReceiverService : Service() {

    /** Request id of the last ACTION_START delivered to this service instance. */
    private var startRequestId: Long = 0L

    override fun onCreate() {
        super.onCreate()
        runCatching { ensureChannel(this) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val requestId = intent.getLongExtra(EXTRA_REQUEST_ID, 0L)
                startRequestId = requestId
                if (requestId != 0L && !ReceiverController.isActiveReceiverRequest(requestId)) {
                    // A newer action superseded this START while the service was
                    // coming up; do not start capture and do not leave a notification.
                    if (!ReceiverController.hasActiveSession()) stopSelf()
                    return START_NOT_STICKY
                }
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    ReceiverController.reportServiceError("未授予麦克风权限，无法开始守听。")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val modeId = intent.getIntExtra(EXTRA_MODE_ID, 0)
                try {
                    ensureChannel(this)
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        buildNotification(),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                    )
                } catch (t: Throwable) {
                    ReceiverController.reportServiceError("无法启动守听服务。")
                    stopSelf()
                    return START_NOT_STICKY
                }
                // Capture failures are reported by the controller, which also
                // stops this service so the notification cannot linger.
                ReceiverController.beginRx(modeId)
                return START_NOT_STICKY
            }

            ACTION_STOP -> {
                ReceiverController.stopRx(this)
                runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
                stopSelf()
                return START_NOT_STICKY
            }

            else -> {
                // Unknown action or a null intent (should not happen with
                // START_NOT_STICKY). Never keep a foreground notification alive
                // without a valid capture request.
                ReceiverController.stopRx(this)
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        // Idempotent; stops microphone capture but leaves an active demo alone,
        // and ignores a stale service instance whose request was superseded.
        ReceiverController.stopCaptureForService(startRequestId)
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                REQ_CONTENT,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val stopIntent = Intent(this, ReceiverService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sstv)
            .setContentTitle("正在守听 SSTV")
            .setContentText("等待 VIS 校准头")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_stat_sstv, "停止", stopPending)
        if (contentIntent != null) builder.setContentIntent(contentIntent)
        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "sstvpoem_listening"
        const val NOTIFICATION_ID = 4101
        const val ACTION_START = "dev.dariondong.sstvpoem.action.START_RX"
        const val ACTION_STOP = "dev.dariondong.sstvpoem.action.STOP_RX"
        const val EXTRA_MODE_ID = "mode_id"
        const val EXTRA_REQUEST_ID = "request_id"

        private const val REQ_CONTENT = 1
        private const val REQ_STOP = 2

        /** Creates the low-importance listening channel (idempotent). */
        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "守听状态",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "正在守听 SSTV 时显示的前台通知"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
