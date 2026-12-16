package com.thapp.gamebooster.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianSheet
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val GPL_V2_URL = "https://www.gnu.org/licenses/old-licenses/gpl-2.0.html"

@Composable
internal fun SettingsLicensesSheet(onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    val typography = ObsidianTheme.typography

    ObsidianSheet(
        title = stringResource(R.string.settings_licenses_title),
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Text(
            text = stringResource(R.string.settings_licenses_intro),
            style = typography.bodyMedium,
            color = colors.TextSecondary,
        )
        ObsidianBanner(
            message = stringResource(R.string.settings_licenses_no_paid_note),
            tone = BannerTone.Success,
        )
        ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Elevated) {
            Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
                ObsidianSectionHeader(title = stringResource(R.string.settings_licenses_gpl_title))
                ObsidianPill(
                    label = stringResource(R.string.settings_licenses_gpl_pill),
                    tone = PillTone.Sky,
                    icon = ObsidianIcon.Info,
                )
                Text(
                    text = stringResource(R.string.settings_licenses_gpl_body),
                    style = typography.bodySmall,
                    color = colors.TextPrimary,
                )
                ObsidianButton(
                    label = stringResource(R.string.settings_licenses_gpl_open_url),
                    onClick = { runCatching { uriHandler.openUri(GPL_V2_URL) } },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Tonal,
                    icon = ObsidianIcon.Info,
                )
            }
        }
        ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Surface) {
            Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
                ObsidianSectionHeader(title = stringResource(R.string.settings_licenses_permissive_title))
                Text(
                    text = stringResource(R.string.settings_licenses_permissive_body),
                    style = typography.bodySmall,
                    color = colors.TextSecondary,
                )
            }
        }
        ObsidianButton(
            label = stringResource(R.string.common_done),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
            variant = ButtonVariant.Primary,
        )
    }
}
