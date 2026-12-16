package com.thapp.gamebooster.ui.monitoring

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.monitor.overlay.OverlayConfig
import com.thapp.gamebooster.monitor.overlay.OverlayConfigStore
import com.thapp.gamebooster.monitor.overlay.OverlayCorner
import com.thapp.gamebooster.monitor.overlay.OverlayPermissionHelper
import com.thapp.gamebooster.monitor.overlay.OverlayService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val OVERLAY_COLOR_ICE = 0xFFE8EAED.toInt()
internal const val OVERLAY_COLOR_GREEN = 0xFF00E676.toInt()
internal const val OVERLAY_COLOR_CYAN = 0xFF00E5FF.toInt()
internal const val OVERLAY_COLOR_AMBER = 0xFFFFB300.toInt()

internal enum class OverlayMetricField { FPS, BATTERY, MEMORY, TEMPERATURE, NETWORK }

internal data class OverlayUiState(
    val hasPermission: Boolean = false,
    val running: Boolean = false,
    val starting: Boolean = false,
    val config: OverlayConfig = OverlayConfig.Default,
    val error: String? = null,
)

@HiltViewModel
class OverlayControlViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider,
) : ViewModel() {
    private val store = OverlayConfigStore(context)
    private val mutableState = MutableStateFlow(
        OverlayUiState(
            hasPermission = OverlayPermissionHelper.hasOverlayPermission(context),
            config = store.load(),
        ),
    )
    internal val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            OverlayService.status.collectLatest { status ->
                val stored = withContext(dispatchers.io) { store.load() }
                mutableState.update {
                    it.copy(
                        hasPermission = OverlayPermissionHelper.hasOverlayPermission(context),
                        running = status.running,
                        starting = status.starting,
                        config = status.config ?: stored,
                        error = status.error,
                    )
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val loaded = withContext(dispatchers.io) { store.load() }
            mutableState.update {
                it.copy(
                    hasPermission = OverlayPermissionHelper.hasOverlayPermission(context),
                    config = if (it.running) it.config else loaded,
                )
            }
        }
    }

    fun toggleRunning(enable: Boolean, onNeedPermission: () -> Unit) {
        if (enable) {
            if (!OverlayPermissionHelper.hasOverlayPermission(context)) {
                mutableState.update { it.copy(hasPermission = false) }
                onNeedPermission()
                return
            }
            val cfg = mutableState.value.config.let {
                if (it.hasAnyVisibleField) it else it.copy(showFps = true)
            }
            OverlayService.start(context, cfg)
        } else {
            OverlayService.stop(context)
        }
    }

    fun selectCorner(corner: OverlayCorner) = mutateConfig { copy(corner = corner) }

    internal fun toggleMetric(field: OverlayMetricField) = mutateConfig {
        val toggled = when (field) {
            OverlayMetricField.FPS -> copy(showFps = !showFps)
            OverlayMetricField.BATTERY -> copy(showBattery = !showBattery)
            OverlayMetricField.MEMORY -> copy(showMemory = !showMemory)
            OverlayMetricField.TEMPERATURE -> copy(showTemperature = !showTemperature)
            OverlayMetricField.NETWORK -> copy(showNetwork = !showNetwork)
        }
        if (toggled.hasAnyVisibleField) toggled else this
    }

    fun selectInterval(millis: Long) = mutateConfig { copy(updateIntervalMillis = millis) }

    fun selectTextSize(sp: Float) = mutateConfig { copy(textSizeSp = sp) }

    fun selectTextColor(argb: Int) = mutateConfig { copy(textColorArgb = argb) }

    private fun mutateConfig(transform: OverlayConfig.() -> OverlayConfig) {
        val next = mutableState.value.config.transform().sanitized()
        if (next == mutableState.value.config) return
        viewModelScope.launch {
            val saved = withContext(dispatchers.io) {
                OverlayService.saveCorner(context, next.corner)
                store.save(next)
            }
            if (!saved) {
                mutableState.update {
                    it.copy(
                        error = context.getString(
                            R.string.actions_message_could_not_save_the_overlay_configuration_29,
                        ),
                    )
                }
                return@launch
            }
            mutableState.update { it.copy(config = next, error = null) }
            if (OverlayService.status.value.running) {
                OverlayService.updateConfig(context, next)
            }
        }
    }
}
