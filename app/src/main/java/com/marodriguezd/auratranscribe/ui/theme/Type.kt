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
 * display-small and headline-small (the M3 dialog headline, and
 * the Live Subtitles surface's title).
 */
val AuraHeadlineFamily = FontFamily(
    Font(R.font.syne_bold, FontWeight.Bold),
    Font(R.font.syne_extrabold, FontWeight.ExtraBold),
)

/**
 * The house text face: Inter (SIL Open Font License 1.1; the
 * official rsms/inter release 4.1, provenance and licence
 * inventoried in THIRD_PARTY_NOTICES.md §4), bundled at the four
 * static weights the registers consume — Regular, Medium,
 * SemiBold, Bold. Since the Verdigrís Acústico language
 * (LENGUAJE.md §2.4) every non-Syne register wears Inter: the
 * platform family (`FontFamily.Default`) and its per-device drift
 * are retired from the type scale, so a section header, a card
 * title and a metadata line render in the same letterforms on
 * every device. The classic view world reads the same family
 * through `@font/inter` (res/font/inter.xml).
 */
val AuraTextFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

// The M3 type scale on the §2.4 registers: Syne keeps its four
// main-title registers (display-small, headline-small and the two
// T3 protagonists below); every other style is Inter at the
// weight, size, line height and tracking the design's table
// fixes. Registers the table does not name (display-large/medium,
// headline-large, title-large, label-small) keep their previous
// metrics and take Inter at the neighbouring register's weight.
val AuraTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = AuraTextFamily,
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
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = TextStyle(
        fontFamily = AuraHeadlineFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.5.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.15.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.15.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.25.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
)

/**
 * The T3 registers of the visual phase (DV-3, decided 2026-12-18:
 * «Estados protagonistas»), on the Verdigrís Acústico metrics
 * (LENGUAJE.md §2.4). The M3 scale above stays the working scale
 * of the unmigrated screens; these named styles are the registers
 * the migrated surfaces speak in:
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
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.3).sp,
    )

    /** The protagonist register: the working state's word, the
     * largest type on its surface while the state lasts. */
    val StateWord: TextStyle = TextStyle(
        fontFamily = AuraHeadlineFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 38.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.4).sp,
    )

    /** The section register: a small-caps label, not a headline.
     * Consumers render their text upper-cased in the primary tint
     * (the form Mountain's section headers take on its captures);
     * the style itself carries the face, weight, size and spacing.
     * Inter Bold since §2.4 — a section header never wears Syne. */
    val SectionHeader: TextStyle = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 1.2.sp,
    )

    /** The quiet line that accompanies the state word (elapsed
     * time, the localised hint): present, never competing. */
    val StateCaption: TextStyle = TextStyle(
        fontFamily = AuraTextFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    )

    /** The licence and command register (§2.4): the expandable
     * licence texts of Acerca de and the ADB commands of the
     * subtitle surface, in the platform monospace — the one
     * register that is neither Syne nor Inter. */
    val MonoLicense: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
    )
}
