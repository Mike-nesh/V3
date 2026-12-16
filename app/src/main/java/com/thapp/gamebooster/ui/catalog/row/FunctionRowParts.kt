package com.thapp.gamebooster.ui.catalog.row

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.result.AppError
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.core.result.VerificationStatus
import com.thapp.gamebooster.ui.catalog.CatalogActionItem
import com.thapp.gamebooster.ui.catalog.CatalogOption
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianExpandableRow
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianIconButton
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.labelResource
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val EXPANDED_ROTATION = 180f

@Suppress("LongParameterList")
@Composable
internal fun CatalogFunctionRowBase(
    item: CatalogActionItem,
    spec: FunctionRowUiSpec,
    environment: FunctionRowEnvironment,
    kind: FunctionRowKind,
    expanded: Boolean,
    actions: CatalogFunctionRowActions,
    modifier: Modifier = Modifier,
) {
    val dimens = ObsidianTheme.dimens
    val motion = ObsidianTheme.motion
    ObsidianPanel(
        modifier = modifier.fillMaxWidth(),
        tone = if (spec.active) PanelTone.Accent else PanelTone.Surface,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            CatalogFunctionMetaBar(item = item, spec = spec, expanded = expanded, onExpand = actions.onExpand)
            when (kind) {
                FunctionRowKind.SWITCH,
                FunctionRowKind.VALUE -> CatalogFunctionToggleRow(item, spec, environment, actions)
                FunctionRowKind.ACTION -> CatalogFunctionActionRow(item, spec, environment, actions)
                FunctionRowKind.INFORMATIONAL -> CatalogFunctionInfoRow(item, spec, actions)
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(motion.standard()) + fadeIn(motion.standard()),
                exit = shrinkVertically(motion.standard()) + fadeOut(motion.standard()),
            ) {
                CatalogFunctionRowDetails(item = item, spec = spec, environment = environment, actions = actions)
            }
        }
    }
}

@Composable
private fun CatalogFunctionMetaBar(
    item: CatalogActionItem,
    spec: FunctionRowUiSpec,
    expanded: Boolean,
    onExpand: () -> Unit,
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) EXPANDED_ROTATION else 0f,
        animationSpec = ObsidianTheme.motion.standard(),
        label = "catalogRowExpand",
    )
    val statusTone = when {
        spec.active -> PillTone.Emerald
        spec.locked || spec.reason != null -> PillTone.Amber
        else -> PillTone.Neutral
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ObsidianPill(label = stringResource(item.level.labelRes), tone = spec.levelTone)
        ObsidianPill(label = spec.statusText, tone = statusTone)
        Spacer(modifier = Modifier.weight(1f))
        ObsidianIconButton(
            icon = ObsidianIcon.ExpandMore,
            contentDescription = stringResource(
                if (expanded) R.string.adb_ui_step_collapse else R.string.adb_ui_step_expand,
            ),
            onClick = onExpand,
            modifier = Modifier.rotate(rotation),
        )
    }
}

@Composable
private fun CatalogFunctionToggleRow(
    item: CatalogActionItem,
    spec: FunctionRowUiSpec,
    environment: FunctionRowEnvironment,
    actions: CatalogFunctionRowActions,
) {
    if (environment.working) {
        CatalogFunctionWorkingRow(item = item, onExpand = actions.onExpand)
        return
    }
    ObsidianListRow(
        title = item.title,
        subtitle = item.category,
        trailing = ObsidianTrailing.Switch(
            checked = spec.active,
            onCheckedChange = { checked ->
                if (!checked && spec.active) actions.callbacks.onTurnOff() else actions.onActivate()
            },
        ),
        enabled = !environment.isWorking && (spec.active || (item.blockReason == null && !spec.locked)),
    )
}

@Composable
private fun CatalogFunctionActionRow(
    item: CatalogActionItem,
    spec: FunctionRowUiSpec,
    environment: FunctionRowEnvironment,
    actions: CatalogFunctionRowActions,
) {
    if (environment.working) {
        CatalogFunctionWorkingRow(item = item, onExpand = actions.onExpand)
        return
    }
    ObsidianListRow(
        title = item.title,
        subtitle = item.category,
        trailing = ObsidianTrailing.Custom {
            ObsidianButton(
                label = stringResource(R.string.workspace_run),
                onClick = actions.onActivate,
                variant = ButtonVariant.Primary,
                icon = ObsidianIcon.Play,
                enabled = !environment.isWorking && item.blockReason == null && !spec.locked,
            )
        },
        onClick = actions.onExpand,
    )
}

@Composable
private fun CatalogFunctionInfoRow(
    item: CatalogActionItem,
    spec: FunctionRowUiSpec,
    actions: CatalogFunctionRowActions,
) {
    val trailing: ObsidianTrailing? = when {
        spec.locked -> ObsidianTrailing.Custom {
            ObsidianButton(
                label = stringResource(R.string.controls_unlock_vip_ad),
                onClick = actions.callbacks.onLockedClick,
                variant = ButtonVariant.Tonal,
                icon = ObsidianIcon.Vip,
            )
        }
        spec.reason != null && item.blockReason == null -> ObsidianTrailing.Custom {
            ObsidianButton(
                label = stringResource(R.string.controls_requirement),
                onClick = actions.callbacks.onResolveRequirement,
                variant = ButtonVariant.Tonal,
                icon = ObsidianIcon.Permissions,
            )
        }
        else -> null
    }
    ObsidianListRow(
        title = item.title,
        subtitle = item.category,
        trailing = trailing,
        onClick = actions.onExpand,
    )
}

@Composable
private fun CatalogFunctionWorkingRow(item: CatalogActionItem, onExpand: () -> Unit) {
    ObsidianListRow(
        title = item.title,
        subtitle = item.category,
        trailing = ObsidianTrailing.Custom {
            ObsidianButton(
                label = stringResource(R.string.controls_working),
                onClick = {},
                variant = ButtonVariant.Tonal,
                enabled = false,
                loading = true,
            )
        },
        onClick = onExpand,
    )
}

@Composable
private fun CatalogFunctionRowDetails(
    item: CatalogActionItem,
    spec: FunctionRowUiSpec,
    environment: FunctionRowEnvironment,
    actions: CatalogFunctionRowActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
        Text(
            text = item.mechanism,
            style = ObsidianTheme.typography.bodySmall,
            color = ObsidianTheme.colors.TextSecondary,
        )
        spec.reason?.let { ObsidianBanner(message = it, tone = BannerTone.Caution) }
        if (spec.locked) {
            ObsidianButton(
                label = stringResource(R.string.controls_unlock_vip_ad),
                onClick = actions.callbacks.onLockedClick,
                variant = ButtonVariant.Tonal,
                icon = ObsidianIcon.Vip,
            )
        }
        if (spec.options.isNotEmpty() && item.blockReason == null && !spec.locked) {
            CatalogFunctionValueOptions(
                options = spec.options,
                report = environment.report,
                active = spec.active,
                isWorking = environment.isWorking,
                onSelect = actions.onSubmit,
            )
        }
        if (spec.reason != null && item.blockReason == null && !spec.locked) {
            ObsidianButton(
                label = stringResource(R.string.controls_requirement),
                onClick = actions.callbacks.onResolveRequirement,
                variant = ButtonVariant.Outline,
                icon = ObsidianIcon.Permissions,
            )
        }
        environment.report?.let { CatalogFunctionReportSection(item.number, it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogFunctionValueOptions(
    options: List<CatalogOption>,
    report: OperationReport?,
    active: Boolean,
    isWorking: Boolean,
    onSelect: (String?) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
        verticalArrangement = Arrangement.spacedBy(dimens.Space4),
    ) {
        options.forEach { option ->
            ObsidianFilterChip(
                label = option.label,
                selected = report?.newState?.contains(option.value) == true && active,
                onClick = { if (!isWorking) onSelect(option.value) },
                enabled = !isWorking,
            )
        }
    }
}

@Composable
private fun CatalogFunctionReportSection(itemNumber: Int, report: OperationReport) {
    var details by rememberSaveable(itemNumber) { mutableStateOf(false) }
    ObsidianBanner(
        message = report.newState,
        tone = if (report.wasVerified) BannerTone.Success else BannerTone.Caution,
    )
    ObsidianExpandableRow(
        title = stringResource(if (details) R.string.ui_hide_result else R.string.ui_show_result),
        expanded = details,
        onExpandedChange = { details = it },
    ) {
        CatalogOperationReportCard(report = report)
    }
}

@Composable
private fun CatalogOperationReportCard(report: OperationReport) {
    val colors = ObsidianTheme.colors
    val typography = ObsidianTheme.typography
    val verificationRes = if (report.execution == OperationReport.ExecutionOutcome.NOT_EXECUTED &&
        report.verification == VerificationStatus.VERIFIED
    ) {
        R.string.screen_no_changes
    } else {
        report.verification.labelResource()
    }
    val statusTone = when {
        report.wasVerified -> PillTone.Emerald
        report.needsUserAttention -> PillTone.Crimson
        else -> PillTone.Neutral
    }
    val executionRes = when (report.execution) {
        OperationReport.ExecutionOutcome.NOT_EXECUTED -> R.string.outcome_not_executed
        OperationReport.ExecutionOutcome.APPLIED -> R.string.outcome_applied
        OperationReport.ExecutionOutcome.PARTIAL -> R.string.outcome_partial
        OperationReport.ExecutionOutcome.FAILED -> R.string.controls_failed
    }
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Elevated) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)) {
            Text(text = report.action, style = typography.titleSmall, color = colors.TextPrimary)
            ObsidianPill(label = stringResource(verificationRes), tone = statusTone)
            Text(
                text = stringResource(R.string.ui_action_method_1_s_7a0202, report.method),
                style = typography.bodySmall,
                color = colors.TextSecondary,
            )
            Text(
                text = stringResource(R.string.ui_action_execution_1_s_2a1e17, stringResource(executionRes)),
                style = typography.bodySmall,
                color = colors.TextSecondary,
            )
            Text(
                text = stringResource(
                    R.string.ui_action_before_1_s_8ea569,
                    report.previousState ?: stringResource(R.string.screen_no_changes),
                ),
                style = typography.bodySmall,
                color = colors.TextPrimary,
            )
            Text(
                text = stringResource(R.string.ui_action_after_1_s_5a11b3, report.newState),
                style = typography.bodySmall,
                color = colors.TextPrimary,
            )
            report.error?.let { error ->
                ObsidianBanner(message = catalogReportErrorText(error), tone = BannerTone.Danger)
            }
        }
    }
}

@Composable
private fun catalogReportErrorText(error: AppError): String = if (error is AppError.InvalidInput) {
    val resource = when (error.field) {
        AppError.RangeField.RESOLUTION_SCALE -> R.string.validation_resolution_scale
        AppError.RangeField.DENSITY_DPI -> R.string.validation_density_dpi
        AppError.RangeField.TARGET_FPS -> R.string.validation_target_fps
        AppError.RangeField.ZRAM_MB -> R.string.validation_zram_mb
    }
    stringResource(resource, error.value, error.minimum, error.maximum)
} else {
    error.message
}
