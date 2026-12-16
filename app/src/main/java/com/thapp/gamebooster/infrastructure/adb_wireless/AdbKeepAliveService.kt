package com.thapp.gamebooster.infrastructure.adb_wireless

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
import androidx.core.content.ContextCompat
import com.thapp.gamebooster.MainActivity
import com.thapp.gamebooster.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Lightweight foreground service keeping the verified wireless ADB tunnel and
 * native daemon connection alive while the user minimizes the app or plays a game,
 * preventing Android/One UI background cgroup freezing from resetting local sockets.
 */
@AndroidEntryPoint
class AdbKeepAliveService : Service() {
    @Inject lateinit var adbTunnel: AdbTunnelOrchestrator
    @Inject lateinit var daemon: DaemonProcessLauncher

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var foregroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALL -> {
                scope.launch {
                    runCatching { daemon.shutdownByUserAction(true) }
                    runCatching { adbTunnel.disconnect() }
                    stopForegroundAndSelf(startId)
                }
                return START_NOT_STICKY
            }
            ACTION_STOP_SERVICE -> {
                stopForegroundAndSelf(startId)
                return START_NOT_STICKY
            }
            else -> {
                if (!promoteForeground()) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        if (foregroundStarted) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            foregroundStarted = false
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun stopForegroundAndSelf(startId: Int) {
        if (foregroundStarted) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            foregroundStarted = false
        }
        stopSelfResult(startId)
    }

    private fun promoteForeground(): Boolean = try {
        ensureNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
        true
    } catch (_: Exception) {
        foregroundStarted = false
        false
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.adb_keepalive_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, AdbKeepAliveService::class.java).setAction(ACTION_STOP_ALL)
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.adb_keepalive_notif_title))
            .setContentText(getString(R.string.adb_keepalive_notif_body))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.adb_keepalive_notif_stop), stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "gamebooster_adb_keepalive"
        private const val NOTIFICATION_ID = 4308
        private const val ACTION_START = "com.thapp.gamebooster.adb.KEEPALIVE_START"
        private const val ACTION_STOP_SERVICE = "com.thapp.gamebooster.adb.KEEPALIVE_STOP_SERVICE"
        private const val ACTION_STOP_ALL = "com.thapp.gamebooster.adb.KEEPALIVE_STOP_ALL"

        fun start(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, AdbKeepAliveService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(appContext, intent) }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, AdbKeepAliveService::class.java).setAction(ACTION_STOP_SERVICE)
            runCatching { appContext.stopService(intent) }
        }
    }
}
