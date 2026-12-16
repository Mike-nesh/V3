package com.thapp.gamebooster.ui.permissions

import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.privileged.AuthorizationChannelPolicy.PreferredChannel

enum class PermissionId {
    OVERLAY,
    USAGE_ACCESS,
    DO_NOT_DISTURB,
    NOTIFICATIONS,
    BATTERY_OPTIMIZATION,
    ACCESSIBILITY,
}

enum class PermissionStatus {
    GRANTED,
    NOT_GRANTED,
    NOT_AVAILABLE,
    REQUIRES_USER_ACTION,
}

data class PermissionUiModel(
    val id: PermissionId,
    val titleRes: Int,
    val descriptionRes: Int,
    val status: PermissionStatus,
    val canOpenSystemSettings: Boolean,
)

data class PermissionsUiState(
    val items: List<PermissionUiModel> = emptyList(),
    val authMode: AuthorizationMode = AuthorizationMode.NORMAL,
    val rootAvailable: Boolean = false,
    val adbAvailable: Boolean = false,
    val preferredChannel: PreferredChannel = PreferredChannel.AUTO,
    val channelBusy: Boolean = false,
) : UiState

sealed interface PermissionsIntent : UiIntent {
    data object Refresh : PermissionsIntent
    data class OpenSystemSettings(val permissionId: PermissionId) : PermissionsIntent
    data class SelectPreferredChannel(val channel: PreferredChannel) : PermissionsIntent
}

sealed interface PermissionsEffect : UiEffect {
    data class LaunchSystemSettings(val permissionId: PermissionId) : PermissionsEffect
    data class ShowMessage(val messageRes: Int) : PermissionsEffect
}
