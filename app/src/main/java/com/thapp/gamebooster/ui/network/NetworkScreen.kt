package com.thapp.gamebooster.ui.network

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.oem.OemBackgroundGuide
import com.thapp.gamebooster.ui.design.components.ObsidianDialog
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute
import kotlinx.coroutines.flow.StateFlow

@Composable
@Suppress("FunctionNaming", "LongMethod", "LongParameterList")
internal fun NetworkScreen(
    state: NetworkContract.State,
    liveTraffic: StateFlow<NetworkContract.LiveTraffic>,
    onSessionIntent: (NetworkContract.Intent) -> Unit,
    onAppsIntent: (NetworkContract.Intent) -> Unit,
    onDnsIntent: (NetworkContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val session = state.session
    var disclosure by rememberSaveable { mutableStateOf<NetworkDisclosure?>(null) }
    var clearConfirmation by rememberSaveable { mutableStateOf(false) }

    NetworkConfirmations(
        disclosure = disclosure,
        confirmClear = clearConfirmation,
        onDismissDisclosure = { disclosure = null },
        onConfirmDisclosure = { target ->
            disclosure = null
            onSessionIntent(
                when (target) {
                    NetworkDisclosure.MASTER -> NetworkContract.Intent.ToggleMasterVpn(true)
                    NetworkDisclosure.PERMISSION -> NetworkContract.Intent.RequestVpnPermission
                },
            )
        },
        onDismissClear = { clearConfirmation = false },
        onConfirmClear = {
            clearConfirmation = false
            onAppsIntent(NetworkContract.Intent.ClearAllBlocks)
        },
    )

    val needsBackgroundGuide = remember { OemBackgroundGuide.needsBackgroundGuide() }
    ObsidianScreenFeed {
        fullSpanItem(key = "network_tabs") { NetworkTabSelector(session.selectedTab, onSessionIntent) }
        when (session.selectedTab) {
            NetworkTab.FIREWALL -> firewallTab(
                session = session,
                apps = state.apps,
                liveTraffic = liveTraffic,
                onIntent = onSessionIntent,
                onRequestStart = { disclosure = NetworkDisclosure.MASTER },
                onRequestPermission = { disclosure = NetworkDisclosure.PERMISSION },
                onOpenBackgroundSettings = if (needsBackgroundGuide) {
                    { onNavigate(AppRoute.Permissions) }
                } else {
                    null
                },
            )
            NetworkTab.APPS -> appsTab(state.apps, session, onAppsIntent) { clearConfirmation = true }
            NetworkTab.DNS -> dnsTab(state.privateDns, session, onDnsIntent, onNavigate)
        }
    }
}

@Composable
private fun NetworkTabSelector(selected: NetworkTab, onIntent: (NetworkContract.Intent) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
        NetworkTab.entries.forEach { tab ->
            ObsidianFilterChip(
                label = stringResource(
                    when (tab) {
                        NetworkTab.FIREWALL -> R.string.net_tab_firewall
                        NetworkTab.APPS -> R.string.net_tab_apps
                        NetworkTab.DNS -> R.string.lib_pill_dns
                    },
                ),
                selected = selected == tab,
                onClick = { onIntent(NetworkContract.Intent.SelectNetworkTab(tab)) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

internal enum class NetworkDisclosure { MASTER, PERMISSION }

@Composable
@Suppress("LongParameterList")
private fun NetworkConfirmations(
    disclosure: NetworkDisclosure?,
    confirmClear: Boolean,
    onDismissDisclosure: () -> Unit,
    onConfirmDisclosure: (NetworkDisclosure) -> Unit,
    onDismissClear: () -> Unit,
    onConfirmClear: () -> Unit,
) {
    disclosure?.let { target ->
        ObsidianDialog(
            title = stringResource(R.string.vpn_local_disclosure_title),
            message = stringResource(R.string.vpn_local_disclosure_body),
            confirmLabel = stringResource(R.string.vpn_local_disclosure_continue),
            onConfirm = { onConfirmDisclosure(target) },
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = onDismissDisclosure,
        )
    }
    if (confirmClear) {
        ObsidianDialog(
            title = stringResource(R.string.vpn_clear_all_confirm_title),
            message = stringResource(R.string.vpn_clear_all_confirm_body),
            confirmLabel = stringResource(R.string.vpn_clear_all_confirm_action),
            onConfirm = onConfirmClear,
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = onDismissClear,
            destructive = true,
        )
    }
}
