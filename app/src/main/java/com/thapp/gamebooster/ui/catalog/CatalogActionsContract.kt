package com.thapp.gamebooster.ui.catalog

import androidx.annotation.StringRes
import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.session.profile.DEFAULT_PROFILE_PACKAGE_NAME

/**
 * Contrato transitorio que sustituye a `WorkspaceContract` (borrado en la Fase 09). Solo conserva lo que
 * siguen usando Catalogo, Monitor y Permisos; la Fase 13 lo reemplaza por el catalogo unificado.
 */
object CatalogActionsContract {
    enum class FpsUnavailable { NO_GAME, NEEDS_PRIVILEGE, MEASURING }

    data class LiveMetrics(
        val liveTempCelsius: Float? = null,
        val liveRamFreeMb: Long? = null,
        val liveRamUsedPercent: Int? = null,
        val liveCpuTempC: Float? = null,
        val liveGpuTempC: Float? = null,
        val sensorsNeedPrivilege: Boolean = false,
        @param:StringRes val thermalStatusRes: Int? = null,
        val liveBatteryPercent: Int? = null,
        val batteryCharging: Boolean = false,
        val liveFps: Int? = null,
        val fpsUnavailable: FpsUnavailable = FpsUnavailable.NO_GAME,
        val pingMillis: Long? = null,
        val pingFailed: Boolean = false,
    )

    data class State(
        val packageName: String = DEFAULT_PROFILE_PACKAGE_NAME,
        val gameLabel: String = "",
        val activeAuthorizationMode: AuthorizationMode = AuthorizationMode.NORMAL,
        val shellReady: Boolean = false,
        val rootReady: Boolean = false,
        val vipUnlocked: Boolean = false,
        val vipRemainingFormatted: String = "",
        val supportedRefreshRates: List<Int> = emptyList(),
        val refreshNumbersInEffect: Set<Int> = emptySet(),
        val autoShieldEnabled: Boolean = false,
        val focusEnabled: Boolean = false,
        val isWorking: Boolean = false,
        val workingActionNumber: Int? = null,
        val hasActiveSnapshot: Boolean = false,
        val statusMessage: String = "",
        val actionReportsByNumber: Map<Int, OperationReport> = emptyMap(),
        val activeActionNumbers: Set<Int> = emptySet(),
        val releasedActionNumbers: Set<Int> = emptySet(),
        val reports: List<OperationReport> = emptyList(),
    ) : UiState {
        val activatedNumbers: Set<Int>
            get() = activeActionNumbers + actionReportsByNumber
                .filter { (number, report) -> report.isCurrentlyApplied && number !in releasedActionNumbers }
                .keys

        fun withRecovery(active: Set<Int>, pending: Boolean): State {
            val released = if (hasActiveSnapshot && !pending) {
                actionReportsByNumber.keys
            } else {
                activeActionNumbers - active
            }
            return copy(
                activeActionNumbers = active,
                releasedActionNumbers = releasedActionNumbers + released - active,
                hasActiveSnapshot = pending,
            )
        }
    }

    sealed interface Intent : UiIntent {
        data class SelectAuthorizationMode(val mode: AuthorizationMode) : Intent
        data class ExecuteCatalogAction(
            val actionNumber: Int,
            val value: String? = null,
            val manualConfirmed: Boolean = false,
        ) : Intent
        data class TurnOffAction(val actionNumber: Int) : Intent
        data class SetAutoShield(val enabled: Boolean) : Intent
        data class SetFocus(val enabled: Boolean) : Intent
    }

    sealed interface Effect : UiEffect
}
