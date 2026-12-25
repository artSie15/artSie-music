package com.example.data.repository

import android.Manifest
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

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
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

        val progress = progressOverride.coerceIn(0, 100)
        val ongoing = statusOverride == DownloadStatus.QUEUED || statusOverride == DownloadStatus.DOWNLOADING
        val showProgressBar = statusOverride == DownloadStatus.QUEUED ||
            statusOverride == DownloadStatus.DOWNLOADING ||
            statusOverride == DownloadStatus.PAUSED
        val indeterminate = statusOverride == DownloadStatus.QUEUED ||
            (statusOverride == DownloadStatus.DOWNLOADING && progress <= 0)

        val smallIcon = when (statusOverride) {
            DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> android.R.drawable.stat_sys_download
            DownloadStatus.PAUSED, DownloadStatus.PAUSED_UNMOUNTED -> android.R.drawable.ic_media_pause
            DownloadStatus.COMPLETED -> android.R.drawable.stat_sys_download_done
            DownloadStatus.STOPPED, DownloadStatus.FAILED -> android.R.drawable.stat_notify_error
        }

        val contentText = when (statusOverride) {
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
                detailMessage ?: task.errorMessage ?: context.getString(R.string.download_status_paused_unmounted)
            DownloadStatus.STOPPED -> detailMessage ?: context.getString(R.string.download_status_stopped)
            DownloadStatus.COMPLETED -> detailMessage ?: context.getString(R.string.download_status_complete)
            DownloadStatus.FAILED ->
                detailMessage ?: task.errorMessage ?: context.getString(R.string.download_status_failed)
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle(task.title.ifBlank { context.getString(R.string.app_name) })
            .setContentText(contentText)
            .setSubText(task.artist.takeIf { it.isNotBlank() })
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(createOpenAppIntent(task.id))
            .setProgress(
                if (showProgressBar) 100 else 0,
                if (showProgressBar && !indeterminate) progress else 0,
                showProgressBar && indeterminate
            )

        if (detailMessage != null || !task.errorMessage.isNullOrBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
        }

        when (statusOverride) {
            DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                builder.addAction(
                    android.R.drawable.ic_media_pause,
                    context.getString(R.string.download_action_pause),
                    createActionIntent(ACTION_PAUSE, task.id, 1)
                )
                builder.addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    context.getString(R.string.download_action_stop),
                    createActionIntent(ACTION_STOP, task.id, 2)
                )
            }
            DownloadStatus.PAUSED, DownloadStatus.PAUSED_UNMOUNTED -> {
                builder.addAction(
                    android.R.drawable.ic_media_play,
                    context.getString(R.string.download_action_resume),
                    createActionIntent(ACTION_RESUME, task.id, 3)
                )
                builder.addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    context.getString(R.string.download_action_stop),
                    createActionIntent(ACTION_STOP, task.id, 4)
                )
                builder.addAction(
                    android.R.drawable.ic_menu_delete,
                    context.getString(R.string.download_action_remove),
                    createActionIntent(ACTION_REMOVE, task.id, 5)
                )
            }
            DownloadStatus.STOPPED, DownloadStatus.FAILED -> {
                builder.addAction(
                    android.R.drawable.ic_media_play,
                    context.getString(R.string.download_action_resume),
                    createActionIntent(ACTION_RESUME, task.id, 6)
                )
                builder.addAction(
                    android.R.drawable.ic_menu_delete,
                    context.getString(R.string.download_action_remove),
                    createActionIntent(ACTION_REMOVE, task.id, 7)
                )
            }
            DownloadStatus.COMPLETED -> {
                builder.addAction(
                    android.R.drawable.ic_menu_delete,
                    context.getString(R.string.download_action_remove),
                    createActionIntent(ACTION_REMOVE, task.id, 8)
                )
            }
        }

        runCatching {
            notificationManager.notify(notificationIdFor(task.id), builder.build())
        }
    }

    fun cancel(taskId: String) {
        runCatching {
            notificationManager.cancel(notificationIdFor(taskId))
        }
    }

    private fun createOpenAppIntent(taskId: String): PendingIntent? {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            notificationIdFor(taskId),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createActionIntent(action: String, taskId: String, requestCodeOffset: Int): PendingIntent {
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

    companion object {
        const val CHANNEL_ID = "artsong_downloads"
        const val ACTION_PAUSE = "com.example.artsong.download.ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.artsong.download.ACTION_RESUME"
        const val ACTION_STOP = "com.example.artsong.download.ACTION_STOP"
        const val ACTION_REMOVE = "com.example.artsong.download.ACTION_REMOVE"
        const val EXTRA_TASK_ID = "extra_download_task_id"

        fun notificationIdFor(taskId: String): Int =
            10_000 + (taskId.hashCode() and 0x0FFF_FFFF)
    }
}
