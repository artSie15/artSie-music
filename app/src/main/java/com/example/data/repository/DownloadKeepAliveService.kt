package com.example.data.repository

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask

/**
 * Lightweight dataSync foreground service that keeps active media downloads alive
 * when the user backgrounds the app or turns off the screen.
 *
 * It hosts the primary active download's rich notification directly (with Pause/Stop
 * controls and a tap action that opens the Downloads tab) so each downloading track
 * shows only a single notification in the notification panel.
 */
class DownloadKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        DownloadNotificationController.ensureDownloadChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE, null -> {
                val taskId = intent?.getStringExtra(EXTRA_TASK_ID)?.takeIf { it.isNotBlank() }
                val title = intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.download_service_title_single)
                val artist = intent?.getStringExtra(EXTRA_ARTIST).orEmpty()
                val statusName = intent?.getStringExtra(EXTRA_STATUS)
                val status = statusName?.let { raw ->
                    runCatching { DownloadStatus.valueOf(raw) }.getOrNull()
                } ?: DownloadStatus.DOWNLOADING
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
                val detailMessage = intent?.getStringExtra(EXTRA_DETAIL)

                val notification = DownloadNotificationController.buildNotification(
                    context = this,
                    taskId = taskId,
                    title = title,
                    artist = artist,
                    status = status,
                    progressPercent = progress,
                    detailMessage = detailMessage
                )
                val started = runCatching {
                    val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    } else {
                        0
                    }
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
                }.isSuccess
                if (!started) {
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ enforces a time limit on dataSync foreground services.
        stopForegroundCompat()
        stopSelf()
    }

    override fun onDestroy() {
        stopForegroundCompat()
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    companion object {
        const val NOTIFICATION_ID = 4201
        const val ACTION_UPDATE = "com.example.action.DOWNLOAD_KEEP_ALIVE_UPDATE"
        const val ACTION_STOP = "com.example.action.DOWNLOAD_KEEP_ALIVE_STOP"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_ARTIST = "artist"
        const val EXTRA_STATUS = "status"
        const val EXTRA_PROGRESS = "progress"
        const val EXTRA_DETAIL = "detail"

        fun startOrUpdate(
            context: Context,
            task: DownloadTask,
            status: DownloadStatus = task.status,
            progress: Int = task.progressPercent,
            detailMessage: String? = null
        ): Boolean {
            val intent = Intent(context, DownloadKeepAliveService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TASK_ID, task.id)
                putExtra(EXTRA_TITLE, task.title)
                putExtra(EXTRA_ARTIST, task.artist)
                putExtra(EXTRA_STATUS, status.name)
                putExtra(EXTRA_PROGRESS, progress.coerceIn(0, 100))
                putExtra(EXTRA_DETAIL, detailMessage)
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.isSuccess
        }

        fun stop(context: Context) {
            val intent = Intent(context, DownloadKeepAliveService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                context.stopService(intent)
            }
        }
    }
}
