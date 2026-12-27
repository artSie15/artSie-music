package com.example.data.repository

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask

class DownloadNotificationController(
    private val context: Context,
    private val onPause: (String) -> Unit,
    private val onResume: (String) -> Unit,
    private val onStop: (String) -> Unit,
    private val onRemove: (String) -> Unit
) {
    private val notificationManager = NotificationManagerCompat.from(context)
    private var receiverRegistered = false

    private val actionReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val taskId = intent?.getStringExtra(EXTRA_TASK_ID)?.takeIf { it.isNotBlank() } ?: return
            when (intent.action) {
                ACTION_PAUSE -> onPause(taskId)
                ACTION_RESUME -> onResume(taskId)
                ACTION_STOP -> onStop(taskId)
                ACTION_REMOVE -> onRemove(taskId)
            }
        }
    }

    init {
        ensureChannel()
        registerReceiverIfNeeded()
    }

    fun ensureInitialized() {
        ensureChannel()
        registerReceiverIfNeeded()
    }

    private fun ensureChannel() {
        ensureDownloadChannel(context)
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_PAUSE)
            addAction(ACTION_RESUME)
            addAction(ACTION_STOP)
            addAction(ACTION_REMOVE)
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                actionReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return runCatching { notificationManager.areNotificationsEnabled() }.getOrDefault(false)
    }

    fun showOrUpdate(
        task: DownloadTask,
        statusOverride: DownloadStatus = task.status,
        progressOverride: Int = task.progressPercent,
        detailMessage: String? = null
    ) {
        if (!canPostNotifications()) return
        ensureChannel()
        val notification = buildNotification(
            context = context,
            taskId = task.id,
            title = task.title,
            artist = task.artist,
            status = statusOverride,
            progressPercent = progressOverride,
            detailMessage = detailMessage ?: task.errorMessage
        )
        runCatching {
            notificationManager.notify(notificationIdFor(task.id), notification)
        }
    }

    fun cancel(taskId: String) {
        runCatching {
            notificationManager.cancel(notificationIdFor(taskId))
        }
    }

    companion object {
        const val CHANNEL_ID = "artsong_downloads"
        const val ACTION_OPEN_DOWNLOADS = "com.example.artsong.download.ACTION_OPEN_DOWNLOADS"
        const val ACTION_PAUSE = "com.example.artsong.download.ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.artsong.download.ACTION_RESUME"
        const val ACTION_STOP = "com.example.artsong.download.ACTION_STOP"
        const val ACTION_REMOVE = "com.example.artsong.download.ACTION_REMOVE"
        const val EXTRA_TASK_ID = "extra_download_task_id"

        fun notificationIdFor(taskId: String): Int =
            10_000 + (taskId.hashCode() and 0x0FFF_FFFF)

        fun ensureDownloadChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                if (manager.getNotificationChannel(CHANNEL_ID) != null) return
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notification_channel_downloads),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows download progress and controls for offline audio and video tracks"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }

        fun createOpenDownloadsIntent(context: Context, requestCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_DOWNLOADS
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS_TAB, true)
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun createActionIntent(
            context: Context,
            action: String,
            taskId: String,
            requestCodeOffset: Int
        ): PendingIntent {
            val intent = Intent(action)
                .setPackage(context.packageName)
                .putExtra(EXTRA_TASK_ID, taskId)
            val reqCode = (notificationIdFor(taskId) * 31) + requestCodeOffset
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun buildNotification(
            context: Context,
            taskId: String?,
            title: String,
            artist: String,
            status: DownloadStatus,
            progressPercent: Int,
            detailMessage: String? = null
        ): Notification {
            val progress = progressPercent.coerceIn(0, 100)
            val ongoing = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING
            val showProgressBar = status == DownloadStatus.QUEUED ||
                status == DownloadStatus.DOWNLOADING ||
                status == DownloadStatus.PAUSED
            val indeterminate = status == DownloadStatus.QUEUED ||
                (status == DownloadStatus.DOWNLOADING && progress <= 0)

            val smallIcon = when (status) {
                DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> android.R.drawable.stat_sys_download
                DownloadStatus.PAUSED, DownloadStatus.PAUSED_UNMOUNTED -> android.R.drawable.ic_media_pause
                DownloadStatus.COMPLETED -> android.R.drawable.stat_sys_download_done
                DownloadStatus.STOPPED, DownloadStatus.FAILED -> android.R.drawable.stat_notify_error
            }

            val contentText = when (status) {
                DownloadStatus.QUEUED -> context.getString(R.string.download_status_queued)
                DownloadStatus.DOWNLOADING -> {
                    if (progress > 0) {
                        context.getString(R.string.download_status_progress, progress)
                    } else {
                        context.getString(R.string.download_status_starting)
                    }
                }
                DownloadStatus.PAUSED -> context.getString(R.string.download_status_paused, progress)
                DownloadStatus.PAUSED_UNMOUNTED ->
                    detailMessage ?: context.getString(R.string.download_status_paused_unmounted)
                DownloadStatus.STOPPED -> detailMessage ?: context.getString(R.string.download_status_stopped)
                DownloadStatus.COMPLETED -> detailMessage ?: context.getString(R.string.download_status_complete)
                DownloadStatus.FAILED ->
                    detailMessage ?: context.getString(R.string.download_status_failed)
            }

            val contentIntentReqCode = if (!taskId.isNullOrBlank()) {
                notificationIdFor(taskId)
            } else {
                DownloadKeepAliveService.NOTIFICATION_ID
            }

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(smallIcon)
                .setContentTitle(title.ifBlank { context.getString(R.string.app_name) })
                .setContentText(contentText)
                .setSubText(artist.takeIf { it.isNotBlank() })
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setContentIntent(createOpenDownloadsIntent(context, contentIntentReqCode))
                .setProgress(
                    if (showProgressBar) 100 else 0,
                    if (showProgressBar && !indeterminate) progress else 0,
                    showProgressBar && indeterminate
                )

            if (!detailMessage.isNullOrBlank()) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            }

            if (!taskId.isNullOrBlank()) {
                when (status) {
                    DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                        builder.addAction(
                            android.R.drawable.ic_media_pause,
                            context.getString(R.string.download_action_pause),
                            createActionIntent(context, ACTION_PAUSE, taskId, 1)
                        )
                        builder.addAction(
                            android.R.drawable.ic_menu_close_clear_cancel,
                            context.getString(R.string.download_action_stop),
                            createActionIntent(context, ACTION_STOP, taskId, 2)
                        )
                    }
                    DownloadStatus.PAUSED, DownloadStatus.PAUSED_UNMOUNTED -> {
                        builder.addAction(
                            android.R.drawable.ic_media_play,
                            context.getString(R.string.download_action_resume),
                            createActionIntent(context, ACTION_RESUME, taskId, 3)
                        )
                        builder.addAction(
                            android.R.drawable.ic_menu_close_clear_cancel,
                            context.getString(R.string.download_action_stop),
                            createActionIntent(context, ACTION_STOP, taskId, 4)
                        )
                        builder.addAction(
                            android.R.drawable.ic_menu_delete,
                            context.getString(R.string.download_action_remove),
                            createActionIntent(context, ACTION_REMOVE, taskId, 5)
                        )
                    }
                    DownloadStatus.STOPPED, DownloadStatus.FAILED -> {
                        builder.addAction(
                            android.R.drawable.ic_media_play,
                            context.getString(R.string.download_action_resume),
                            createActionIntent(context, ACTION_RESUME, taskId, 6)
                        )
                        builder.addAction(
                            android.R.drawable.ic_menu_delete,
                            context.getString(R.string.download_action_remove),
                            createActionIntent(context, ACTION_REMOVE, taskId, 7)
                        )
                    }
                    DownloadStatus.COMPLETED -> {
                        builder.addAction(
                            android.R.drawable.ic_menu_delete,
                            context.getString(R.string.download_action_remove),
                            createActionIntent(context, ACTION_REMOVE, taskId, 8)
                        )
                    }
                }
            }

            return builder.build()
        }
    }
}
