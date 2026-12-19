package com.marodriguezd.auratranscribe.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * The intra-window backdrop of the glass kit (visual-phase polish
 * pass P1, on the polish audit's §1.4 design): the half of the
 * glass material the tint recipe could not fake. Mountain's glass
 * is a real background filter — content passing behind its bar is
 * visible through it, blurred (the audit measured the bar's lanes
 * following the content behind, and its modal sheet destroying
 * 98 % of high-frequency energy while keeping the luminance
 * variation). Aura's V0 kit only ever composited a translucent
 * tint over whatever the same window had painted: no sampling, no
 * blur, and the audit's verdict was that no alpha adjustment
 * inside the tint system produces the measured effect. The fix is
 * at the base, as the maintainer ordered: one capture engine in
 * the kit, every surface inheriting.
 *
 * The engine is **Haze 2.2.0** (Apache-2.0), adopted by the
 * maintainer's decision of 2026-12-19 under the house library
 * policy, after the known-vulnerability check recorded in
 * `THIRD_PARTY_NOTICES.md` §4. Haze is consumed **only through
 * this kit**: this file is the source side, and
 * `AuraGlassSurface`'s backdrop mode is the consumer side; no
 * screen imports the library. (The house pattern is the window
 * route's: hosts ask [GlassBlurPolicy] and [GlassWindowBlur]
 * applies — no surface touches the platform setter itself.)
 *
 * How it wires:
 *
 * - A root (an activity shell) remembers one state with
 *   [rememberGlassBackdropState], provides it through
 *   [LocalGlassBackdrop], and marks its content as the capture
 *   source with [glassBackdropSource]. The content is the source;
 *   chrome floating over it consumes.
 * - A glass surface that opts in (`AuraGlassSurface(backdrop =
 *   true)`) reads the state from [LocalGlassBackdrop] and, when
 *   [AuraGlass.backdropRenders] says the platform renders the
 *   capture (a source is present and SDK ≥ 31), paints the
 *   captured content blurred at the house radius
 *   ([AuraGlass.BLUR_BEHIND_RADIUS_DP]) with the house grain
 *   ([AuraGlass.BACKDROP_NOISE_FACTOR]) *under* the unchanged
 *   recipe: the same tint at the same strength over it, then the
 *   edge, the sheen and the content, exactly as before.
 * - In every other case — no root provided a source, or the
 *   platform is pre-31 (where Haze itself would draw a translucent
 *   scrim) — the surface paints the pre-P1 chain verbatim. The
 *   fallback is invisible as a design change, the pattern the
 *   window route already uses for overlay and IME.
 *
 * What the capture can see: only Compose content of the same
 * window recorded through the source modifier. The activity
 * destinations are Compose, so the shell's content is capturable;
 * how much of the view-hosted content tree the capture reaches is
 * a rendering question the device pass judges, like every visual
 * claim in this phase. Dialog windows are *not* this file's
 * business: they are separate windows and frost through the
 * window route (the audit's route D, its own piece).
 *
 * In-flow surfaces stay sources, never consumers, by default: over
 * the app's flat background a backdrop blur is a visual no-op with
 * a real cost, and Mountain spends no blur there either (the
 * audit's §1.1: its in-flow cards are flat surface steps). The
 * opt-in is one parameter where a surface genuinely floats over
 * content.
 */
val LocalGlassBackdrop: ProvidableCompositionLocal<HazeState?> =
    compositionLocalOf { null }

/** The one backdrop state a root remembers and shares. */
@Composable
fun rememberGlassBackdropState(): HazeState = rememberHazeState()

/**
 * Marks the content under this modifier as the capture source for
 * [state]: the roots' one-line half of the wiring, so no root has
 * to name the library itself.
 */
fun Modifier.glassBackdropSource(state: HazeState): Modifier =
    hazeSource(state)
