package com.thapp.gamebooster.ui.catalog.row

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.operation.CatalogTextKey
import com.thapp.gamebooster.core.operation.OperationId
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.ui.catalog.ActionLevelFilter
import com.thapp.gamebooster.ui.catalog.CatalogActionItem
import com.thapp.gamebooster.ui.catalog.CatalogOption
import com.thapp.gamebooster.ui.design.components.ObsidianDialog
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.PillTone

private val ONE_SHOT_OPERATIONS = setOf(
    OperationId.WHITELIST_DE_USUARIO_APPS_QUE_NUNCA_SE_TOCAN,
    OperationId.MODO_SOLO_ESTE_JUEGO_SCREEN_PINNING,
    OperationId.MODO_BATERIA_CRITICA_DESACTIVA_BOOSTS_SI_15,
    OperationId.LECTURA_COMPLETA_DE_SENSORES_TERMICOS,
    OperationId.METRICAS_EXACTAS_DE_FRAMETIME_JANK_P95_P99,
    OperationId.LECTURA_REAL_DE_PRIORIDADES_NICE_OOM_SCORE_ADJ,
    OperationId.SNAPSHOT_Y_ROLLBACK_AUTOMATICO_EN_BOOT_EMERGENCY,
    OperationId.AIRPLANE_SETTINGS,
    OperationId.CONNECTION_DIAGNOSTIC,
    OperationId.PERMISSION_DIAGNOSTIC,
    OperationId.GAME_DIAGNOSTIC,
    OperationId.THERMAL_DIAGNOSTIC,
)
private val REFRESH_OPERATIONS = setOf(
    OperationId.FORZAR_120HZ_PEAK_MIN_REFRESH_RATE,
    OperationId.FORZAR_90HZ_EQUILIBRADO,
    OperationId.FORZAR_60HZ_AHORRO_TERMICO,
)
private val SHELL_MODES = setOf(AuthorizationMode.SHELL_LEGACY, AuthorizationMode.SHELL_TLS)

@Immutable
data class FunctionRowEnvironment(
    val report: OperationReport? = null,
    val pendingRecovery: Boolean = false,
    val released: Boolean = false,
    val isWorking: Boolean = false,
    val working: Boolean = false,
    val vipUnlocked: Boolean = true,
    val enabled: Boolean = true,
    val activeMode: AuthorizationMode = AuthorizationMode.NORMAL,
    val rootReady: Boolean = false,
    val shellReady: Boolean = false,
    val supportedRefreshRates: List<Int> = emptyList(),
    val refreshInEffect: Boolean = false,
)

@Immutable
data class FunctionRowCallbacks(
    val onExecute: (String?, Boolean) -> Unit,
    val onTurnOff: () -> Unit = {},
    val onLockedClick: () -> Unit = {},
    val onResolveRequirement: () -> Unit = {},
)

internal data class FunctionRowUiSpec(
    val options: List<CatalogOption>,
    val locked: Boolean,
    val channelReady: Boolean,
    val reason: String?,
    val oneShot: Boolean,
    val active: Boolean,
    val canTurnOff: Boolean,
    val explicitNotice: String?,
    val levelTone: PillTone,
    val statusText: String,
)

internal data class CatalogFunctionRowActions(
    val onExpand: () -> Unit,
    val onActivate: () -> Unit,
    val onSubmit: (String?) -> Unit,
    val callbacks: FunctionRowCallbacks,
)

@Composable
fun FunctionRow(
    item: CatalogActionItem,
    environment: FunctionRowEnvironment,
    callbacks: FunctionRowCallbacks,
    modifier: Modifier = Modifier,
) {
    var editing by rememberSaveable(item.number) { mutableStateOf(false) }
    var confirm by rememberSaveable(item.number) { mutableStateOf(false) }
    var requestedValue by rememberSaveable(item.number) { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable(item.number) { mutableStateOf(false) }
    val spec = rememberRowUiSpec(item, environment)
    val submit: (String?) -> Unit = { value ->
        requestedValue = value
        expanded = true
        editing = false
        if (spec.explicitNotice != null) confirm = true else callbacks.onExecute(value, false)
    }
    val activate = {
        when {
            spec.locked -> callbacks.onLockedClick()
            !environment.enabled || !spec.channelReady -> callbacks.onResolveRequirement()
            spec.options.isNotEmpty() || item.descriptor.inputKind != null -> editing = true
            else -> submit(null)
        }
    }
    if (editing) {
        FunctionValueDialog(item, spec.options, onDismiss = { editing = false }, onSubmit = submit)
    }
    if (confirm) {
        CatalogConfirmActionDialog(
            item = item,
            message = spec.explicitNotice.orEmpty(),
            onConfirm = {
                confirm = false
                callbacks.onExecute(requestedValue, true)
            },
            onDismiss = { confirm = false },
        )
    }
    CatalogFunctionRowBase(
        item = item,
        spec = spec,
        environment = environment,
        kind = resolveRowKind(item, spec, environment),
        expanded = expanded,
        actions = CatalogFunctionRowActions(
            onExpand = { expanded = !expanded },
            onActivate = activate,
            onSubmit = submit,
            callbacks = callbacks,
        ),
        modifier = modifier,
    )
}

@Composable
private fun CatalogConfirmActionDialog(
    item: CatalogActionItem,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    ObsidianDialog(
        title = item.title,
        message = message,
        confirmLabel = stringResource(R.string.controls_activate),
        onConfirm = onConfirm,
        dismissLabel = stringResource(R.string.common_cancel),
        onDismiss = onDismiss,
        destructive = item.level == ActionLevelFilter.ROOT,
        icon = ObsidianIcon.Warning,
    )
}

private fun resolveRowKind(
    item: CatalogActionItem,
    spec: FunctionRowUiSpec,
    environment: FunctionRowEnvironment,
): FunctionRowKind = when {
    spec.locked || (spec.reason != null && !environment.enabled) -> FunctionRowKind.INFORMATIONAL
    spec.oneShot -> FunctionRowKind.ACTION
    spec.options.isNotEmpty() || item.descriptor.inputKind != null -> FunctionRowKind.VALUE
    else -> FunctionRowKind.SWITCH
}

internal enum class FunctionRowKind { SWITCH, VALUE, ACTION, INFORMATIONAL }

@Composable
private fun rememberRowUiSpec(item: CatalogActionItem, environment: FunctionRowEnvironment): FunctionRowUiSpec {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    return remember(item, environment, configuration) { buildRowUiSpec(item, environment, resources) }
}

private fun buildRowUiSpec(
    item: CatalogActionItem,
    env: FunctionRowEnvironment,
    resources: Resources,
): FunctionRowUiSpec {
    val options = if (item.operationId == OperationId.FORZAR_120HZ_PEAK_MIN_REFRESH_RATE &&
        env.supportedRefreshRates.isNotEmpty()
    ) {
        env.supportedRefreshRates.filter { it > 0 }.distinct().sorted().map { CatalogOption(it.toString(), "$it Hz") }
    } else {
        item.options
    }
    val locked = item.descriptor.requiresVip && !env.vipUnlocked
    val channelReady = isChannelReady(item.level, env)
    val oneShot = item.operationId in ONE_SHOT_OPERATIONS ||
        item.descriptor.manualWarning == CatalogTextKey.ONE_SHOT_CONFIRM_WARNING_268
    val reportApplied = !env.released && env.report?.isCurrentlyApplied == true
    val refreshOperation = item.operationId in REFRESH_OPERATIONS
    val active = !oneShot && (env.pendingRecovery || (item.blockReason == null && reportApplied &&
        (!refreshOperation || env.refreshInEffect)))
    val reason = resolveRequirementReason(item, env, channelReady, resources)
    val label = resources.getString(statusLabelRes(env, locked, reason != null, active, oneShot))
    val notice = if (item.operationId == OperationId.BLOQUEAR_NOTIFICACIONES_DE_APPS_NO_JUEGO) {
        resources.getString(R.string.phase3_notification_irreversible_warning)
    } else {
        item.manualWarning
    }
    val levelTone = when (item.level) {
        ActionLevelFilter.NORMAL -> PillTone.Emerald
        ActionLevelFilter.ROOT -> PillTone.Crimson
        else -> PillTone.Sky
    }
    return FunctionRowUiSpec(
        options = options,
        locked = locked,
        channelReady = channelReady,
        reason = reason,
        oneShot = oneShot,
        active = active,
        canTurnOff = env.pendingRecovery,
        explicitNotice = notice,
        levelTone = levelTone,
        statusText = label,
    )
}

private fun resolveRequirementReason(
    item: CatalogActionItem,
    env: FunctionRowEnvironment,
    channelReady: Boolean,
    resources: Resources,
): String? = when {
    item.blockReason != null -> item.blockReason
    !env.enabled -> resources.getString(R.string.screen_requires_game)
    !channelReady -> resources.getString(
        if (item.level == ActionLevelFilter.ROOT) {
            R.string.diagnostic_requires_root
        } else {
            R.string.screen_requires_verified_shell_or_root
        },
    )
    else -> null
}

@StringRes
private fun statusLabelRes(
    env: FunctionRowEnvironment,
    locked: Boolean,
    hasReason: Boolean,
    active: Boolean,
    oneShot: Boolean,
): Int = when {
    env.working -> R.string.controls_working
    active -> R.string.common_on
    locked -> R.string.screen_requires_vip
    hasReason -> R.string.controls_requirement
    oneShot && env.report?.wasVerified == true -> R.string.outcome_applied
    env.report?.needsUserAttention == true -> R.string.controls_failed
    else -> R.string.common_off
}

private fun isChannelReady(level: ActionLevelFilter, env: FunctionRowEnvironment): Boolean = when (level) {
    ActionLevelFilter.ROOT -> env.activeMode == AuthorizationMode.ROOT_DIRECT && env.rootReady
    ActionLevelFilter.SHELL -> (env.activeMode == AuthorizationMode.ROOT_DIRECT && env.rootReady) ||
        (env.activeMode in SHELL_MODES && env.shellReady)
    else -> true
}
