package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraShapes
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

// The primary action of the frames: the house squircle in
// Mountain's button register — solid primary with onPrimary
// content (#A5D48B / #123802 on the dark scheme), never a
// capsule. The register's history is two corrections deep.
// The visual correction pass (VC-1, 2026-12-19) took the
// frames' filled buttons off Material's default and dressed
// them in the dark container (#295017 / #C0F0A5), reading
// Mountain's bar block and Pomodoro duration chip as its
// button treatment. The refinement pass's measurement (RF-2,
// the same day) sampled Mountain's pixels again and showed
// that pair is its SELECTION register — the bar's selected
// block, the selected chips, the selected option card —
// while every one of its action buttons wears bright green
// with dark text: its themed FilledButton is primary /
// onPrimary in every captured dialog and screen, without
// exception. The maintainer's eye caught the green-on-green
// read the container pair gave these buttons (its contrast
// was never the problem, 7.21:1) and he decided the ordinary
// The finesse pass (2026-12-23, D1) gives the button its
// Expressive press morph: the corner travels from the small
// squircle (16) to the theme scale's medium (12) while pressed,
// the native morph's direction, in the house curve family at
// both ends — the resting shape Miguel approved does not move.
// button (option A, 2026-12-19): this button returns to
// primary / onPrimary, here so every call site inherits it,
// and the container register stays where selection lives —
// the bar's selected block and the chips' selected state
// keep it, untouched. The disabled colours stay
// ButtonDefaults' own.
@Composable
fun AuraButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(
            shape = AuraSquircleSmall,
            pressedShape = AuraShapes.medium,
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        content = content,
    )
}

// The quiet action of the frames (e.g. "Borrar historial"): a text
// button in the theme's primary colour, same squircle shape.
@Composable
fun AuraTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(
            shape = AuraSquircleSmall,
            pressedShape = AuraShapes.medium,
        ),
        content = content,
    )
}

@Preview(showBackground = true)
@Composable
private fun AuraButtonsLightPreview() {
    AuraTheme(darkTheme = false) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AuraButton(onClick = {}) {
                Icon(Icons.Filled.Mic, contentDescription = null)
                Text("Mostrar la burbuja")
            }
            AuraTextButton(onClick = {}) {
                Text("Borrar historial")
            }
        }
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AuraButtonsDarkPreview() {
    AuraTheme(darkTheme = true) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AuraButton(onClick = {}) {
                Icon(Icons.Filled.Mic, contentDescription = null)
                Text("Mostrar la burbuja")
            }
            AuraTextButton(onClick = {}) {
                Text("Borrar historial")
            }
        }
    }
}
