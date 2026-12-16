package com.thapp.gamebooster.ui.diagnostics

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.report.CompatibilityFormatter
import com.thapp.gamebooster.domain.models.compat.FeatureAvailability
import com.thapp.gamebooster.domain.models.compat.FeatureSupport
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSearchBar
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

internal enum class DiagnosticsMatrixFilter(@param:StringRes val labelRes: Int) {
    ALL(R.string.diagnostic_all),
    SUPPORTED(R.string.diagnostic_supported),
    SHELL(R.string.diagnostic_shell),
    ROOT(R.string.diagnostic_root),
    SPECIAL_PERMISSION(R.string.diagnostic_pending),
}

internal fun filterDiagnosticsFeatures(
    features: List<FeatureAvailability>,
    selected: DiagnosticsMatrixFilter,
    searchQuery: String,
    formatter: CompatibilityFormatter,
): List<FeatureAvailability> {
    val trimmed = searchQuery.trim()
    return features.filter { item ->
        filterMatches(selected, item.support) && (
            trimmed.isEmpty() ||
                formatter.featureName(item.featureId).contains(trimmed, ignoreCase = true) ||
                item.reason.contains(trimmed, ignoreCase = true)
            )
    }
}

@Suppress("LongParameterList")
internal fun LazyGridScope.diagnosticsMatrixSection(
    filtered: List<FeatureAvailability>,
    selected: DiagnosticsMatrixFilter,
    onSelectFilter: (DiagnosticsMatrixFilter) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    formatter: CompatibilityFormatter,
    onNavigate: (AppRoute) -> Unit,
) {
    fullSpanItem(key = "diagnostics_matrix_controls") {
        DiagnosticsMatrixControls(
            selected = selected,
            onSelectFilter = onSelectFilter,
            searchQuery = searchQuery,
            onSearchQueryChange = onSearchQueryChange,
        )
    }
    if (filtered.isEmpty()) {
        fullSpanItem(key = "diagnostics_matrix_empty") {
            ObsidianBanner(
                message = stringResource(R.string.ui_action_no_checks_in_this_category_68696b),
                tone = BannerTone.Info,
            )
        }
    } else {
        items(filtered, key = { "diagnostics_feature_${it.featureId.name}" }) { item ->
            DiagnosticsFeatureRow(
                item = item,
                title = formatter.featureName(item.featureId),
                onNavigate = onNavigate,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiagnosticsMatrixControls(
    selected: DiagnosticsMatrixFilter,
    onSelectFilter: (DiagnosticsMatrixFilter) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.ui_action_compatibility_checks_87d270),
                subtitle = stringResource(R.string.ui_action_device_readings_are_indicative_each_settin_e96e8b),
            )
            ObsidianSearchBar(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                placeholder = stringResource(R.string.p6_diag_search_checks),
                onClear = { onSearchQueryChange("") },
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
                verticalArrangement = Arrangement.spacedBy(dimens.Space8),
            ) {
                DiagnosticsMatrixFilter.entries.forEach { filter ->
                    ObsidianFilterChip(
                        label = stringResource(filter.labelRes),
                        selected = selected == filter,
                        onClick = { onSelectFilter(filter) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsFeatureRow(
    item: FeatureAvailability,
    title: String,
    onNavigate: (AppRoute) -> Unit,
) {
    val destination = when (item.support) {
        FeatureSupport.REQUIRES_SHELL -> AppRoute.Adb
        FeatureSupport.REQUIRES_ROOT -> AppRoute.Permissions
        else -> null
    }
    val panelTone = when (item.support) {
        FeatureSupport.REQUIRES_SHELL, FeatureSupport.REQUIRES_ROOT -> PanelTone.Caution
        else -> PanelTone.Surface
    }
    val status = item.support.statusBadge()
    val colors = ObsidianTheme.colors
    val typography = ObsidianTheme.typography
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = panelTone) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
            ObsidianPill(
                label = stringResource(status.labelRes),
                tone = status.tone,
                icon = status.icon,
            )
            Text(text = title, style = typography.titleMedium, color = colors.TextPrimary)
            Text(text = item.reason, style = typography.bodyMedium, color = colors.TextSecondary)
            Text(
                text = stringResource(R.string.export_message_verification_1_s_24, item.verificationMethod),
                style = typography.bodySmall,
                color = colors.TextMuted,
            )
            destination?.let { route ->
                ObsidianButton(
                    label = stringResource(R.string.diagnostic_resolve),
                    onClick = { onNavigate(route) },
                    variant = ButtonVariant.Tonal,
                    icon = if (route == AppRoute.Adb) ObsidianIcon.Adb else ObsidianIcon.Permissions,
                )
            }
        }
    }
}

private class FeatureStatusBadge(
    @param:StringRes val labelRes: Int,
    val tone: PillTone,
    val icon: ObsidianIcon,
)

private fun FeatureSupport.statusBadge(): FeatureStatusBadge = when (this) {
    FeatureSupport.SUPPORTED -> FeatureStatusBadge(
        R.string.diagnostic_supported,
        PillTone.Emerald,
        ObsidianIcon.Check,
    )
    FeatureSupport.REQUIRES_SHELL -> FeatureStatusBadge(
        R.string.diagnostic_requires_shell,
        PillTone.Amber,
        ObsidianIcon.Adb,
    )
    FeatureSupport.REQUIRES_ROOT -> FeatureStatusBadge(
        R.string.diagnostic_requires_root,
        PillTone.Crimson,
        ObsidianIcon.Lock,
    )
    FeatureSupport.OEM_ONLY -> FeatureStatusBadge(
        R.string.diagnostic_oem_only,
        PillTone.Amber,
        ObsidianIcon.Info,
    )
    FeatureSupport.NOT_SUPPORTED -> FeatureStatusBadge(
        R.string.diagnostic_unsupported,
        PillTone.Crimson,
        ObsidianIcon.Error,
    )
    FeatureSupport.UNVERIFIED -> FeatureStatusBadge(
        R.string.diagnostic_unverified,
        PillTone.Neutral,
        ObsidianIcon.Warning,
    )
}

private fun filterMatches(filter: DiagnosticsMatrixFilter, support: FeatureSupport): Boolean = when (filter) {
    DiagnosticsMatrixFilter.ALL -> true
    DiagnosticsMatrixFilter.SUPPORTED -> support == FeatureSupport.SUPPORTED
    DiagnosticsMatrixFilter.SHELL -> support == FeatureSupport.REQUIRES_SHELL
    DiagnosticsMatrixFilter.ROOT -> support == FeatureSupport.REQUIRES_ROOT
    DiagnosticsMatrixFilter.SPECIAL_PERMISSION ->
        support == FeatureSupport.OEM_ONLY || support == FeatureSupport.UNVERIFIED
}
