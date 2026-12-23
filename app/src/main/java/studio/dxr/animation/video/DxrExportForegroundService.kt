package studio.dxr.animation.video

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
import androidx.core.app.NotificationCompat
import com.example.R

/**
 * Play-policy compliant Foreground Service (`foregroundServiceType="dataSync"`) keeping
 * user-initiated long MP4 exports alive with live progress and a Cancel action notification.
 */
class DxrExportForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                onCancelRequested?.invoke()
                stopSelf()
            }
            ACTION_STOP -> {
                stopSelf()
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Exporting MP4"
                val detail = intent?.getStringExtra(EXTRA_DETAIL) ?: "Preparing…"
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
                val notif = buildNotification(this, title, detail, progress)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                } else {
                    startForeground(NOTIF_ID, notif)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "dxr_export_channel"
        const val NOTIF_ID = 6061
        const val ACTION_UPDATE = "studio.dxr.animation.EXPORT_UPDATE"
        const val ACTION_CANCEL = "studio.dxr.animation.EXPORT_CANCEL"
        const val ACTION_STOP = "studio.dxr.animation.EXPORT_STOP"
        const val EXTRA_TITLE = "title"
        const val EXTRA_DETAIL = "detail"
        const val EXTRA_PROGRESS = "progress"

        @Volatile
        var onCancelRequested: (() -> Unit)? = null

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val mgr = context.getSystemService(NotificationManager::class.java) ?: return
                if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                    val ch = NotificationChannel(
                        CHANNEL_ID,
                        "Video Export",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "Progress notifications for DXR Animation MP4 exports"
                    }
                    mgr.createNotificationChannel(ch)
                }
            }
        }

        fun buildNotification(context: Context, title: String, detail: String, progress: Int): Notification {
            ensureChannel(context)
            val cancelIntent = Intent(context, DxrExportForegroundService::class.java).apply { action = ACTION_CANCEL }
            val cancelPending = PendingIntent.getService(
                context,
                1,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.dxr_launcher_icon)
                .setContentTitle(title)
                .setContentText(detail)
                .setOngoing(progress in 0..99)
                .setOnlyAlertOnce(true)
                .setProgress(100, progress.coerceIn(0, 100), progress == 0)
                .addAction(0, "Cancel", cancelPending)
                .build()
        }

        fun start(context: Context, title: String) {
            runCatching {
                val intent = Intent(context, DxrExportForegroundService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_DETAIL, "Initializing export…")
                    putExtra(EXTRA_PROGRESS, 0)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun updateProgress(context: Context, title: String, detail: String, progress: Int) {
            runCatching {
                ensureChannel(context)
                val mgr = context.getSystemService(NotificationManager::class.java) ?: return
                mgr.notify(NOTIF_ID, buildNotification(context, title, detail, progress))
            }
        }

        fun finish(context: Context, title: String, summary: String) {
            runCatching {
                ensureChannel(context)
                val mgr = context.getSystemService(NotificationManager::class.java)
                mgr?.notify(
                    NOTIF_ID,
                    NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(R.drawable.dxr_launcher_icon)
                        .setContentTitle(title)
                        .setContentText(summary)
                        .setAutoCancel(true)
                        .build(),
                )
                context.stopService(Intent(context, DxrExportForegroundService::class.java))
            }
        }
    }
}
