package com.thapp.gamebooster.ui.settings.sections

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.BuildConfig
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

@Composable
fun AboutSection() {
    val version = stringResource(
        R.string.settings_version_value,
        BuildConfig.VERSION_NAME,
        BuildConfig.VERSION_CODE,
    )
    ObsidianPanel(
        modifier = Modifier.fillMaxWidth(),
        tone = PanelTone.Surface,
        contentPadding = ObsidianTheme.dimens.Space4,
    ) {
        ObsidianListRow(
            title = stringResource(R.string.app_name),
            subtitle = stringResource(R.string.settings_version),
            leadingIcon = ObsidianIcon.Info,
            trailing = ObsidianTrailing.Value(version),
        )
    }
}
