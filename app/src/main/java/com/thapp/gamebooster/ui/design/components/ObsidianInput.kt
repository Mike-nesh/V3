package com.thapp.gamebooster.ui.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val MINUS_SIGN = "\u2212"
private const val PLUS_SIGN = "+"

/** Colores de campo; el resto (texto, etiquetas, ayuda) hereda del puente Material de `ObsidianTheme`. */
@Composable
private fun obsidianFieldColors(): TextFieldColors {
    val c = ObsidianTheme.colors
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = c.Surface,
        unfocusedContainerColor = c.Surface,
        disabledContainerColor = c.Surface,
        errorContainerColor = c.Surface,
        focusedBorderColor = c.Emerald,
        unfocusedBorderColor = c.BorderStrong,
        errorBorderColor = c.Crimson,
        focusedPlaceholderColor = c.TextMuted,
        unfocusedPlaceholderColor = c.TextMuted,
        errorPlaceholderColor = c.TextMuted,
        unfocusedLeadingIconColor = c.TextMuted,
        focusedLeadingIconColor = c.TextMuted,
    )
}

/**
 * Unico campo de texto de la app. Con `isSecret` oculta el texto, fuerza teclado de contrasena
 * sin autocorreccion y anade el boton Mostrar/Ocultar. El error se anuncia por TalkBack.
 */
@Suppress("LongParameterList")
@Composable
fun ObsidianTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    isSecret: Boolean = false,
    enabled: Boolean = true,
) {
    var revealed by remember { mutableStateOf(false) }
    val transformation = if (isSecret && !revealed) PasswordVisualTransformation() else visualTransformation
    val secretOptions = keyboardOptions.copy(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
    val options = if (isSecret) secretOptions else keyboardOptions
    val trailing: (@Composable () -> Unit)? = if (isSecret) {
        {
            val toggle = if (revealed) R.string.obsidian_secret_hide else R.string.obsidian_secret_show
            ObsidianButton(stringResource(toggle), { revealed = !revealed }, variant = ButtonVariant.Ghost)
        }
    } else {
        trailingIcon
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .semantics { if (isError && supportingText != null) error(supportingText) },
        enabled = enabled,
        textStyle = ObsidianTheme.typography.bodyLarge,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        trailingIcon = trailing,
        supportingText = supportingText?.let { { Text(it) } },
        isError = isError,
        visualTransformation = transformation,
        keyboardOptions = options,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        shape = ObsidianTheme.shapes.Control,
        colors = obsidianFieldColors(),
    )
}

/** Buscador unico (Juegos, Red y Catalogo). El boton de borrar solo aparece con texto. */
@Composable
fun ObsidianSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    val clearDescription = stringResource(R.string.obsidian_clear_text)
    val trailing: (@Composable () -> Unit)? = if (query.isNotEmpty()) {
        { ObsidianIconButton(ObsidianIcon.Close, clearDescription, onClear) }
    } else {
        null
    }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        textStyle = ObsidianTheme.typography.bodyLarge,
        placeholder = { Text(placeholder) },
        leadingIcon = { ObsidianGlyph(ObsidianIcon.Search, contentDescription = null) },
        trailingIcon = trailing,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = ObsidianTheme.shapes.Control,
        colors = obsidianFieldColors(),
    )
}

/**
 * Ajuste numerico con botones menos/mas (intervalos, limites de ancho de banda, etc.).
 * El valor se mantiene dentro de [min]..[max]; cada pulsacion mueve [step].
 */
@Suppress("LongParameterList")
@Composable
fun ObsidianStepper(
    value: Int,
    onValueChange: (Int) -> Unit,
    label: String,
    unit: String,
    min: Int,
    max: Int,
    modifier: Modifier = Modifier,
    step: Int = 1,
    enabled: Boolean = true,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val current = value.coerceIn(min, max)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = dimens.TouchMin),
        horizontalArrangement = Arrangement.spacedBy(dimens.Space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = ObsidianTheme.typography.bodyMedium, color = colors.TextPrimary)
            Text(
                text = "$current $unit",
                style = ObsidianTheme.typography.metricCompact,
                color = colors.Emerald,
            )
        }
        StepperButton(
            symbol = MINUS_SIGN,
            description = stringResource(R.string.obsidian_stepper_decrease),
            enabled = enabled && current > min,
            onClick = { onValueChange((current - step).coerceAtLeast(min)) },
        )
        StepperButton(
            symbol = PLUS_SIGN,
            description = stringResource(R.string.obsidian_stepper_increase),
            enabled = enabled && current < max,
            onClick = { onValueChange((current + step).coerceAtMost(max)) },
        )
    }
}

@Composable
private fun StepperButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = ObsidianTheme.colors
    val touch = ObsidianTheme.dimens.TouchMin
    ObsidianPressable(
        shape = ObsidianTheme.shapes.Control,
        container = colors.Elevated,
        contentColor = colors.TextPrimary,
        modifier = Modifier
            .sizeIn(minWidth = touch, minHeight = touch)
            .semantics { contentDescription = description },
        border = colors.Border,
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            style = ObsidianTheme.typography.titleLarge,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}
