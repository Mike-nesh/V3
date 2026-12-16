package com.thapp.gamebooster.infrastructure.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.thapp.gamebooster.R

data class NotificationAction(
    val icon: Int,
    val title: CharSequence,
    val intent: PendingIntent,
    val remoteInputs: List<RemoteInput> = emptyList(),
)

/** Applies the shared icon, channel, content and action layout to system notifications. */
object NotificationTemplate {
    fun build(
        context: Context,
        channelId: String,
        title: CharSequence,
        text: CharSequence,
        contentIntent: PendingIntent?,
        actions: List<NotificationAction> = emptyList(),
        ongoing: Boolean = false,
        autoCancel: Boolean = false,
        onlyAlertOnce: Boolean = true,
        silent: Boolean = false,
        priority: Int = NotificationCompat.PRIORITY_DEFAULT,
        visibility: Int = NotificationCompat.VISIBILITY_PRIVATE,
    ): Notification {
        NotificationChannels.ensure(context, channelId)
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(ongoing)
            .setAutoCancel(autoCancel)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setSilent(silent)
            .setPriority(priority)
            .setVisibility(visibility)
        actions.forEach { action ->
            val notificationAction = NotificationCompat.Action.Builder(action.icon, action.title, action.intent)
            action.remoteInputs.forEach { notificationAction.addRemoteInput(it) }
            builder.addAction(notificationAction.build())
        }
        return builder.build()
    }
}
