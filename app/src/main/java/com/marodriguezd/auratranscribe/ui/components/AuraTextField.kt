package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.ErrorTextDark
import com.marodriguezd.auratranscribe.ui.theme.ErrorTextLight
import com.marodriguezd.auratranscribe.ui.theme.InputHintDark
import com.marodriguezd.auratranscribe.ui.theme.InputHintLight
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

// The language's text field (LENGUAJE.md §2.8, kit item 5): a
// recessed well in both schemes — the acoustic well #13191D on
// the dark scheme, the clean lowest container #FFFFFF on the
// light — in the small squircle (16 dp, n = 3.7), ringed by the
// resting hairline of 1 dp in outlineVariant that deepens to
// 1.5 dp in primary at focus; an error paints the ring in the
// error role (§2.1). The stock underline is gone: the ring is
// the field's only edge, drawn around the filled TextField that
// carries the editing behaviour, the cursor in primary and the
// hint in the §2.1 inputHint pair (#8C9E97 / #53655E — 6.29:1 /
// 6.19:1 on the field, §2.7). Labels float in primary at focus
// and rest in onSurfaceVariant, as the stock field's did.
@Composable
private fun auraFieldColors(): TextFieldColors {
    val dark = LocalAuraDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    val container = if (dark) {
        AuraDesignTokens.Acoustic.Well
    } else {
        scheme.surfaceContainerLowest
    }
    val hint = if (dark) InputHintDark else InputHintLight
    return TextFieldDefaults.colors(
        focusedTextColor = scheme.onSurface,
        unfocusedTextColor = scheme.onSurface,
        disabledTextColor = scheme.onSurfaceVariant,
        errorTextColor = scheme.onSurface,
        focusedContainerColor = container,
        unfocusedContainerColor = container,
        disabledContainerColor = container,
        errorContainerColor = container,
        cursorColor = scheme.primary,
        errorCursorColor = scheme.error,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
        focusedLeadingIconColor = scheme.onSurfaceVariant,
        unfocusedLeadingIconColor = scheme.onSurfaceVariant,
        disabledLeadingIconColor = scheme.onSurfaceVariant,
        errorLeadingIconColor = scheme.onSurfaceVariant,
        focusedTrailingIconColor = scheme.onSurfaceVariant,
        unfocusedTrailingIconColor = scheme.onSurfaceVariant,
        disabledTrailingIconColor = scheme.onSurfaceVariant,
        errorTrailingIconColor = scheme.onSurfaceVariant,
        focusedLabelColor = scheme.primary,
        unfocusedLabelColor = scheme.onSurfaceVariant,
        disabledLabelColor = scheme.onSurfaceVariant,
        errorLabelColor = scheme.error,
        focusedPlaceholderColor = hint,
        unfocusedPlaceholderColor = hint,
        disabledPlaceholderColor = hint,
        errorPlaceholderColor = hint,
        focusedSupportingTextColor = scheme.onSurfaceVariant,
        unfocusedSupportingTextColor = scheme.onSurfaceVariant,
        disabledSupportingTextColor = scheme.onSurfaceVariant,
        errorSupportingTextColor = if (dark) ErrorTextDark else ErrorTextLight,
    )
}

// The field's ring (§2.8 item 5): 1 dp outlineVariant at rest,
// 1.5 dp primary at focus, the error role while the field
// carries an error — the width step is the design's own, the
// same move the stock outlined field makes.
@Composable
private fun Modifier.auraFieldRing(
    isError: Boolean,
    interactionSource: InteractionSource,
): Modifier {
    val focused by interactionSource.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val color = when {
        isError -> scheme.error
        focused -> scheme.primary
        else -> scheme.outlineVariant
    }
    val width = if (focused) 1.5.dp else 1.dp
    return border(BorderStroke(width, color), AuraSquircleSmall)
}

@Composable
fun AuraTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.auraFieldRing(isError, source),
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        interactionSource = source,
        shape = AuraSquircleSmall,
        colors = auraFieldColors(),
    )
}

@Composable
fun AuraTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.auraFieldRing(isError, source),
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        interactionSource = source,
        shape = AuraSquircleSmall,
        colors = auraFieldColors(),
    )
}

@Preview(showBackground = true)
@Composable
private fun AuraTextFieldLightPreview() {
    AuraTheme(darkTheme = false) {
        Column(Modifier.padding(16.dp)) {
            AuraTextField(
                value = "",
                onValueChange = {},
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Buscar en el historial") },
                singleLine = true,
            )
            AuraTextField(
                value = "https://api.example.com",
                onValueChange = {},
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                label = { Text("URL de la API") },
                singleLine = true,
            )
        }
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AuraTextFieldDarkPreview() {
    AuraTheme(darkTheme = true) {
        Column(Modifier.padding(16.dp)) {
            AuraTextField(
                value = "",
                onValueChange = {},
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Buscar en el historial") },
                singleLine = true,
            )
            AuraTextField(
                value = "sk-ejemplo",
                onValueChange = {},
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                label = { Text("Clave de API") },
                singleLine = true,
            )
        }
    }
}
