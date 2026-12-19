@file:OptIn(UnstableApi::class)

package de.kairos.mobile.downloads

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Scheduler
import de.kairos.mobile.R

/**
 * Media3-Vordergrunddienst für zuverlässige Offline-Downloads inkl. Fortschrittsbenachrichtigung
 * und automatischer Wiederaufnahme über [PlatformScheduler].
 */
class KairosDownloadService : DownloadService(
    FOREGROUND_NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    R.string.download_channel_name,
    R.string.download_channel_desc
) {
    private var notificationHelper: DownloadNotificationHelper? = null

    override fun getDownloadManager(): DownloadManager =
        KairosDownloadHub.get(this).downloadManager

    override fun getScheduler(): Scheduler? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            PlatformScheduler(this, JOB_ID)
        } else {
            null
        }

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int
    ): Notification {
        val helper = notificationHelper ?: DownloadNotificationHelper(this, CHANNEL_ID).also {
            notificationHelper = it
        }
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            intent.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val hub = KairosDownloadHub.get(this)
        val activeMessage = downloads
            .firstOrNull { it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_QUEUED }
            ?.let { dl ->
                hub.findEntry(dl.request.id)?.metadata?.let { meta ->
                    if (!meta.subtitle.isNullOrBlank()) "${meta.title} · ${meta.subtitle}" else meta.title
                }
            }
        return helper.buildProgressNotification(
            this,
            R.drawable.ic_download_notification,
            contentIntent,
            activeMessage,
            downloads,
            notMetRequirements
        )
    }

    companion object {
        const val CHANNEL_ID = "kairos_downloads"
        private const val FOREGROUND_NOTIFICATION_ID = 4101
        private const val JOB_ID = 4102
    }
}
