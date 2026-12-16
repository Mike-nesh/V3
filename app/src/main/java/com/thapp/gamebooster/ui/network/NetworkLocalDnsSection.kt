package com.thapp.gamebooster.ui.network

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianIconButton
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianTextField
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

/** Filtro local de dominios DNS (`DnsPrivacyPolicyRepository` → motor DNS de Rust): alta, baja e interruptor. */
internal fun LazyGridScope.localDnsSection(
    state: NetworkContract.PrivateDnsState,
    session: NetworkContract.SessionState,
    onIntent: (NetworkContract.Intent) -> Unit,
) {
    fullSpanItem(key = "dns_local_header") {
        ObsidianSectionHeader(
            title = stringResource(R.string.vpn_hybrid_dns_header),
            subtitle = stringResource(R.string.vpn_hybrid_dns_explanation_certified),
        )
    }
    fullSpanItem(key = "dns_local_toggle") {
        val live = session.hybridRunning && state.localEnabled
        ObsidianPanel(modifier = Modifier.fillMaxWidth(), contentPadding = ObsidianTheme.dimens.Space4) {
            ObsidianListRow(
                title = stringResource(R.string.vpn_hybrid_dns_toggle),
                subtitle = stringResource(
                    if (live) {
                        R.string.vpn_hybrid_dns_saved_count_active
                    } else {
                        R.string.vpn_hybrid_dns_saved_count_certified
                    },
                    state.localDomains.size,
                ),
                trailing = ObsidianTrailing.Switch(state.localEnabled) {
                    onIntent(NetworkContract.Intent.SetLocalDnsEnabled(it))
                },
                enabled = !state.localSaving,
            )
        }
    }
    fullSpanItem(key = "dns_local_input") { LocalDomainInput(state, onIntent) }
    state.localFeedback?.let { feedback ->
        fullSpanItem(key = "dns_local_feedback") { ObsidianBanner(feedback) }
    }
    if (state.localDomains.isEmpty()) {
        fullSpanItem(key = "dns_local_empty") {
            ObsidianListRow(title = stringResource(R.string.net_dns_empty_list), leadingIcon = ObsidianIcon.Dns)
        }
    }
    items(state.localDomains, key = { "domain_$it" }) { domain ->
        ObsidianPanel(modifier = Modifier.fillMaxWidth(), contentPadding = ObsidianTheme.dimens.Space4) {
            ObsidianListRow(
                title = domain,
                leadingIcon = ObsidianIcon.Dns,
                trailing = ObsidianTrailing.Custom {
                    ObsidianIconButton(
                        icon = ObsidianIcon.Delete,
                        contentDescription = stringResource(R.string.common_remove),
                        onClick = { onIntent(NetworkContract.Intent.RemoveLocalDnsDomain(domain)) },
                        enabled = !state.localSaving,
                    )
                },
            )
        }
    }
}

@Composable
private fun LocalDomainInput(state: NetworkContract.PrivateDnsState, onIntent: (NetworkContract.Intent) -> Unit) {
    val add = stringResource(R.string.net_dns_add_domain)
    ObsidianTextField(
        value = state.localInput,
        onValueChange = { onIntent(NetworkContract.Intent.UpdateLocalDnsInput(it)) },
        label = add,
        placeholder = stringResource(R.string.net_dns_domain_hint),
        supportingText = if (state.localInputError) stringResource(R.string.net_dns_invalid_domain) else null,
        isError = state.localInputError,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Done,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(
            onDone = {
                if (!state.localSaving && state.localInput.isNotBlank()) {
                    onIntent(NetworkContract.Intent.AddLocalDnsDomain)
                }
            },
        ),
        trailingIcon = {
            ObsidianIconButton(
                icon = ObsidianIcon.Add,
                contentDescription = add,
                onClick = { onIntent(NetworkContract.Intent.AddLocalDnsDomain) },
                enabled = !state.localSaving && state.localInput.isNotBlank(),
            )
        },
    )
}
