package com.thapp.gamebooster.ui.daemon

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.vip.VipManager
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.infrastructure.adb_wireless.DaemonProcessLauncher
import com.thapp.gamebooster.infrastructure.adb_wireless.MasterDaemonStart
import com.thapp.gamebooster.privileged.AuthorizationManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

@HiltViewModel
class DaemonStatusViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val daemon: DaemonProcessLauncher,
    authorization: AuthorizationManager,
    private val vipManager: VipManager,
) : MviViewModel<DaemonStatusState, DaemonStatusIntent, DaemonStatusEffect>(
    DaemonStatusState(
        status = context.getString(R.string.adb_daemon_status_unverified),
        vipUnlocked = vipManager.vipState.value.isUnlocked,
    ),
) {

    init {
        viewModelScope.launch {
            vipManager.vipState.collect { vip ->
                setState { copy(vipUnlocked = vip.isUnlocked) }
            }
        }
        viewModelScope.launch {
            var wasAdbConnected = false
            authorization.state.collect { auth ->
                val isAdbConnected = auth.isShellLegacyAvailable || auth.isShellTlsAvailable
                setState {
                    copy(
                        adbConnected = isAdbConnected,
                        rootAvailable = auth.isRootAvailable,
                    )
                }
                if (isAdbConnected && !wasAdbConnected) {
                    refreshDaemonStatusQuietly()
                }
                wasAdbConnected = isAdbConnected
            }
        }
        refreshDaemonStatusQuietly()
    }

    private fun refreshDaemonStatusQuietly() {
        viewModelScope.launch {
            val running = runCatching { daemon.isRunning() }.getOrDefault(false)
            if (running) {
                val liveStatus = runCatching { daemon.status() }.getOrNull()
                if (!liveStatus.isNullOrBlank()) {
                    setState { copy(status = liveStatus) }
                }
            } else if (daemon.isAdbDaemonDesired() && currentState.adbConnected &&
                vipManager.isVipEffectiveAfterRestore()
            ) {
                val restored = runCatching { daemon.ensureDesiredAdbDaemonRunning() }.getOrDefault(false)
                if (restored) {
                    val liveStatus = runCatching { daemon.status() }.getOrNull()
                    if (!liveStatus.isNullOrBlank()) {
                        setState { copy(status = liveStatus) }
                    }
                }
            }
        }
    }

    override fun onIntent(intent: DaemonStatusIntent) {
        when (intent) {
            DaemonStatusIntent.Inspect -> inspectDaemon()
            DaemonStatusIntent.InspectProtocol -> inspectProtocol()
            is DaemonStatusIntent.AskConfirmation -> {
                val requiresVip = intent.action != DaemonConfirmation.STOP
                if (requiresVip && !vipManager.isVipEffectiveForCurrentSession) {
                    setState { copy(status = context.getString(R.string.daemon_vip_required_status)) }
                } else {
                    setState { copy(pendingConfirmation = intent.action) }
                }
            }
            DaemonStatusIntent.DismissConfirmation -> setState { copy(pendingConfirmation = null) }
            DaemonStatusIntent.ConfirmAction -> confirmAction()
        }
    }

    private fun inspectDaemon() = launchWork {
        val status = daemon.status()
        setState { copy(status = status) }
    }

    private fun inspectProtocol() = launchWork {
        val status = try {
            daemon.inspectGbmdProtocol()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            context.getString(R.string.adb_daemon_status_gbmd_unavailable, error.javaClass.simpleName)
        }
        setState { copy(status = status) }
    }

    private fun confirmAction() {
        if (currentState.working) return
        val action = currentState.pendingConfirmation ?: return
        setState { copy(pendingConfirmation = null) }
        launchWork {
            if (action != DaemonConfirmation.STOP && !vipManager.isVipEffectiveAfterRestore()) {
                setState { copy(status = context.getString(R.string.daemon_vip_required_status)) }
                return@launchWork
            }
            val message = try {
                when (action) {
                    DaemonConfirmation.ROOT_START -> {
                        setState { copy(status = context.getString(R.string.adb_daemon_status_verifying_root)) }
                        startMessage(
                            daemon.installAndStartByUserAction(true),
                            R.string.adb_daemon_status_spawned_root,
                            R.string.adb_daemon_status_failed_root,
                        )
                    }
                    DaemonConfirmation.ADB_START -> {
                        setState { copy(status = context.getString(R.string.adb_daemon_status_verifying_adb)) }
                        startMessage(
                            daemon.installAndStartViaAdbByUserAction(true),
                            R.string.adb_daemon_status_spawned_adb,
                            R.string.adb_daemon_status_failed_adb,
                        )
                    }
                    DaemonConfirmation.STOP -> context.getString(
                        if (daemon.shutdownByUserAction(true)) R.string.adb_daemon_status_stopped
                        else R.string.adb_daemon_status_stop_failed,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                context.getString(R.string.adb_daemon_status_error, error.message ?: error.javaClass.simpleName)
            }
            setState { copy(status = message) }
        }
    }

    private fun startMessage(result: MasterDaemonStart, spawned: Int, failed: Int): String = when (result) {
        MasterDaemonStart.ConsentRequired -> context.getString(R.string.adb_daemon_status_consent)
        MasterDaemonStart.BinaryMissing -> context.getString(R.string.adb_daemon_status_missing)
        MasterDaemonStart.BinaryUntrusted -> context.getString(R.string.adb_daemon_status_untrusted)
        is MasterDaemonStart.Spawned -> context.getString(spawned, result.details)
        is MasterDaemonStart.Failure -> context.getString(failed, result.reason)
    }

    private fun launchWork(block: suspend () -> Unit) {
        if (currentState.working) return
        viewModelScope.launch {
            setState { copy(working = true) }
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                setState {
                    copy(status = context.getString(R.string.adb_daemon_status_error, error.message.orEmpty()))
                }
            } catch (error: Exception) {
                setState {
                    copy(status = context.getString(R.string.adb_daemon_status_error, error.message.orEmpty()))
                }
            } finally {
                setState { copy(working = false) }
            }
        }
    }
}
