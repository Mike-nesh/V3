package com.thapp.gamebooster.ui.daemon.commands

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.vip.VipManager
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.infrastructure.ipc.NativeIpcBridge
import com.thapp.gamebooster.infrastructure.ipc.LocalSocketClientAdapter
import com.thapp.gamebooster.privileged.AuthorizationManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

@HiltViewModel
class DaemonCommandsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val socket: LocalSocketClientAdapter,
    authorization: AuthorizationManager,
    private val vipManager: VipManager,
) : MviViewModel<DaemonCommandsState, DaemonCommandsIntent, DaemonCommandsEffect>(
    DaemonCommandsState(vipUnlocked = vipManager.vipState.value.isUnlocked),
) {

    init {
        viewModelScope.launch {
            vipManager.vipState.collect { vip ->
                setState { copy(vipUnlocked = vip.isUnlocked) }
            }
        }
        viewModelScope.launch {
            authorization.state.collect { auth ->
                setState {
                    copy(
                        connected = auth.isShellLegacyAvailable || auth.isShellTlsAvailable || auth.isRootAvailable,
                        rootReady = auth.mode == AuthorizationMode.ROOT_DIRECT && auth.isRootAvailable,
                    )
                }
            }
        }
    }

    override fun onIntent(intent: DaemonCommandsIntent) {
        when (intent) {
            is DaemonCommandsIntent.Send -> send(intent.tool, intent.values)
        }
    }

    private fun send(tool: DaemonTool, values: Map<String, String>) {
        if (currentState.busyId != null) return
        val isControl = tool.opcode == NativeIpcBridge.CONTROL
        when {
            !currentState.vipUnlocked -> {
                publish(tool.id, context.getString(R.string.daemon_vip_required_status))
                return
            }
            !currentState.connected -> {
                publish(tool.id, context.getString(R.string.daemon_connection_required))
                return
            }
            isControl && !currentState.rootReady -> {
                publish(tool.id, context.getString(R.string.daemon_root_required))
                return
            }
        }
        val payload = buildPayload(tool, values)
        if (payload == null) {
            publish(tool.id, context.getString(R.string.daemon_tools_invalid))
            return
        }
        viewModelScope.launch {
            if (!vipManager.isVipEffectiveAfterRestore()) {
                publish(tool.id, context.getString(R.string.daemon_vip_required_status))
                return@launch
            }
            setState { copy(busyId = tool.id) }
            try {
                val result = describe(tool, payload)
                setState { copy(results = results + (tool.id to result)) }
            } finally {
                setState { copy(busyId = null) }
            }
        }
    }

    private suspend fun describe(tool: DaemonTool, payload: String): String = try {
        val reply = socket.sendCommand(tool.subsystemId, tool.opcode, payload)
        when {
            !reply.successful -> context.getString(R.string.daemon_tools_rejected, reply.statusText)
            reply.body.isBlank() -> context.getString(R.string.common_done)
            else -> reply.body
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: IOException) {
        context.getString(R.string.daemon_tools_error, error.javaClass.simpleName)
    } catch (error: IllegalStateException) {
        context.getString(R.string.daemon_tools_error, error.javaClass.simpleName)
    } catch (error: SecurityException) {
        context.getString(R.string.daemon_tools_error, error.javaClass.simpleName)
    } catch (error: IllegalArgumentException) {
        context.getString(R.string.daemon_tools_error, error.javaClass.simpleName)
    }

    private fun publish(id: String, text: String) {
        setState { copy(results = results + (id to text)) }
    }

    private fun buildPayload(tool: DaemonTool, values: Map<String, String>): String? {
        val entered = tool.fields.mapNotNull { field ->
            values[field.key]?.trim()?.takeIf { it.isNotEmpty() }?.let { field.key to it }
        }
        val pairs = tool.fixed + entered
        val clean = pairs.none { (_, value) -> value.any { it == ';' || it == '=' || it.code < SPACE } }
        val payload = pairs.joinToString(";") { (key, value) -> "$key=$value" }
        val fits = payload.toByteArray(Charsets.UTF_8).size <= NativeIpcBridge.MAX_CONTROL_PAYLOAD_BYTES
        return payload.takeIf { pairs.isNotEmpty() && clean && fits }
    }

    private companion object {
        const val SPACE = 0x20
    }
}
