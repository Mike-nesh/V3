package com.thapp.gamebooster.ui.permissions

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.privileged.AuthorizationChannelPolicy.PreferredChannel
import com.thapp.gamebooster.ui.catalog.CatalogActionsContract
import com.thapp.gamebooster.ui.design.components.LocalWindowLayout
import com.thapp.gamebooster.ui.design.components.ObsidianHero
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.WindowLayoutClass
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.components.sectionHeader
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

private const val EXPANDED_COLUMNS = 2

@Composable
fun PermissionsRoute(
    onNavigate: (AppRoute) -> Unit,
    onOpenSystemSettings: (PermissionId) -> Unit,
    actionsState: CatalogActionsContract.State,
    onSelectMode: (AuthorizationMode) -> Unit,
    viewModel: PermissionsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onIntent(PermissionsIntent.Refresh)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEffect.collect { effect ->
            when (effect) {
                is PermissionsEffect.LaunchSystemSettings -> onOpenSystemSettings(effect.permissionId)
                is PermissionsEffect.ShowMessage ->
                    Toast.makeText(context, context.getString(effect.messageRes), Toast.LENGTH_LONG).show()
            }
        }
    }

    PermissionsScreen(
        uiState = uiState,
        actionsState = actionsState,
        onSelectMode = onSelectMode,
        onSelectPreferredChannel = { viewModel.onIntent(PermissionsIntent.SelectPreferredChannel(it)) },
        onOpenSystemSettings = { viewModel.onIntent(PermissionsIntent.OpenSystemSettings(it)) },
        onNavigate = onNavigate,
    )
}

@Composable
@Suppress("LongParameterList")
fun PermissionsScreen(
    uiState: PermissionsUiState,
    actionsState: CatalogActionsContract.State,
    onSelectMode: (AuthorizationMode) -> Unit,
    onSelectPreferredChannel: (PreferredChannel) -> Unit,
    onOpenSystemSettings: (PermissionId) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val columns = if (LocalWindowLayout.current == WindowLayoutClass.Expanded) EXPANDED_COLUMNS else 1
    val batteryPermission = uiState.items.firstOrNull { it.id == PermissionId.BATTERY_OPTIMIZATION }
    val allGranted = uiState.items.isNotEmpty() &&
        uiState.items.all { it.status == PermissionStatus.GRANTED }
    val androidTitle = stringResource(R.string.perm_ui_section_android)
    val advancedTitle = stringResource(R.string.perm_ui_section_advanced)
    val advancedSubtitle = stringResource(R.string.perm_ui_section_advanced_subtitle)

    ObsidianScreenFeed(columns = columns) {
        fullSpanItem(key = "hero") {
            ObsidianHero(
                title = stringResource(R.string.shell_title_permissions),
                subtitle = stringResource(R.string.ui_action_enable_the_access_required_by_the_features_8e7602),
                statusLabel = stringResource(R.string.ui_action_you_are_in_control_3021ec),
                statusTone = if (allGranted) PillTone.Emerald else PillTone.Sky,
            )
        }
        fullSpanItem(key = "summary") { PermissionSummary(uiState, onNavigate, showOwnerLink = false) }
        fullSpanItem(key = "mode_selector") {
            PermissionsAuthorizationModeSelector(
                selected = actionsState.activeAuthorizationMode,
                enabled = !actionsState.isWorking,
                onSelect = onSelectMode,
            )
        }
        fullSpanItem(key = "preferred_channel") {
            PermissionsPreferredChannelSelector(
                selected = uiState.preferredChannel,
                enabled = !uiState.channelBusy,
                onSelect = onSelectPreferredChannel,
            )
        }
        sectionHeader(
            key = "android_heading",
            title = androidTitle,
        )
        items(
            uiState.items.filter { it.id != PermissionId.BATTERY_OPTIMIZATION },
            key = { it.id },
        ) { PermissionRow(it, onOpenSystemSettings) }
        item(key = "assist") { PermissionsAssistiveControlsCard(onOpenSystemSettings) }
        batteryPermission?.let { permission ->
            item(key = "oem_keep_alive") { PermissionsOemKeepAliveSection(permission, onOpenSystemSettings) }
        }
        sectionHeader(
            key = "advanced_heading",
            title = advancedTitle,
            subtitle = advancedSubtitle,
        )
        item(key = "root_connection") { PermissionsRootAuthorizationCard() }
        fullSpanItem(key = "adb_connection") { PermissionsAdbAssistantLink(onNavigate) }
    }
}

@Composable
private fun PermissionsAdbAssistantLink(onNavigate: (AppRoute) -> Unit) {
    ObsidianPanel(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = ObsidianTheme.dimens.Space4,
    ) {
        ObsidianListRow(
            title = stringResource(R.string.common_open_adb),
            leadingIcon = ObsidianIcon.Adb,
            trailing = ObsidianTrailing.Chevron,
            onClick = { onNavigate(AppRoute.Adb) },
        )
    }
}
