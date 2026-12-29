package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// The Verdigrís Acústico palette (LENGUAJE.md §2.1, the closed
// design of 2026-12-27): Verdigrís Nocturno (dark) and Verdigrís
// Mineral (light), one tonal family — sage, mint, deep green —
// with the amber reserved for warnings. Every value below is the
// §2.1 table verbatim; the wave-1 change replaces the whole
// previous palette (including the light scheme's lavender tertiary
// — the «bug violeta» the audit's D-census recorded). Roles the
// table does not name (surfaceVariant, surfaceDim, surfaceBright)
// take the nearest §2.1 step, noted where they are declared.

val PrimaryLight = Color(0xFF26593C)
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFFD7ECDF)
val OnPrimaryContainerLight = Color(0xFF153827)
val InversePrimaryLight = Color(0xFFA5D48B)
val SecondaryLight = Color(0xFF146655)
val OnSecondaryLight = Color(0xFFFFFFFF)
val SecondaryContainerLight = Color(0xFFD3EFE4)
val OnSecondaryContainerLight = Color(0xFF0C3C32)
val TertiaryLight = Color(0xFF8F4D08)
val OnTertiaryLight = Color(0xFFFFFFFF)
val TertiaryContainerLight = Color(0xFFF8E8D4)
val OnTertiaryContainerLight = Color(0xFF452403)
val ErrorLight = Color(0xFFAF302B)
val OnErrorLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFADEDC)
val OnErrorContainerLight = Color(0xFF5C1512)
val SurfaceLight = Color(0xFFF2F5F0)
val OnSurfaceLight = Color(0xFF16201C)
// §2.1 names no surfaceVariant row: the role takes the
// surfaceContainerHigh step on both schemes.
val SurfaceVariantLight = Color(0xFFE2EAE4)
val OnSurfaceVariantLight = Color(0xFF465750)
val OutlineLight = Color(0xFF687A72)
val OutlineVariantLight = Color(0xFFC9D6CE)
// surfaceDim / surfaceBright are likewise unnamed in §2.1: dim
// takes the highest container step, bright the lowest.
val SurfaceDimLight = Color(0xFFD7E1DA)
val SurfaceBrightLight = Color(0xFFFFFFFF)
val SurfaceContainerLowestLight = Color(0xFFFFFFFF)
val SurfaceContainerLowLight = Color(0xFFF9FBF8)
val SurfaceContainerLight = Color(0xFFEBF1EC)
val SurfaceContainerHighLight = Color(0xFFE2EAE4)
val SurfaceContainerHighestLight = Color(0xFFD7E1DA)
val InverseSurfaceLight = Color(0xFF1E262B)
val InverseOnSurfaceLight = Color(0xFFEDF4EE)

val PrimaryDark = Color(0xFFA5D48B)
val OnPrimaryDark = Color(0xFF123802)
val PrimaryContainerDark = Color(0xFF224434)
val OnPrimaryContainerDark = Color(0xFFC4EEB2)
val InversePrimaryDark = Color(0xFF26593C)
val SecondaryDark = Color(0xFF85D7AE)
val OnSecondaryDark = Color(0xFF0B2E24)
val SecondaryContainerDark = Color(0xFF1D3831)
val OnSecondaryContainerDark = Color(0xFFB4EED1)
val TertiaryDark = Color(0xFFFFB86A)
val OnTertiaryDark = Color(0xFF3B2106)
val TertiaryContainerDark = Color(0xFF33251B)
val OnTertiaryContainerDark = Color(0xFFFFE0BC)
val ErrorDark = Color(0xFFF2746B)
val OnErrorDark = Color(0xFF3D0E0C)
val ErrorContainerDark = Color(0xFF2E1E22)
val OnErrorContainerDark = Color(0xFFF4948C)
// The fondo: Project Mountain's background, sampled from its
// rendered device captures (the Verdigrís table's fondo — its
// inbox canvas measures exactly #11131A) and carried as this
// scheme's surface/background (Theme.kt wires both roles from
// SurfaceDark, and surfaceDim shares the value). The classic
// view theme's half of the same register is the @color/aura_canvas
// resource pair (values / values-night), which the toolbar band,
// the app bars and the classic window background paint directly —
// before the similarity pass (2026-12-19) those resolved
// ?attr/colorSurface through the classic theme and measured a
// neutral #131313 on the maintainer's device, the wallpaper
// palette DynamicColors lays over that theme, while this canvas
// already measured #11131A. §2.1 keeps the value as the dark
// canvas; the light canvas is SurfaceLight (#F2F5F0).
val SurfaceDark = Color(0xFF11131A)
val OnSurfaceDark = Color(0xFFEDF4EE)
val SurfaceVariantDark = Color(0xFF242E33)
val OnSurfaceVariantDark = Color(0xFFA8B8B2)
val OutlineDark = Color(0xFF6E827B)
val OutlineVariantDark = Color(0xFF2C363B)
val SurfaceDimDark = Color(0xFF11131A)
val SurfaceBrightDark = Color(0xFF273136)
val SurfaceContainerLowestDark = Color(0xFF0D1016)
val SurfaceContainerLowDark = Color(0xFF1A1B23)
val SurfaceContainerDark = Color(0xFF1E262B)
val SurfaceContainerHighDark = Color(0xFF242E33)
val SurfaceContainerHighestDark = Color(0xFF273136)
val InverseSurfaceDark = Color(0xFFE4EDE7)
val InverseOnSurfaceDark = Color(0xFF13191D)

// The bottom bar's unselected-destination register, fixed by
// §2.1 as its own row (barUnselectedContent): a sage grey-green
// that falls between onSurfaceVariant and onSurface without
// being either, so the bar picks its half through the theme's
// scheme flag (LocalAuraDarkTheme), as it did with the sampled
// literal this row supersedes.
val BarUnselectedContentDark = Color(0xFFB8C8C1)
val BarUnselectedContentLight = Color(0xFF3D4E47)

// House literals of §2.1 that are not scheme roles: the priority
// support text over the container steps, the text-field hint and
// the error text line (the error role itself is for fills and
// glyphs; running error text takes its own, lighter dark step),
// and the status pill's surface. Each is a dark/light pair a
// consumer picks between with LocalAuraDarkTheme, like the bar
// register above. The acoustic well pair and the caption overlay
// surface are scheme-invariant and live in AuraDesignTokens
// (§2.8), where the design declares them.
val OnSurfaceSubDark = Color(0xFFC4D2CB)
val OnSurfaceSubLight = Color(0xFF2E3E37)
val InputHintDark = Color(0xFF8C9E97)
val InputHintLight = Color(0xFF53655E)
val ErrorTextDark = Color(0xFFF4948C)
val ErrorTextLight = Color(0xFFAF302B)
val StatusPillSurfaceDark = Color(0xFF253330)
val StatusPillSurfaceLight = Color(0xFFD3EFE4)
// Sub-controls inside #242E33 pieces (the bubble card's utility
// buttons, §2.1 surfaceSubControl).
val SurfaceSubControlDark = Color(0xFF1B2327)
val SurfaceSubControlLight = Color(0xFFEBF1EC)

// The expressive gradient of the large primary surfaces — the
// Home hero disc, and the IME's record surface at rest (its other
// consumer, in its own pass). Sampled from Project Mountain's
// rendered device captures (the polish audit of 2026-12-19): its
// large «Iniciar Sesión» button runs left to right #A3D58F →
// #95D69D → #88D8AC, and its flat buttons are the scheme primary
// with dark content over them. The pair is adopted because the
// house scheme's own primary/secondary ends are iso-luminant
// (both ≈ 190 measured on the maintainer's capture), so a
// gradient built from them has no light step and reads flat; the
// sampled ends step down in luminance and model the surface.
// Content over the gradient is dark — Mountain's measured
// #123802, the dark scheme's onPrimary — never white. The
// literals are scheme-invariant: the gradient is a brand surface,
// not a scheme role, and Mountain has no sampled light render
// (the DV-5 L2 derivation governs the scheme roles, not this
// pair). Its retirement is wave 5's (§5), when the listening
// surfaces move to the acoustic chamber.
val PrimaryGradientStart = Color(0xFFA3D58F)
val PrimaryGradientMid = Color(0xFF95D69D)
val PrimaryGradientEnd = Color(0xFF88D8AC)
val PrimaryGradientContent = Color(0xFF123802)

// The gradient as Mountain paints it: horizontal, left to right.
val PrimaryGradientBrush: Brush = Brush.horizontalGradient(
    listOf(PrimaryGradientStart, PrimaryGradientMid, PrimaryGradientEnd),
)
