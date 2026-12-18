package com.marodriguezd.auratranscribe.ui.theme

import kotlin.math.max
import kotlin.math.roundToInt

/** The three window kinds a glass surface can live in. */
enum class GlassWindowKind {
    /** A normal activity window: the app's own screens. */
    ACTIVITY,

    /** A `WindowManager` overlay the app owns end to end (the
     * bubble, the subtitle strip): its `LayoutParams` are ours. */
    OVERLAY,

    /** The `InputMethodService` window: the framework owns it and
     * attaches our input view into its own container. */
    IME,
}

/** How the glass's backdrop is produced behind the shared tint. */
enum class GlassMechanism {
    /** The platform blurs what sits behind the window
     * (`FLAG_BLUR_BEHIND` + a blur-behind radius). */
    BACKDROP_BLUR,

    /** The tint alone: a translucent slate-green layer with the
     * recipe's edge and sheen. Always available, zero platform
     * cooperation, and the recipe's default. */
    TINTED_TRANSLUCENCY,
}

/**
 * Which blur mechanism each window kind gets — decided by what the
 * platform guarantees, measured against the shipped libraries and
 * the API 37.2 platform jar, not by taste:
 *
 * - **ACTIVITY → [GlassMechanism.TINTED_TRANSLUCENCY].** The glass
 *   inside an activity sits over the app's *own* content in the same
 *   window. Compose UI 1.13.1 (the pinned BOM) ships no
 *   in-composition backdrop-blur API at all — no `drawBackdrop`, no
 *   backdrop effect in the AAR — and the platform's blur-behind
 *   blurs what is behind the *window* (other apps), not content
 *   inside it. There is no route to a real in-window backdrop blur;
 *   over the app's own #11131A background the tint composite is
 *   pixel-for-pixel the board's glass anyway.
 * - **IME → [GlassMechanism.TINTED_TRANSLUCENCY].** The framework
 *   owns the IME window (`TYPE_INPUT_METHOD`); whether blur-behind
 *   is honoured for it is not platform-guaranteed, cannot be proven
 *   from the host, and the window is the one the 1.3.1 hotfix just
 *   stabilised. Conservative by the phase's rule: approximation
 *   first; real blur only where its route is guaranteed.
 * - **OVERLAY → [GlassMechanism.BACKDROP_BLUR] when the platform
 *   offers it.** The overlay's `LayoutParams` are ours, and the
 *   route is platform API since API 31: `FLAG_BLUR_BEHIND` +
 *   `setBlurBehindRadius`, gated at runtime by
 *   `WindowManager.isCrossWindowBlurEnabled()` (the device can
 *   disable cross-window blur; then the tint alone carries the
 *   recipe, unchanged). The tint paints identically in both
 *   mechanisms — blur only softens the translucent fraction — so
 *   the fallback is invisible as a design change.
 *
 * This object is pure (no Android imports) so the matrix is a JVM
 * test, not a hope: `GlassBlurPolicyTest`. The window-side flag
 * application lives in [GlassWindowBlur]; the composable
 * (`AuraGlassSurface`) never touches it — blur is a window
 * property, not a paint property.
 */
object GlassBlurPolicy {

    /** `FLAG_BLUR_BEHIND`, `setBlurBehindRadius` and
     * `isCrossWindowBlurEnabled` all arrived in API 31. */
    const val CROSS_WINDOW_BLUR_MIN_SDK: Int = 31

    fun mechanism(
        kind: GlassWindowKind,
        sdkInt: Int,
        crossWindowBlurEnabled: Boolean,
    ): GlassMechanism = when (kind) {
        GlassWindowKind.ACTIVITY -> GlassMechanism.TINTED_TRANSLUCENCY
        GlassWindowKind.IME -> GlassMechanism.TINTED_TRANSLUCENCY
        GlassWindowKind.OVERLAY ->
            if (sdkInt >= CROSS_WINDOW_BLUR_MIN_SDK && crossWindowBlurEnabled) {
                GlassMechanism.BACKDROP_BLUR
            } else {
                GlassMechanism.TINTED_TRANSLUCENCY
            }
    }

    /**
     * The blur-behind radius in physical pixels for [kind] under the
     * given conditions, or 0 when the selected mechanism is the tint
     * alone (0 is also how a previously set radius is cleared).
     * Never negative; a positive mechanism result is at least 1 px.
     */
    fun blurBehindRadiusPx(
        kind: GlassWindowKind,
        sdkInt: Int,
        crossWindowBlurEnabled: Boolean,
        density: Float,
    ): Int =
        if (mechanism(kind, sdkInt, crossWindowBlurEnabled) == GlassMechanism.BACKDROP_BLUR) {
            max(1, (AuraGlass.BLUR_BEHIND_RADIUS_DP * density).roundToInt())
        } else {
            0
        }
}
