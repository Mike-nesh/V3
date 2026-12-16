@file:OptIn(ExperimentalLayoutApi::class)

package com.thapp.gamebooster.ui.network

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.net.AppNetPolicy
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianExpandableRow
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSearchBar
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianStateKind
import com.thapp.gamebooster.ui.design.components.ObsidianStateView
import com.thapp.gamebooster.ui.design.components.ObsidianStepper
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

/** Pestaña Apps: política de red por aplicación (Bloquear / Limitar / Permitir / Bypass). */
internal fun LazyGridScope.appsTab(
    apps: NetworkContract.AppsState,
    session: NetworkContract.SessionState,
    onIntent: (NetworkContract.Intent) -> Unit,
    onClearAllRequested: () -> Unit,
) {
    val displayed = apps.displayedApps
    fullSpanItem(key = "apps_header") {
        ObsidianSectionHeader(
            title = stringResource(R.string.p6_vpn_apps_section_title),
            subtitle = stringResource(R.string.p6_vpn_apps_showing_count, displayed.size, apps.configuredCapturedCount),
        )
    }
    apps.statusMessage?.let { message ->
        fullSpanItem(key = "apps_status") { ObsidianBanner(message) }
    }
    fullSpanItem(key = "apps_search") {
        ObsidianSearchBar(
            query = apps.searchQuery,
            onQueryChange = { onIntent(NetworkContract.Intent.UpdateSearch(it)) },
            placeholder = stringResource(R.string.settings_whitelist_search),
            onClear = { onIntent(NetworkContract.Intent.UpdateSearch("")) },
        )
    }
    fullSpanItem(key = "apps_filters") { AppFilters(apps, onIntent) }
    if (apps.requestedBlockCount > 0) {
        fullSpanItem(key = "apps_clear_blocks") {
            ObsidianListRow(
                title = stringResource(R.string.vpn_clear_all_blocks),
                leadingIcon = ObsidianIcon.Delete,
                enabled = !apps.savingRules,
                onClick = onClearAllRequested,
                titleMaxLines = 3,
            )
        }
    }
    if (apps.isLoading || displayed.isEmpty()) {
        fullSpanItem(key = "apps_state") {
            val filtered = apps.searchQuery.isNotBlank() || apps.filter != AppPolicyFilter.ALL
            AppsEmptyState(apps.isLoading, filtered, onIntent)
        }
        return
    }
    items(displayed, key = { it.packageName }) { app ->
        AppPolicyItem(
            app = app,
            session = session,
            editable = !apps.savingRules,
            rateDraft = apps.rateDrafts[app.packageName],
            onIntent = onIntent,
        )
    }
}

@Composable
private fun AppFilters(apps: NetworkContract.AppsState, onIntent: (NetworkContract.Intent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    val userCount = apps.allApps.count { !it.isSystem }
    val groups = listOf(
        NetworkAppTab.USER to stringResource(R.string.vpn_user_apps_tab, userCount),
        NetworkAppTab.SYSTEM to stringResource(R.string.vpn_system_apps_tab, apps.allApps.size - userCount),
    )
    Column(verticalArrangement = Arrangement.spacedBy(dimens.Space4)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            groups.forEach { (tab, label) ->
                ObsidianFilterChip(label, apps.selectedTab == tab, { onIntent(NetworkContract.Intent.SelectTab(tab)) })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            AppPolicyFilter.entries.forEach { filter ->
                ObsidianFilterChip(
                    label = stringResource(filter.labelRes),
                    selected = apps.filter == filter,
                    onClick = { onIntent(NetworkContract.Intent.SelectFilter(filter)) },
                )
            }
        }
    }
}

@Composable
private fun AppsEmptyState(loading: Boolean, filtered: Boolean, onIntent: (NetworkContract.Intent) -> Unit) {
    ObsidianStateView(
        kind = if (loading) ObsidianStateKind.Loading else ObsidianStateKind.Empty,
        title = stringResource(R.string.net_tab_apps),
        message = stringResource(if (loading) R.string.settings_whitelist_loading else R.string.p6_vpn_no_apps_match),
        primaryActionLabel = when {
            loading -> null
            filtered -> stringResource(R.string.net_apps_clear_filters)
            else -> stringResource(R.string.ui_refresh_library)
        },
        onPrimaryAction = when {
            loading -> null
            filtered -> {
                {
                    onIntent(NetworkContract.Intent.UpdateSearch(""))
                    onIntent(NetworkContract.Intent.SelectFilter(AppPolicyFilter.ALL))
                }
            }
            else -> ({ onIntent(NetworkContract.Intent.RefreshApps) })
        },
    )
}

@Composable
private fun AppPolicyItem(
    app: NetworkApp,
    session: NetworkContract.SessionState,
    editable: Boolean,
    rateDraft: Int?,
    onIntent: (NetworkContract.Intent) -> Unit,
) {
    var expanded by rememberSaveable(app.packageName) { mutableStateOf(false) }
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), contentPadding = ObsidianTheme.dimens.Space4) {
        ObsidianExpandableRow(
            title = app.label,
            subtitle = app.packageName,
            expanded = expanded,
            onExpandedChange = { expanded = it },
            badge = { ObsidianPill(stringResource(app.policy.labelRes), tone = app.policy.tone) },
        ) {
            PolicyControls(app, session, editable, rateDraft, onIntent)
        }
    }
}

@Composable
private fun PolicyControls(
    app: NetworkApp,
    session: NetworkContract.SessionState,
    editable: Boolean,
    rateDraft: Int?,
    onIntent: (NetworkContract.Intent) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
        if (!app.blockEligible) {
            ObsidianBanner(stringResource(R.string.vpn_block_scope_not_supported), tone = BannerTone.Caution)
            return@Column
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            POLICY_ORDER.forEach { policy ->
                ObsidianFilterChip(
                    label = stringResource(policy.labelRes),
                    selected = app.policy == policy,
                    onClick = { onIntent(NetworkContract.Intent.SetAppPolicy(app.packageName, policy)) },
                    enabled = editable,
                )
            }
        }
        Text(
            text = stringResource(policyDetailRes(app.policy, session)),
            style = ObsidianTheme.typography.bodySmall,
            color = ObsidianTheme.colors.TextSecondary,
        )
        if (app.sharedUidPackageCount > 1) {
            Text(
                text = stringResource(R.string.vpn_shared_uid_note, app.sharedUidPackageCount),
                style = ObsidianTheme.typography.bodySmall,
                color = ObsidianTheme.colors.TextSecondary,
            )
        }
        if (app.policy == AppNetPolicy.THROTTLE) {
            ObsidianStepper(
                value = rateDraft ?: app.rateKibPerSecond,
                onValueChange = { onIntent(NetworkContract.Intent.SetThrottleRate(app.packageName, it)) },
                label = stringResource(R.string.vpn_hybrid_rate_label),
                unit = stringResource(R.string.net_unit_kib_per_second),
                min = NetworkApp.MIN_RATE_KIB,
                max = NetworkApp.MAX_RATE_KIB,
                step = NetworkApp.RATE_STEP_KIB,
                enabled = editable,
            )
        }
    }
}

private val POLICY_ORDER = listOf(AppNetPolicy.BLOCK, AppNetPolicy.THROTTLE, AppNetPolicy.ALLOW, AppNetPolicy.BYPASS)

private val AppNetPolicy.labelRes: Int
    get() = when (this) {
        AppNetPolicy.BLOCK -> R.string.vpn_hybrid_block_switch
        AppNetPolicy.THROTTLE -> R.string.vpn_hybrid_mode_throttle
        AppNetPolicy.ALLOW -> R.string.vpn_hybrid_mode_allow
        AppNetPolicy.BYPASS -> R.string.vpn_hybrid_mode_bypass
    }

private val AppNetPolicy.tone: PillTone
    get() = when (this) {
        AppNetPolicy.BLOCK -> PillTone.Crimson
        AppNetPolicy.THROTTLE -> PillTone.Amber
        AppNetPolicy.ALLOW -> PillTone.Emerald
        AppNetPolicy.BYPASS -> PillTone.Neutral
    }

private fun policyDetailRes(policy: AppNetPolicy, session: NetworkContract.SessionState): Int = when (policy) {
    AppNetPolicy.BYPASS -> R.string.vpn_hybrid_mode_bypass_detail
    AppNetPolicy.ALLOW -> when {
        session.hybridRunning -> R.string.vpn_hybrid_hybrid_allow
        session.hybridCertified == true -> R.string.vpn_hybrid_mode_allow_certified
        else -> R.string.vpn_hybrid_mode_allow_detail
    }
    AppNetPolicy.THROTTLE -> when {
        session.vpnActive && session.bandwidthShapingAvailable -> R.string.vpn_hybrid_hybrid_throttle
        session.hybridCertified == true -> R.string.vpn_hybrid_mode_throttle_certified
        else -> R.string.vpn_hybrid_mode_throttle_detail
    }
    AppNetPolicy.BLOCK -> R.string.vpn_hybrid_mode_block_detail
}
