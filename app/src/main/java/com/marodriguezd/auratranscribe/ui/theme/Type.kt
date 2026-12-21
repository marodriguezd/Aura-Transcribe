package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.marodriguezd.auratranscribe.R

/**
 * The house display face: Syne (SIL Open Font License 1.1; provenance
 * and licence inventoried in THIRD_PARTY_NOTICES.md §4), bundled at the
 * two weights its registers consume — Bold for the main-title
 * registers, ExtraBold for the display-small scale register (the
 * split Project Mountain renders: its headlines at 700, its stats
 * numerals at 800; the register's Home consumer, the display
 * counter, was retired by redesign A, 2026-12-21 — the stats now
 * live as a line in Home's ready band).
 *
 * Syne is the MAIN TITLE's face, and nothing else's (visual correction
 * pass VC-3, 2026-12-19, measured against Mountain's device captures
 * and its settings code): exactly four registers wear it — the T3
 * [AuraT3Type.ScreenHeadline] (each screen's own title) and
 * [AuraT3Type.StateWord] (the IME/bubble state word), the scale's
 * display-small and headline-small
 * (the M3 dialog headline, and the Live Subtitles surface's title).
 * Section headers, card titles and every other register keep the
 * platform family, at the scales Mountain's equivalent surfaces use:
 * a section header is a small-caps label (see
 * [AuraT3Type.SectionHeader]), an in-card header is title-small and a
 * card title is title-medium. The Regular weight is not bundled: no
 * register consumes it.
 */
val AuraHeadlineFamily = FontFamily(
    Font(R.font.syne_bold, FontWeight.Bold),
    Font(R.font.syne_extrabold, FontWeight.ExtraBold),
)

// The M3 type scale (sizes, line heights and letter spacings are the M3
// defaults). Two design deviations: the Figma frames render headings,
// titles and large labels bold, so those styles carry Bold where stock
// M3 uses Normal/Medium; and Syne is worn only by the two scale
// registers with a main-title consumer — display-small and
// headline-small (dialog headlines, the Live
// Subtitles title) — while every other style keeps the platform
// family (VC-3, 2026-12-19; see [AuraHeadlineFamily]).
val AuraTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = 0.sp,
    ),
    displaySmall = TextStyle(
        fontFamily = AuraHeadlineFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = AuraHeadlineFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
)

/**
 * The T3 registers of the visual phase (DV-3, decided 2026-12-18:
 * «Estados protagonistas»). The M3 scale above stays the working
 * scale of the unmigrated screens; these named styles are the
 * registers the migrated surfaces speak in:
 *
 * - **Rest is expressive.** A screen at rest has one big word —
 *   the destination's name on the app screens («Inicio» on board
 *   `dv3-3`), [ScreenHeadline].
 * - **Working, the state is the typography.** While Aura records
 *   or refines, the state word («Grabando») is the largest type
 *   on the surface, larger than any screen headline: [StateWord].
 *   The signal (the waveform) sits with it; the quiet facts around
 *   it (timer, hint) take [StateCaption].
 *
 * - **Sections are labelled, not headlined.** Below the screen's
 *   title, a section is announced by [SectionHeader] — the small-
 *   caps label Project Mountain's sections wear (its settings
 *   sections measure at label scale, in the primary tint, never
 *   in the display face; VC-3, 2026-12-19). Headers inside a card
 *   take the scale's title-small and card titles its title-medium,
 *   Mountain's in-card registers; neither wears Syne.
 *
 * Surfaces consume these by name, never by copying the numbers:
 * the register is a design decision, and it lives here exactly
 * once.
 */
object AuraT3Type {

    /** The rest register: a screen's own headline word. */
    val ScreenHeadline: TextStyle = TextStyle(
        fontFamily = AuraHeadlineFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp,
    )

    /** The protagonist register: the working state's word, the
     * largest type on its surface while the state lasts. */
    val StateWord: TextStyle = TextStyle(
        fontFamily = AuraHeadlineFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 48.sp,
        letterSpacing = 0.sp,
    )

    /** The section register: a small-caps label, not a headline.
     * Consumers render their text upper-cased in the primary tint
     * (the form Mountain's section headers take on its captures);
     * the style itself carries the face, weight, size and spacing.
     * Platform family — a section header never wears Syne. */
    val SectionHeader: TextStyle = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 1.2.sp,
    )

    /** The quiet line that accompanies the state word (elapsed
     * time, the localised hint): present, never competing. */
    val StateCaption: TextStyle = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    )
}
