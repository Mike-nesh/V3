package com.thapp.gamebooster.ui.shell

import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.ads.vip.VipManager
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.legal.LegalConsentRepository
import com.thapp.gamebooster.privileged.AuthorizationManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class ShellViewModel @Inject constructor(
    authorization: AuthorizationManager,
    private val vip: VipManager,
    private val legalConsent: LegalConsentRepository,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<ShellContract.State, ShellContract.Intent, ShellContract.Effect>(
    // Solo lecturas en memoria: nada nativo ni criptografico en el hilo principal.
    initialState = ShellContract.State(
        legal = legalConsent.state.value,
        mode = authorization.currentState().mode.toShellMode(),
        vipActive = vip.vipState.value.isUnlocked,
    ),
) {

    init {
        viewModelScope.launch {
            legalConsent.state.collect { legal -> setState { copy(legal = legal) } }
        }
        viewModelScope.launch {
            authorization.state.collect { auth -> setState { copy(mode = auth.mode.toShellMode()) } }
        }
        viewModelScope.launch {
            vip.vipState.collect { state -> setState { copy(vipActive = state.isUnlocked) } }
        }
        // El reloj VIP es nativo (Rust): se refresca fuera del hilo principal y solo con la UI visible.
        viewModelScope.launch {
            uiSubscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { visible ->
                if (!visible) return@collectLatest
                withContext(dispatchers.default) { vip.awaitInitialRestore() }
                while (true) {
                    delay(VIP_REFRESH_INTERVAL_MS)
                    withContext(dispatchers.default) { vip.refreshFromMemoryClock() }
                }
            }
        }
    }

    override fun onIntent(intent: ShellContract.Intent) {
        when (intent) {
            ShellContract.Intent.AcceptLegalTerms -> legalConsent.acceptCurrentVersion()
        }
    }

    private companion object {
        const val VIP_REFRESH_INTERVAL_MS = 30_000L
    }
}

private fun AuthorizationMode.toShellMode(): ShellContract.Mode = when (this) {
    AuthorizationMode.ROOT_DIRECT -> ShellContract.Mode.Root
    AuthorizationMode.SHELL_LEGACY, AuthorizationMode.SHELL_TLS -> ShellContract.Mode.Adb
    AuthorizationMode.NORMAL, AuthorizationMode.UNAVAILABLE -> ShellContract.Mode.Normal
}
