package com.thapp.gamebooster.ui.permissions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

@Composable
internal fun PermissionsOemKeepAliveSection(
    item: PermissionUiModel,
    onOpenSystemSettings: (PermissionId) -> Unit,
) {
    val tone = if (item.status == PermissionStatus.GRANTED) BannerTone.Info else BannerTone.Caution
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
        PermissionRow(item, onOpenSystemSettings)
        ObsidianBanner(
            message = stringResource(R.string.diag_oem_keepalive_hint),
            tone = tone,
        )
    }
}
