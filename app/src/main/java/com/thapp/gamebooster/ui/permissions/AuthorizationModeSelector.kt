@file:OptIn(ExperimentalLayoutApi::class)

package com.thapp.gamebooster.ui.permissions

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.report.CompatibilityFormatter
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

@Composable
internal fun PermissionsAuthorizationModeSelector(
    selected: AuthorizationMode,
    enabled: Boolean,
    onSelect: (AuthorizationMode) -> Unit,
) {
    val context = LocalContext.current
    val formatter = remember(context) { CompatibilityFormatter(context) }
    val dimens = ObsidianTheme.dimens
    val shellMode = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        AuthorizationMode.SHELL_LEGACY
    } else {
        AuthorizationMode.SHELL_TLS
    }

    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.settings_exec_active_mode),
                subtitle = stringResource(R.string.gb2_mode_explanation),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
                verticalArrangement = Arrangement.spacedBy(dimens.Space8),
            ) {
                listOf(AuthorizationMode.NORMAL, shellMode, AuthorizationMode.ROOT_DIRECT).forEach { mode ->
                    ObsidianFilterChip(
                        label = formatter.authorizationMode(mode),
                        selected = selected == mode,
                        onClick = { onSelect(mode) },
                        enabled = enabled,
                    )
                }
            }
        }
    }
}
