@file:Suppress("TooGenericExceptionCaught")

package com.thapp.gamebooster.ui.session

import android.os.SystemClock
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.monitor.overlay.OverlayPermissionHelper
import com.thapp.gamebooster.session.profile.GameProfile
import com.thapp.gamebooster.ui.session.SessionHubContract.SessionMode
import kotlin.math.round
import kotlinx.coroutines.CancellationException

private const val AUTH_REFRESH_INTERVAL_MILLIS = 15_000L

internal suspend fun SessionHubViewModel.loadInitialState() {
    val rates = tuning.supportedRates().map { round(it).toInt() }.distinct()
    val autoShield = gameExtras.autoShieldEnabled
    val focus = gameExtras.focusEnabled
    setState { copy(session = session.copy(autoShield = autoShield, focus = focus, supportedRefreshRates = rates)) }
    refreshPermissions()
}

internal fun SessionHubViewModel.refreshPermissions() {
    val overlay = OverlayPermissionHelper.hasOverlayPermission(context)
    val usageAccess = usage.hasUsageAccess()
    setState {
        copy(onboarding = onboarding.copy(hasOverlayPermission = overlay, hasUsagePermission = usageAccess))
    }
}

/** Autorizacion, VIP, telemetria y permisos. Un fallo solo marca `readError`; nunca bloquea la pantalla. */
internal suspend fun SessionHubViewModel.refreshStatus() {
    if (currentState.optimize.running) return
    try {
        val now = SystemClock.elapsedRealtime()
        val sessionActive = currentState.session.sessionActive
        val mode = tuning.selectedMode
        val authDue = !sessionActive && now - lastAuthRefreshAt >= AUTH_REFRESH_INTERVAL_MILLIS
        if (lastAuthRefreshAt == 0L || authDue) {
            val auth = authorization.refresh(probeRoot = mode == AuthorizationMode.ROOT_DIRECT)
            lastAuthRefreshAt = now
            setState {
                copy(session = session.copy(rootReady = auth.isRootAvailable, shellReady = auth.isShellAvailable))
            }
        }
        val vipUnlocked = vip.refreshFromMemoryClock().isUnlocked
        val update = sampler.sample(sessionActive, mode)
        setState {
            copy(
                session = session.copy(mode = SessionMode.from(mode), vipUnlocked = vipUnlocked),
                telemetry = update(telemetry),
            )
        }
        refreshPermissions()
        actions.expireTimedActions()
        refreshActiveActions()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        val failed = sampler.failed(error)
        setState { copy(telemetry = failed(telemetry)) }
    }
}

internal suspend fun SessionHubViewModel.refreshPing() {
    val busy = currentState.optimize.running || currentState.session.sessionActive
    if (busy) return
    val update = sampler.ping()
    setState { copy(telemetry = update(telemetry)) }
}

internal suspend fun SessionHubViewModel.refreshActiveActions() {
    val active = actions.activeActionNumbers(currentState.session.packageName)
    val pending = coordinator.hasPendingRecovery()
    if (!currentState.isWorking && REFRESH_OPERATION_HZ.keys.none { it in active }) {
        displayEngine.requestRefreshRate(null)
    }
    val requested = displayEngine.requestedRefreshRateHz.value
    val applied = REFRESH_OPERATION_HZ.firstNotNullOfOrNull { (number, hz) ->
        val target = if (number == CUSTOM_REFRESH_NUMBER) requested ?: hz else hz
        target.takeIf { number in active && displayEngine.isRefreshRateActive(it) }
    }?.let { round(it).toInt() }
    setState {
        copy(session = session.copy(refreshRateHz = applied), optimize = optimize.copy(hasPendingRecovery = pending))
    }
}

internal suspend fun SessionHubViewModel.onProfileSelected(profile: GameProfile) {
    val exempt = neverOptimize.isExempt(profile.packageName)
    setState {
        val changed = session.packageName != profile.packageName
        val clear = changed && !optimize.running
        copy(
            session = session.copy(
                packageName = profile.packageName,
                gameLabel = profile.displayName,
                neverOptimize = exempt,
            ),
            optimize = if (clear) {
                optimize.copy(steps = emptyList(), report = null, notes = emptyList())
            } else {
                optimize
            },
        )
    }
    refreshActiveActions()
}
