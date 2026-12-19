package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.marodriguezd.auratranscribe.R

/**
 * The house headline face: Syne (SIL Open Font License 1.1; provenance
 * and licence inventoried in THIRD_PARTY_NOTICES.md §4), bundled at the
 * two weights the headline registers consume — Bold for the scale's
 * display/headline/title-large registers and the T3 registers,
 * ExtraBold for the Home stats numeral. That is the split Project
 * Mountain renders (its scale headlines at 700, its stats numerals at
 * 800), and Mountain's rendered line is the house standard (similarity
 * pass, 2026-12-19). The Regular weight is not bundled: no register
 * consumes it — body text keeps the platform family.
 */
val AuraHeadlineFamily = FontFamily(
    Font(R.font.syne_bold, FontWeight.Bold),
    Font(R.font.syne_extrabold, FontWeight.ExtraBold),
)

// The M3 type scale (sizes, line heights and letter spacings are the M3
// defaults). Two design deviations: the Figma frames render headings,
// titles and large labels bold, so those styles carry Bold where stock
// M3 uses Normal/Medium; and the headline registers — display,
// headline and title-large — are set in [AuraHeadlineFamily], while
// body, the smaller titles and labels keep the platform family.
val AuraTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = AuraHeadlineFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = AuraHeadlineFamily,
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
        fontFamily = AuraHeadlineFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = AuraHeadlineFamily,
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
        fontFamily = AuraHeadlineFamily,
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
 * scale of the unmigrated screens; these named styles are the two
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
