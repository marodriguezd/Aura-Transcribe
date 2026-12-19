package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

val PrimaryLight = Color(0xFF3B6328)
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFFD3EDC2)
val OnPrimaryContainerLight = Color(0xFF1E3315)
val InversePrimaryLight = Color(0xFF92D59F)
val SecondaryLight = Color(0xFF0B7668)
val OnSecondaryLight = Color(0xFFFFFFFF)
val SecondaryContainerLight = Color(0xFFA3EADA)
val OnSecondaryContainerLight = Color(0xFF00201C)
val TertiaryLight = Color(0xFF4E50CF)
val OnTertiaryLight = Color(0xFFFFFFFF)
val TertiaryContainerLight = Color(0xFFE0E0FF)
val OnTertiaryContainerLight = Color(0xFF191A55)
val ErrorLight = Color(0xFFBA1A1A)
val OnErrorLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFFDAD6)
val OnErrorContainerLight = Color(0xFF93000A)
val SurfaceLight = Color(0xFFF4F6F0)
val OnSurfaceLight = Color(0xFF161A13)
val SurfaceVariantLight = Color(0xFFE3E8DA)
val OnSurfaceVariantLight = Color(0xFF55604C)
val OutlineLight = Color(0xFFB9C2B0)
val OutlineVariantLight = Color(0xFFD3D9C6)
val SurfaceDimLight = Color(0xFFDDE1D2)
val SurfaceBrightLight = Color(0xFFF4F6F0)
val SurfaceContainerLowestLight = Color(0xFFFFFFFF)
val SurfaceContainerLowLight = Color(0xFFFBFCF7)
val SurfaceContainerLight = Color(0xFFF0F2E9)
val SurfaceContainerHighLight = Color(0xFFE7EBE0)
val SurfaceContainerHighestLight = Color(0xFFDFE3D3)
val InverseSurfaceLight = Color(0xFF2B2D33)
val InverseOnSurfaceLight = Color(0xFFF0F1E9)

val PrimaryDark = Color(0xFFA5D48B)
val OnPrimaryDark = Color(0xFF123802)
val PrimaryContainerDark = Color(0xFF295017)
val OnPrimaryContainerDark = Color(0xFFC0F0A5)
val InversePrimaryDark = Color(0xFF3B6328)
val SecondaryDark = Color(0xFF85D7AE)
val OnSecondaryDark = Color(0xFF003730)
val SecondaryContainerDark = Color(0xFF404E40)
val OnSecondaryContainerDark = Color(0xFF92D59F)
val TertiaryDark = Color(0xFFFFB86A)
val OnTertiaryDark = Color(0xFF2A2A63)
val TertiaryContainerDark = Color(0xFF503227)
val OnTertiaryContainerDark = Color(0xFFFFB86A)
val ErrorDark = Color(0xFFFFB4AB)
val OnErrorDark = Color(0xFF601410)
val ErrorContainerDark = Color(0xFF560D16)
val OnErrorContainerDark = Color(0xFFFFDAD6)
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
// already measured #11131A.
val SurfaceDark = Color(0xFF11131A)
val OnSurfaceDark = Color(0xFFFFFFFF)
val SurfaceVariantDark = Color(0xFF26282E)
val OnSurfaceVariantDark = Color(0xFFC4C5D6)
val OutlineDark = Color(0xFF545560)
val OutlineVariantDark = Color(0xFF2C2E36)
val SurfaceDimDark = Color(0xFF11131A)
val SurfaceBrightDark = Color(0xFF373941)
val SurfaceContainerLowestDark = Color(0xFF0A0C11)
val SurfaceContainerLowDark = Color(0xFF1A1B23)
val SurfaceContainerDark = Color(0xFF1E2029)
val SurfaceContainerHighDark = Color(0xFF24282B)
val SurfaceContainerHighestDark = Color(0xFF33343C)
val InverseSurfaceDark = Color(0xFFE6E7ED)
val InverseOnSurfaceDark = Color(0xFF1B1C22)

// The bottom bar's unselected-destination register is a sampled
// house literal, not a scheme role: Mountain's rendered bar paints
// its unselected destinations in a lavender white whose sampled
// core is #E2E1EC — between the dark scheme's onSurfaceVariant
// (#C4C5D6) and onSurface (#FFFFFF) without being either — and
// Miguel decided (2026-12-19) that Aura adopts the literal for
// measured fidelity to Mountain's bar (sampled 2026-12-18). The
// sample sits at the midpoint of the two roles it falls between
// (their midpoint is #E2E2EB, within one step of the sample on
// every channel), so the light half is the same midpoint taken
// over the light scheme's pair (onSurfaceVariant #55604C,
// onSurface #161A13) — the DV-5 L2 derivation, not a second
// sample: Mountain has no sampled light render.
val BarUnselectedContentDark = Color(0xFFE2E1EC)
val BarUnselectedContentLight = Color(0xFF363D30)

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
// pair).
val PrimaryGradientStart = Color(0xFFA3D58F)
val PrimaryGradientMid = Color(0xFF95D69D)
val PrimaryGradientEnd = Color(0xFF88D8AC)
val PrimaryGradientContent = Color(0xFF123802)

// The gradient as Mountain paints it: horizontal, left to right.
val PrimaryGradientBrush: Brush = Brush.horizontalGradient(
    listOf(PrimaryGradientStart, PrimaryGradientMid, PrimaryGradientEnd),
)

// The interior of the Home hero ring (the visual correction
// pass, 2026-12-19): Mountain's focal circle is not filled with
// its gradient — the gradient lives on the ring's band and the
// interior is a dark radial fall, sampled from the same device
// captures in the polish audit: centre #2A2F2F, settling to
// #1E1F27 at the edge, just above the canvas #11131A. The
// literals are scheme-invariant for the same reason the
// gradient pair is: Mountain has no sampled light render of
// its focal interior either.
val HeroInteriorGlow = Color(0xFF2A2F2F)
val HeroInteriorShade = Color(0xFF1E1F27)

// The interior as Mountain paints it: a radial fall from the
// glow at the centre to the shade at the rim.
val HeroInteriorBrush: Brush = Brush.radialGradient(
    listOf(HeroInteriorGlow, HeroInteriorShade),
)
