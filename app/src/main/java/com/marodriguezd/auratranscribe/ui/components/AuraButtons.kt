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
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

// The primary action of the frames: the house squircle wearing
// the house container register — primaryContainer with
// onPrimaryContainer content (#295017 / #C0F0A5 on the dark
// scheme), never solid primary, never a capsule. The visual
// correction pass (2026-12-19) measured Project Mountain's
// device captures for both halves: Mountain spends its bright
// green as an accent (switch tracks, ring arcs, icon and text
// tints, one gradient hero CTA per screen) and registers
// committed actions and selections in the dark container — the
// bottom bar's selected block, the Pomodoro duration chip, the
// LISTO badge all pair #295017 with #C0F0A5 — and a clickable
// is a squircle in this house. Aura's frames call this button
// at full width («Usar este estilo», «Abrir notas», «Probar
// entrada de voz», the permission buttons), where a solid
// #A5D48B capsule read as a garish slab; the container register
// on the squircle is the measured remedy, applied here so every
// call site inherits it. The disabled colours stay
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
        shape = AuraSquircleSmall,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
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
        shape = AuraSquircleSmall,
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
