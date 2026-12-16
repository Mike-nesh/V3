package com.thapp.gamebooster.monitor.overlay

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.thapp.gamebooster.MainActivity
import com.thapp.gamebooster.R
import com.thapp.gamebooster.infrastructure.notifications.NotificationAction
import com.thapp.gamebooster.infrastructure.notifications.NotificationTemplate
import com.thapp.gamebooster.presentation.EXTRA_DESTINATION
import com.thapp.gamebooster.presentation.ExternalDestination
import com.thapp.gamebooster.monitor.overlay.OverlayService.Companion.ACTION_STOP
import com.thapp.gamebooster.monitor.overlay.OverlayService.Companion.CHANNEL_ID

internal fun OverlayService.buildNotification(): Notification {
    val contentIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).putExtra(
            EXTRA_DESTINATION,
            ExternalDestination.MONITOR.name,
        ),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val stopIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    return NotificationTemplate.build(
        context = this,
        channelId = CHANNEL_ID,
        title = getString(R.string.overlay_notification_title),
        text = getString(R.string.overlay_notification_text),
        contentIntent = contentIntent,
        actions = listOf(NotificationAction(0, getString(R.string.overlay_notification_stop), stopIntent)),
        ongoing = true,
        silent = true,
        priority = NotificationCompat.PRIORITY_LOW,
    )
}
