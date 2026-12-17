package com.thapp.gamebooster.ui.tools

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.engine.CompatibilityEngine
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState
import com.thapp.gamebooster.core.operation.OperationId
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelOrchestrator
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelState
import com.thapp.gamebooster.monitor.overlay.OverlayService
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ToolStatusBadge(
    @param:StringRes val labelRes: Int,
    val tone: PillTone,
    val arg1: Int? = null,
    val arg2: Int? = null,
)

data class ToolsUiState(
    val statuses: Map<AppRoute, ToolStatusBadge> = emptyMap(),
) : UiState

sealed interface ToolsIntent : UiIntent {
    data object Refresh : ToolsIntent
}

sealed interface ToolsEffect : UiEffect

@HiltViewModel
class ToolsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val adbTunnel: AdbTunnelOrchestrator,
    private val compatibilityEngine: CompatibilityEngine,
    private val dispatcherProvider: DispatcherProvider,
) : MviViewModel<ToolsUiState, ToolsIntent, ToolsEffect>(ToolsUiState()) {

    private var adbReady: Boolean = false
    private var overlayRunning: Boolean = false
    private var grantedPermissions: Int = 0
    private var totalPermissions: Int = PERMISSION_TOTAL_COUNT
    private var supportedFeatures: Int? = null

    init {
        viewModelScope.launch {
            adbTunnel.state.collectLatest { state ->
                adbReady = state is AdbTunnelState.Ready || state is AdbTunnelState.VipGrace
                publishStatuses()
            }
        }
        viewModelScope.launch {
            OverlayService.status.collectLatest { status ->
                overlayRunning = status.running
                publishStatuses()
            }
        }
        refresh()
    }

    override fun onIntent(intent: ToolsIntent) {
        if (intent is ToolsIntent.Refresh) refresh()
    }

    private fun refresh() {
        viewModelScope.launch {
            val permissionsCount = withContext(dispatcherProvider.io) { countGrantedPermissions() }
            grantedPermissions = permissionsCount
            publishStatuses()
            val report = runCatching { withContext(
                dispatcherProvider.io
            ) { compatibilityEngine.evaluateCompatibility() } }
                .getOrNull()
            supportedFeatures = report?.supportedFeatureCount
            publishStatuses()
        }
    }

    private fun publishStatuses() {
        val catalogCount = OperationId.entries.count { it != OperationId.GLOBAL_RESTORE }
        val statuses = buildMap {
            put(
                AppRoute.Adb,
                ToolStatusBadge(
                    labelRes = if (adbReady) R.string.tool_status_adb_ready else R.string.tool_status_adb_idle,
                    tone = if (adbReady) PillTone.Emerald else PillTone.Neutral,
                ),
            )
            put(
                AppRoute.Monitor,
                ToolStatusBadge(
                    labelRes = if (overlayRunning) {
                        R.string.tool_status_overlay_on
                    } else {
                        R.string.tool_status_overlay_off
                    },
                    tone = if (overlayRunning) PillTone.Emerald else PillTone.Neutral,
                ),
            )
            put(
                AppRoute.Catalog,
                ToolStatusBadge(
                    labelRes = R.string.tool_status_catalog_count,
                    tone = PillTone.Sky,
                    arg1 = catalogCount,
                ),
            )
            put(
                AppRoute.Diagnostics,
                ToolStatusBadge(
                    labelRes = if (supportedFeatures != null) {
                        R.string.tool_status_system_ready
                    } else {
                        R.string.home_step_pending
                    },
                    tone = if (supportedFeatures != null) PillTone.Sky else PillTone.Amber,
                ),
            )
            put(
                AppRoute.Permissions,
                ToolStatusBadge(
                    labelRes = R.string.tool_status_permissions_count,
                    tone = if (grantedPermissions == totalPermissions) PillTone.Emerald else PillTone.Amber,
                    arg1 = grantedPermissions,
                    arg2 = totalPermissions,
                ),
            )
            put(
                AppRoute.Daemon,
                ToolStatusBadge(
                    labelRes = R.string.daemon_tools_badge,
                    tone = PillTone.Sky,
                ),
            )
        }
        setState { copy(statuses = statuses) }
    }

    private fun countGrantedPermissions(): Int {
        var granted = 0
        if (Settings.canDrawOverlays(context)) granted++
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val usageMode = appOps?.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        if (usageMode == AppOpsManager.MODE_ALLOWED) granted++
        if (runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(false)) {
            granted++
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm?.isNotificationPolicyAccessGranted == true) granted++
        val pm = context.getSystemService(PowerManager::class.java)
        val ignoringBattery = runCatching { pm?.isIgnoringBatteryOptimizations(context.packageName) }
            .getOrNull() == true
        if (ignoringBattery) granted++
        return granted
    }

    private companion object {
        const val PERMISSION_TOTAL_COUNT = 5
    }
}
