package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The acoustic chamber (§2.2 CA, §2.8 kit item 2): the one
 * invariant material of the language, identical in both schemes —
 * the dark bezel (#242E33) around the carved well (#13191D), the
 * well the bubble's Ruta B made the house's listening material.
 * It exists only at the five listening seats (§1.1: Home hero,
 * Recognize, IME, the Settings mic test, the bubble); this
 * component is the shared build of that material, and the seats
 * adopt it in their own waves (Home and the bubble in wave 4,
 * Recognize and the IME in wave 5, the mic test in wave 6).
 *
 * The paint, outside in: the bezel at full opacity with the N3
 * dark hairline ([AuraDesignTokens.Acoustic.BorderOuter]); the
 * well inset by [wellInset] and filling the bezel's interior,
 * filled with the well colour — or the confirmation green while
 * [confirmed] (the delivery state, 1.100 ms in the grammar) —
 * ringed by the carved bevel gradient
 * ([AuraDesignTokens.Acoustic.BorderWellBevel]: shadow at the
 * top, the Verdigrís reflection at the base); and, when
 * [glowEnabled], the well's radial breath of the mark green at
 * 9 %, gone by 72 % of the radius, under the content. (The fill
 * is load-bearing: a wrapping well collapses onto its content
 * and strands it in the bezel's top-start — the defect wave 4's
 * first golden caught, the chamber's first consumers being
 * Home's hero and mini-bubble.)
 *
 * Like [AuraSurface], the chamber paints with no Material3
 * `Surface` and no pointer-input node: at the bubble seat the
 * window's gestures live in the host view's listener (the 1.3.0
 * tap failure's contract), and the chamber must never starve
 * them. The shadow is the caller's: an embedded chamber casts
 * none (the bezel already cuts it out, §2.2); a floating one
 * passes the N3 elevation.
 *
 * The bezel is the invariant #242E33 by default; [bezelColor]
 * exists for the one seat whose grammar recolours the bezel
 * itself — the IME record tile while recording, whose delivered
 * register (§2.6) pairs the confirmation well with the deep
 * affirmative bezel (#224434), the same pairing the bubble's
 * own chamber paints at delivery. Every other seat takes the
 * default and is unchanged.
 */
@Composable
fun AuraAcousticChamber(
    modifier: Modifier = Modifier,
    wellInset: Dp = 8.dp,
    outerShape: Shape = AuraSquircleLarge,
    wellShape: Shape = AuraSquircleBlock,
    glowEnabled: Boolean = true,
    confirmed: Boolean = false,
    bezelColor: Color = AuraDesignTokens.Acoustic.Bezel,
    shadowElevation: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val acoustic = AuraDesignTokens.Acoustic
    Box(
        modifier
            .shadow(
                elevation = shadowElevation,
                shape = outerShape,
                clip = false,
                ambientColor = AuraDesignTokens.Elevation.AmbientDark,
                spotColor = AuraDesignTokens.Elevation.SpotDark,
            )
            .background(color = bezelColor, shape = outerShape)
            .border(
                BorderStroke(1.dp, Brush.verticalGradient(acoustic.BorderOuter)),
                outerShape,
            )
            .clip(outerShape)
            .padding(wellInset)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    color = if (confirmed) acoustic.WellConfirm else acoustic.Well,
                    shape = wellShape,
                )
                .border(
                    BorderStroke(1.dp, Brush.verticalGradient(acoustic.BorderWellBevel)),
                    wellShape,
                )
                .clip(wellShape)
                .drawBehind {
                    if (glowEnabled) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0f to acoustic.WellRadialGlow,
                                    0.72f to Color.Transparent,
                                    1f to Color.Transparent,
                                ),
                                center = Offset(size.width / 2f, size.height / 2f),
                                radius = size.maxDimension / 2f,
                            )
                        )
                    }
                },
            content = content,
        )
    }
}
