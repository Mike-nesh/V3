package com.thapp.gamebooster.infrastructure.services

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.thapp.gamebooster.MainActivity
import com.thapp.gamebooster.R
import com.thapp.gamebooster.session.GameSessionService
import com.thapp.gamebooster.presentation.EXTRA_DESTINATION
import com.thapp.gamebooster.presentation.ExternalDestination

class GameBoostTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val available = isSessionServiceAvailable()
        val active = available && GameSessionService.isSessionActive
        tile.label = getString(
            when {
                !available -> R.string.quick_tile_unavailable
                active -> R.string.quick_tile_active
                else -> R.string.quick_tile_inactive
            },
        )
        tile.icon = Icon.createWithResource(this, R.mipmap.ic_launcher)
        tile.state = when {
            !available -> Tile.STATE_UNAVAILABLE
            active -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_DESTINATION, ExternalDestination.HOME.name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                2004,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {

            launchLegacy(intent)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun launchLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    @Suppress("DEPRECATION")
    private fun isSessionServiceAvailable(): Boolean = runCatching {
        packageManager.getServiceInfo(
            ComponentName(this, GameSessionService::class.java),
            0,
        ).enabled
    }.getOrDefault(false)
}
