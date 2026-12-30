package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The single source of truth of the Verdigrís Acústico language
 * (LENGUAJE.md §2.8): the tokens that are not scheme roles — the
 * acoustic chamber's invariants, the deep affirmative action and
 * the elevation/shadow register — declared exactly once, with
 * the values the design fixes. The scheme roles live in
 * Color.kt (§2.1) and the shape scale in Shapes.kt (§2.3); this
 * file replaces Glass.kt, whose recipe (translucent tint, veil,
 * blur) the language retires in full.
 */
object AuraDesignTokens {

    // ── Invariantes de Cámara Acústica (Ruta B) y Overlays ─────────────
    object Acoustic {
        val Bezel = Color(0xFF242E33)
        val Well = Color(0xFF13191D)
        val WellConfirm = Color(0xFF162E22)
        val WellRadialGlow = Color(0x17A5D48B)       // 9 % -> 0 % al 72 % del radio
        val MarkAndWave = Color(0xFFA5D48B)          // 10.46:1 AAA sobre Well
        val ProcessingGlow = Color(0xFF85D7AE)       // 10.41:1 AAA sobre Well
        val CaptionOverlayBg = Color(0xFF182024)     // Cinta subtítulos 100 % opaca
        val BorderOuter = listOf(Color(0x42D8EFE2), Color(0x1F85D7AE), Color(0x12E2F4EC))
        val BorderWellBevel = listOf(Color(0xA605080B), Color(0x0013191D), Color(0x2EA5D48B))
    }

    // ── Acción Afirmativa profunda (común oscuro/claro, lección burbuja) ─
    object Affirmative {
        val Container = Color(0xFF224434)
        val ContainerPressedDark = Color(0xFF2A5440)
        val ContainerPressedLight = Color(0xFF1A3629)
        val ContainerDisabledDark = Color(0xFF1E2D27)
        val ContainerDisabledLight = Color(0xFFD7E1DA)
        val ContentDark = Color(0xFFC4EEB2)          // 8.34:1 AAA
        val ContentLight = Color(0xFFE6F8DE)         // 9.69:1 AAA
        val ContentDisabledDark = Color(0xFF6D8779)  // 3.69:1
        val ContentDisabledLight = Color(0xFF60726A) // 3.81:1
        val Border = listOf(Color(0x5CA5D48B), Color(0x2485D7AE))

        // The same hairline read on the light scheme's selected
        // fill (#D7ECDF), where §2.2 fixes it in the primary ink:
        // #26593C at 28 % -> 12 %.
        val BorderLight = listOf(Color(0x4726593C), Color(0x1F26593C))
    }

    // ── Ámbar de atención (tarjetas de setup/pipeline, §2.2) ─────────
    object Amber {
        val BorderDark = listOf(Color(0x57FFB86A), Color(0x1AFFB86A))   // #FFB86A 34 % -> 10 %
        val BorderLight = listOf(Color(0x428F4D08), Color(0x1A8F4D08))  // #8F4D08 26 % -> 10 %
    }

    // ── Menta de listo (§2.2) ────────────────────────────────────────
    // The mint hairline of §2.2: the voice banner's ring when the
    // voice is ready (§3.5) and the download card's frame (§3.6),
    // both since wave 6: the scheme's secondary green
    // #85D7AE at 26 % -> 8 % on dark; on light the deep mint ink
    // #146655 at 26 % -> 10 %. Amber's sibling above, same stops
    // grammar.
    object Mint {
        val BorderDark = listOf(Color(0x4285D7AE), Color(0x1485D7AE))   // #85D7AE 26 % -> 8 %
        val BorderLight = listOf(Color(0x42146655), Color(0x1A146655))  // #146655 26 % -> 10 %
    }

    // ── Elevación y sombras duales (0 % blur) ──────────────────────────
    object Elevation {
        val FloatingBar: Dp = 12.dp
        val Bubble: Dp = 12.dp
        val DialogAndCard: Dp = 16.dp
        val ElevatedCardLight: Dp = 2.dp
        val SpotDark = Color(0x570B0E14)             // 34 %
        val AmbientDark = Color(0x2E0B0E14)          // 18 %
        val SpotLight = Color(0x290B1712)            // 16 %
        val AmbientLight = Color(0x140B1712)         // 8 %
        val ScrimDark = Color(0x8C090C11)            // 55 %
        val ScrimLight = Color(0x66111815)           // 40 %
    }

    /**
     * The monolith tiers of §2.2 as [AuraSurface] consumes them:
     * the opaque fill and the 1 dp hairline of each tier, per
     * scheme. The fills are NOT the scheme's container roles in
     * the light scheme (MonolithElevated paints #FFFFFF while
     * `surfaceContainer` is #EBF1EC; MonolithFloating paints
     * #F9FBF8 while `surfaceContainerHigh` is #E2EAE4), which is
     * why the tier table lives here and not in the scheme.
     * Borders are vertical gradients, top stop first; a one-stop
     * list is the tier's solid hairline.
     */
    object Monolith {
        val FlowFillDark = Color(0xFF1A1B23)
        val FlowFillLight = Color(0xFFF9FBF8)
        val FlowBorderDark = listOf(Color(0xFF2C363B))
        val FlowBorderLight = listOf(Color(0xFFD4DFD8))

        val ElevatedFillDark = Color(0xFF1E262B)
        val ElevatedFillLight = Color(0xFFFFFFFF)
        val ElevatedBorderDark = listOf(Color(0x24D8EFE2), Color(0xFF2C363B))
        val ElevatedBorderLight = listOf(Color(0xFFCEDAD3))

        val FloatingFillDark = Color(0xFF242E33)
        val FloatingFillLight = Color(0xFFF9FBF8)
        val FloatingBorderDark = listOf(Color(0x42D8EFE2), Color(0x1F85D7AE), Color(0x12E2F4EC))
        val FloatingBorderLight = listOf(Color(0xE6FFFFFF), Color(0xFFB9CBC0))

        // The IME sheet's dark fill (§3.19; Neon re-audit nº 2,
        // decision 2a): the one MonolithFloating seat whose dark
        // fill is not the tier's — the sheet steps down to the
        // canvas ink (the MonolithFlow dark fill) so the acoustic
        // chamber's #242E33 bezel and the #273136 keys read as
        // steps above it instead of merging into it. The light
        // scheme keeps FloatingFillLight, and the tier's hairline
        // and shadow are unchanged: only the fill is the seat's
        // own, passed as AuraSurface's containerColor.
        val ImeSheetFillDark = Color(0xFF1A1B23)

        // The active model card's slight tint (§3.6, wave 6):
        // the elevated step stepped toward the affirmative,
        // worn with the affirmative hairline by the one
        // installed card that is the engine's current model.
        val ActiveTintDark = Color(0xFF1C2B26)
        val ActiveTintLight = Color(0xFFEDF6F0)

        // The elevated tier's light-scheme shadow (§2.2: 2 dp,
        // its own ink pair — the dark scheme's elevated card
        // casts none).
        val ElevatedSpotLight = Color(0x120B1712)
        val ElevatedAmbientLight = Color(0x0A0B1712)
    }
}
