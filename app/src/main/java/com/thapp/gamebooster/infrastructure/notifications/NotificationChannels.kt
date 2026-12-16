package com.thapp.gamebooster.infrastructure.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import com.thapp.gamebooster.R

/** The only registry for notification channels created by GameBooster. */
object NotificationChannels {
    const val ADB_PAIRING = "gamebooster_adb_pairing"
    const val VPN = "gb_vpn_channel"
    const val OVERLAY = "gamebooster_overlay"
    const val BREAK_REMINDERS = "gamebooster_break_reminders"
    const val GAME_SESSION = "gamebooster_session"

    private data class Definition(
        val id: String,
        @StringRes val name: Int,
        @StringRes val description: Int? = null,
        val importance: Int,
        val showBadge: Boolean = false,
    )

    private val definitions = listOf(
        Definition(ADB_PAIRING, R.string.adb_notif_channel_name, R.string.adb_notif_channel_desc,
            NotificationManager.IMPORTANCE_HIGH),
        Definition(VPN, R.string.vpn_title, importance = NotificationManager.IMPORTANCE_LOW),
        Definition(OVERLAY, R.string.overlay_notification_title,
            R.string.overlay_notification_channel_description, NotificationManager.IMPORTANCE_LOW),
        Definition(BREAK_REMINDERS, R.string.settings_cat_break_reminders,
            importance = NotificationManager.IMPORTANCE_DEFAULT),
        Definition(GAME_SESSION, R.string.service_message_gamebooster_session_active_6,
            importance = NotificationManager.IMPORTANCE_LOW),
    ).associateBy(Definition::id)

    fun ensure(context: Context, channelId: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val definition = definitions[channelId] ?: return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(channelId) != null) return
        val channel = NotificationChannel(
            channelId,
            context.getString(definition.name),
            definition.importance,
        ).apply {
            definition.description?.let { description = context.getString(it) }
            setShowBadge(definition.showBadge)
        }
        manager.createNotificationChannel(channel)
    }
}
