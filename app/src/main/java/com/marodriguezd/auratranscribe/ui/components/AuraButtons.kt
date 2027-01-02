package com.marodriguezd.auratranscribe.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquirclePressed
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme
import com.marodriguezd.auratranscribe.ui.theme.OnSurfaceSubDark
import com.marodriguezd.auratranscribe.ui.theme.OnSurfaceSubLight

// The buttons of the language (LENGUAJE.md §2.8, kit items 3
// and 4). The primary action is the deep affirmative register
// the bubble's Ruta B taught the house: the invariant container
// #224434 with the scheme's affirmative content (#C4EEB2 dark /
// #E6F8DE light — 8.34:1 / 9.69:1 AAA, §2.7), ringed by the
// affirmative hairline (§2.2) and wearing the small squircle,
// which morphs to the pressed squircle (16 -> 12 dp, §2.3)
// while pressed as its container steps within the family
// (#2A5440 dark / #1A3629 light); busy or disabled it rests on
// the design's disabled pair, layout unmoved (§2.6).
//
// The register's history: the frames' first correction (VC-1,
// 2026-12-19) dressed these buttons in the dark container, the
// refinement measurement (RF-2, the same day) moved them to the
// bright primary / onPrimary pair — Mountain's action register,
// the maintainer's option A — and the selection surfaces kept
// the container. The closed Verdigrís Acústico design
// (2026-12-27) supersedes that split for the shared button:
// §2.1 names the deep affirmative as the one primary CTA, in
// both schemes, and §2.8 fixes this component on it. Selection
// keeps the container register still (the bar's block, the
// chips' selected state), and the bubble card's own raw button
// was re-seated on this shared button with the bubble in
// wave 4.
//
// The one variant the design names (§3.3, wave 6): a button
// resting on the affirmative container itself — the dictionary
// candidate card's «Añadir» on the dark scheme, whose fill is
// the button's own #224434 — steps its container to the
// confirmation well (#162E22) and its ring to the mark green
// at 45 %, so the action never melts into its card. On the
// light scheme the card is pale and the plain register already
// contrasts, so the variant paints nothing there.
//
// Both filled buttons carry the language's absolute 48 dp
// height floor (§2.5) on their own modifier chain: Material's
// ButtonDefaults.MinHeight (40 dp) is what they measured
// before (94–97 px at 375 dpi on the A059 — divergence D-2 of
// the subtitle audit, 2027-01-02), 8 dp under the floor. The
// floor is a heightIn minimum, the idiom two seats already
// used to reach it one by one (the bubble card's Insert, the
// notes add action); an explicit taller seat still wins, and
// the content padding inside is Material's own, unmoved.
@Composable
fun AuraButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contrastVariant: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val dark = LocalAuraDarkTheme.current
    val affirmative = AuraDesignTokens.Affirmative
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val containerColor = when {
        !enabled -> if (dark) {
            affirmative.ContainerDisabledDark
        } else {
            affirmative.ContainerDisabledLight
        }
        contrastVariant && dark -> AuraDesignTokens.Acoustic.WellConfirm
        pressed -> if (dark) {
            affirmative.ContainerPressedDark
        } else {
            affirmative.ContainerPressedLight
        }
        else -> affirmative.Container
    }
    val contentColor = when {
        !enabled -> if (dark) {
            affirmative.ContentDisabledDark
        } else {
            affirmative.ContentDisabledLight
        }
        else -> if (dark) affirmative.ContentDark else affirmative.ContentLight
    }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        interactionSource = interactionSource,
        shapes = ButtonDefaults.shapes(
            shape = AuraSquircleSmall,
            pressedShape = AuraSquirclePressed,
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = containerColor,
            disabledContentColor = contentColor,
        ),
        border = BorderStroke(
            1.dp,
            if (contrastVariant && dark) {
                SolidColor(
                    AuraDesignTokens.Acoustic.MarkAndWave.copy(alpha = 0.45f)
                )
            } else {
                Brush.verticalGradient(affirmative.Border)
            },
        ),
        content = content,
    )
}

// The quiet filled action (§2.8, kit item 4): the secondary
// tile step — surfaceContainerHighest on dark (#273136),
// surfaceContainerHigh on light (#E2EAE4: §2.8 names the pair
// by hex, and §2.1 seats the light rest on the High step, the
// Highest step being the dark rest and the neutral pressed
// step) — with the priority support content (onSurfaceSub,
// #C4D2CB / #2E3E37 — 8.50:1 / 9.20:1 AAA, §2.7), ringed by the
// neutral hairline of §2.2 (the pale gradient on dark, the solid
// #C3D2C9 on light) and wearing the same squircle and pressed
// morph as the primary. Pressed it steps within its family
// (#2F3B41 dark / #D7E1DA light, §2.6); disabled it falls to
// the plain container step with the quiet content colour —
// §2.6 fixes no disabled pair for the secondary, so it takes
// the scheme's nearest steps.
@Composable
fun AuraSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val dark = LocalAuraDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val containerColor = when {
        !enabled -> scheme.surfaceContainer
        pressed -> if (dark) Color(0xFF2F3B41) else Color(0xFFD7E1DA)
        else -> if (dark) scheme.surfaceContainerHighest else scheme.surfaceContainerHigh
    }
    val contentColor = if (enabled) {
        if (dark) OnSurfaceSubDark else OnSurfaceSubLight
    } else {
        scheme.onSurfaceVariant
    }
    val borderBrush = if (dark) {
        Brush.verticalGradient(listOf(Color(0x2BD4EDE0), Color(0x0DD4EDE0)))
    } else {
        SolidColor(Color(0xFFC3D2C9))
    }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        interactionSource = interactionSource,
        shapes = ButtonDefaults.shapes(
            shape = AuraSquircleSmall,
            pressedShape = AuraSquirclePressed,
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = containerColor,
            disabledContentColor = contentColor,
        ),
        border = BorderStroke(1.dp, borderBrush),
        content = content,
    )
}

// The destructive register (§3.2): the contained coral — a
// filled button on the scheme's errorContainer with its
// onErrorContainer content (#2E1E22 / #F4948C dark, #FADEDC /
// #5C1512 light, §2.7), wearing the same squircle and pressed
// morph as the filled pair. It is the confirm action of the
// delete confirmations: the one seat where the language spends
// a filled destructive button, so the verb that destroys reads
// as the family's contained error, never as the affirmative.
@Composable
fun AuraDestructiveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(
            shape = AuraSquircleSmall,
            pressedShape = AuraSquirclePressed,
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = scheme.errorContainer,
            contentColor = scheme.onErrorContainer,
        ),
        content = content,
    )
}

// The quiet action of the frames (e.g. "Borrar historial"): a text
// button in the theme's primary colour, same squircle shape and
// pressed morph as the filled pair.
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
            pressedShape = AuraSquirclePressed,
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
            AuraSecondaryButton(onClick = {}) {
                Text("Guardar subtítulos (.srt)")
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
            AuraSecondaryButton(onClick = {}) {
                Text("Guardar subtítulos (.srt)")
            }
            AuraTextButton(onClick = {}) {
                Text("Borrar historial")
            }
        }
    }
}
