package com.uoai.captions.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.uoai.captions.MainActivity
import com.uoai.captions.R
import com.uoai.captions.UoaiCaptionsApplication
import com.uoai.captions.feature.export.ExportOrchestrator
import com.uoai.captions.feature.processing.CaptionPipelineOrchestrator
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Background Foreground Service keeping long-running local transcription and burned-in MP4
 * export alive when the screen locks or the user switches apps (BRD §20.3 / System Design §6.3).
 * Never displays Bearer tokens or sensitive dialogue in notifications.
 */
@AndroidEntryPoint
class CaptionJobForegroundService : Service() {

    @Inject
    lateinit var orchestrator: CaptionPipelineOrchestrator

    @Inject
    lateinit var exportOrchestrator: ExportOrchestrator

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                orchestrator.cancelActiveJob()
                exportOrchestrator.cancelActiveExport()
                shutdownService(startId)
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                shutdownService(startId)
                return START_NOT_STICKY
            }
            ACTION_UPDATE, null -> {
                val title = intent?.getStringExtra(EXTRA_TITLE)?.ifBlank { "UOAI Captions" } ?: "UOAI Captions"
                val detail = intent?.getStringExtra(EXTRA_DETAIL)?.ifBlank { "Processing video locally..." }
                    ?: "Processing video locally..."
                val notification = buildNotification(title, detail)
                promoteToForeground(notification)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        super.onTimeout(startId)
        orchestrator.cancelActiveJob()
        exportOrchestrator.cancelActiveExport()
        shutdownService(startId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        orchestrator.cancelActiveJob()
        exportOrchestrator.cancelActiveExport()
        shutdownService(startId)
    }

    private fun shutdownService(startId: Int) {
        lastNotifyTimeMs = 0L
        lastNotifiedTitle = ""
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14 (API 34) does not define FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING.
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(title: String, detail: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = Intent(this, CaptionJobForegroundService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, UoaiCaptionsApplication.CHANNEL_JOBS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Cancel", cancelPendingIntent)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 4108
        private const val ACTION_UPDATE = "com.uoai.captions.action.UPDATE_JOB"
        private const val ACTION_STOP = "com.uoai.captions.action.STOP_JOB"
        private const val ACTION_CANCEL = "com.uoai.captions.action.CANCEL_JOB"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_DETAIL = "extra_detail"
        private const val EXTRA_IS_EXPORT = "extra_is_export"

        private var lastNotifyTimeMs: Long = 0L
        private var lastNotifiedTitle: String = ""

        fun updateState(
            context: Context,
            running: Boolean,
            title: String,
            detail: String,
            isExport: Boolean = false,
        ) {
            runCatching {
                if (running) {
                    val now = System.currentTimeMillis()
                    if (title == lastNotifiedTitle && now - lastNotifyTimeMs < 1_000L) {
                        return
                    }
                    lastNotifyTimeMs = now
                    lastNotifiedTitle = title
                    val intent = Intent(context, CaptionJobForegroundService::class.java).apply {
                        action = ACTION_UPDATE
                        putExtra(EXTRA_TITLE, title)
                        putExtra(EXTRA_DETAIL, detail)
                        putExtra(EXTRA_IS_EXPORT, isExport)
                    }
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    lastNotifyTimeMs = 0L
                    lastNotifiedTitle = ""
                    val intent = Intent(context, CaptionJobForegroundService::class.java).apply {
                        action = ACTION_STOP
                    }
                    context.startService(intent)
                }
            }
        }
    }
}
