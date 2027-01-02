package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleLarge
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

// The language's dialog (LENGUAJE.md §2.8, kit item 8): the
// floating monolith (MonolithFloating, the large squircle —
// 26 dp, n = 3.8) at the dialog elevation of 16 dp, over the
// clean scrim of §2.2 (55 % ink on the dark scheme, 40 % on the
// light) — no frost and no blur anywhere in its build: the
// window is a plain Dialog whose width the
// component itself bounds, so the scrim can be the design's own
// colour instead of the platform's dim. The furniture keeps the
// stock dialog's grammar the screens already speak — an
// optional icon and title in the Syne headline register
// (headlineSmall, §2.4), the body in bodyMedium over the quiet
// content step, and the dismiss/confirm pair right-aligned at
// the foot — so a screen adopts it by changing the call's name.
// Content padding is the dialog measure of §2.5 (20 dp); the
// body slot bounds a long body's height, but the component
// adds no scroll of its own — a caller whose body can
// overflow scrolls its own content.
//
// The platform's own window dim is annulled in the content
// below (dimAmount 0): left standing, its ~32 % black stacks
// under the drawn scrim and the light scheme's 40 % reads as
// ~59 % on device (Neon subtitle audit, D-5). With the dim at
// zero the drawn scrim is the only one, at exactly the §2.2
// values in both schemes.
@Composable
fun AuraDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = properties.dismissOnClickOutside,
            securePolicy = properties.securePolicy,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = properties.decorFitsSystemWindows,
        ),
    ) {
        // The dialog window's own dim goes to zero: the scrim
        // drawn below is the design's (§2.2), and the platform's
        // ~32 % black would stack under it (D-5).
        val dialogWindowProvider = LocalView.current.parent as? DialogWindowProvider
        SideEffect {
            dialogWindowProvider?.window?.setDimAmount(0f)
        }
        val dark = LocalAuraDarkTheme.current
        val scrim = if (dark) {
            AuraDesignTokens.Elevation.ScrimDark
        } else {
            AuraDesignTokens.Elevation.ScrimLight
        }
        Box(Modifier.fillMaxSize()) {
            val scrimInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrim)
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        enabled = properties.dismissOnClickOutside,
                        onClick = onDismissRequest,
                    ),
            )
            AuraSurface(
                shape = AuraSquircleLarge,
                tier = AuraSurfaceTier.MonolithFloating,
                shadowElevation = AuraDesignTokens.Elevation.DialogAndCard,
                modifier = modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp, vertical = 24.dp)
                    .widthIn(max = 560.dp),
            ) {
                Column(Modifier.padding(20.dp)) {
                    if (icon != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CompositionLocalProvider(
                                LocalContentColor provides
                                    MaterialTheme.colorScheme.secondary,
                            ) {
                                icon()
                            }
                        }
                    }
                    if (title != null) {
                        CompositionLocalProvider(
                            LocalContentColor provides
                                MaterialTheme.colorScheme.onSurface,
                        ) {
                            ProvideTextStyle(
                                MaterialTheme.typography.headlineSmall,
                            ) {
                                Box(
                                    Modifier.padding(
                                        bottom = if (text != null) 16.dp else 20.dp,
                                    ),
                                ) {
                                    title()
                                }
                            }
                        }
                    }
                    if (text != null) {
                        CompositionLocalProvider(
                            LocalContentColor provides
                                MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            ProvideTextStyle(
                                MaterialTheme.typography.bodyMedium,
                            ) {
                                Box(Modifier.weight(1f, fill = false)) {
                                    text()
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(
                            8.dp,
                            Alignment.End,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (dismissButton != null) {
                            dismissButton()
                        }
                        confirmButton()
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AuraDialogLightPreview() {
    AuraTheme(darkTheme = false) {
        AuraDialog(
            onDismissRequest = {},
            title = { Text("Borrar la nota") },
            text = { Text("La nota se eliminará de este dispositivo.") },
            confirmButton = {
                AuraTextButton(onClick = {}) { Text("Borrar") }
            },
            dismissButton = {
                AuraTextButton(onClick = {}) { Text("Cancelar") }
            },
        )
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AuraDialogDarkPreview() {
    AuraTheme(darkTheme = true) {
        AuraDialog(
            onDismissRequest = {},
            title = { Text("Borrar la nota") },
            text = { Text("La nota se eliminará de este dispositivo.") },
            confirmButton = {
                AuraTextButton(onClick = {}) { Text("Borrar") }
            },
            dismissButton = {
                AuraTextButton(onClick = {}) { Text("Cancelar") }
            },
        )
    }
}
