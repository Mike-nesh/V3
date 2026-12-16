package com.thapp.gamebooster.ui.catalog.row

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.catalog.CatalogActionItem
import com.thapp.gamebooster.ui.catalog.CatalogOption
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianSheet
import com.thapp.gamebooster.ui.design.components.ObsidianTextField
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private val PACKAGE_INPUT_KINDS = setOf("package", "mute_package")
private val NUMERIC_INPUT_KINDS = setOf("number", "numeric")
private val OVERLAY_CORNERS = listOf(
    "TOP_START" to "\u2196",
    "TOP_END" to "\u2197",
    "BOTTOM_START" to "\u2199",
    "BOTTOM_END" to "\u2198",
)

@Composable
fun FunctionValueDialog(
    item: CatalogActionItem,
    options: List<CatalogOption>,
    onDismiss: () -> Unit,
    onSubmit: (String?) -> Unit,
) {
    var selectedOption by rememberSaveable(item.number) { mutableStateOf(options.firstOrNull()?.value.orEmpty()) }
    var corner by rememberSaveable(item.number) { mutableStateOf("TOP_START") }
    var packageText by rememberSaveable(item.number) { mutableStateOf("") }
    var numericText by rememberSaveable(item.number) { mutableStateOf(options.firstOrNull()?.value.orEmpty()) }
    val inputKind = item.descriptor.inputKind
    val needsPackage = inputKind in PACKAGE_INPUT_KINDS
    val needsNumber = inputKind in NUMERIC_INPUT_KINDS
    val canApply = (!needsPackage || packageText.contains('.')) && (!needsNumber || numericText.isNotBlank())
    ObsidianSheet(title = item.title, subtitle = item.mechanism, onDismiss = onDismiss) {
        if (inputKind == "overlay") CatalogOverlayCornerOptions(corner) { corner = it }
        if (needsNumber) {
            ObsidianTextField(
                value = numericText,
                onValueChange = { raw -> numericText = raw.filter(Char::isDigit) },
                label = item.title,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        if (options.isNotEmpty()) {
            CatalogOptionChips(options, selectedOption) { selectedOption = it }
        }
        if (needsPackage) {
            ObsidianTextField(
                value = packageText,
                onValueChange = { packageText = it.trim() },
                label = stringResource(R.string.ui_package_name),
                placeholder = stringResource(R.string.ui_app_package_example),
                singleLine = true,
            )
        }
        CatalogValueSheetActions(
            canApply = canApply,
            onDismiss = onDismiss,
            onApply = {
                val value = when {
                    inputKind == "overlay" -> "$corner|14|green"
                    needsPackage -> "${selectedOption.ifBlank { "add" }}:$packageText"
                    needsNumber -> numericText
                    else -> selectedOption.ifBlank { null }
                }
                onSubmit(value)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogOptionChips(
    options: List<CatalogOption>,
    selectedOption: String,
    onSelect: (String) -> Unit,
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
                selected = selectedOption == option.value,
                onClick = { onSelect(option.value) },
            )
        }
    }
}

@Composable
private fun CatalogValueSheetActions(
    canApply: Boolean,
    onDismiss: () -> Unit,
    onApply: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8),
    ) {
        ObsidianButton(
            label = stringResource(R.string.common_cancel),
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
            variant = ButtonVariant.Outline,
        )
        ObsidianButton(
            label = stringResource(R.string.ui_action_apply_4ac3b3),
            onClick = onApply,
            modifier = Modifier.weight(1f),
            variant = ButtonVariant.Primary,
            enabled = canApply,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogOverlayCornerOptions(selected: String, onSelect: (String) -> Unit) {
    val dimens = ObsidianTheme.dimens
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
        verticalArrangement = Arrangement.spacedBy(dimens.Space4),
    ) {
        OVERLAY_CORNERS.forEach { (value, arrow) ->
            ObsidianFilterChip(
                label = arrow,
                selected = selected == value,
                onClick = { onSelect(value) },
            )
        }
    }
}
