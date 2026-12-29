package com.marodriguezd.auratranscribe.ui.theme

import kotlin.math.max
import kotlin.math.roundToInt

/** The four window kinds a glass surface can live in. */
enum class GlassWindowKind {
    /** A normal activity window: the app's own screens. */
    ACTIVITY,

    /** A `WindowManager` overlay the app owns end to end (the
     * bubble, the subtitle strip): its `LayoutParams` are ours. */
    OVERLAY,

    /** The `InputMethodService` window: a service-owned
     * `SoftInputWindow` (a `Dialog`) whose `LayoutParams` the
     * service itself sets; our input view is attached into it. */
    IME,

    /** A dialog's own window: a Compose `Dialog`'s window or a
     * classic alert dialog's. A dialog is a separate platform
     * window whose attributes the app writes once the dialog is
     * shown, so what sits behind it — the app's own activity
     * included — is behind a window the app controls. */
    DIALOG,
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
 * - **IME → [GlassMechanism.BACKDROP_BLUR] when the platform
 *   offers it** (revised by the V6R piece, 2026-12-19, on platform
 *   evidence V0 did not have). The IME window is not the
 *   framework's in the way V0 assumed: `InputMethodService`
 *   creates its `SoftInputWindow` — a `Dialog` — in the service's
 *   own process and sets its `LayoutParams` itself
 *   (`initSoftInputWindow` writes type, size, gravity and insets
 *   through `Window.setAttributes`), and the one framework
 *   callback that reconfigures it, `onConfigureWindow`, adjusts
 *   the layout size only — nothing in AOSP strips or resets
 *   window flags or the blur-behind radius on it. Blur-behind is
 *   a window-level `SurfaceFlinger` effect keyed off the window's
 *   own `LayoutParams` (`FLAG_BLUR_BEHIND` +
 *   `setBlurBehindRadius`); the AOSP window-blurs documentation
 *   scopes it by API level and the device's cross-window-blur
 *   state, never by window type. So the IME takes the overlay's
 *   route and the overlay's honesty: the knobs are applied by the
 *   service that owns the window, gated at runtime by
 *   `WindowManager.isCrossWindowBlurEnabled()`, and where the
 *   platform does not offer cross-window blur (pre-31, GPU or
 *   battery-saver limits, an OEM that declines) the tint alone
 *   carries the recipe, unchanged — the fallback is the V0–V6
 *   behaviour, not a fake blur. Final proof is the device pass,
 *   as with every window claim in this phase.
 * - **OVERLAY → [GlassMechanism.BACKDROP_BLUR] when the platform
 *   offers it.** The overlay's `LayoutParams` are ours, and the
 *   route is platform API since API 31: `FLAG_BLUR_BEHIND` +
 *   `setBlurBehindRadius`, gated at runtime by
 *   `WindowManager.isCrossWindowBlurEnabled()` (the device can
 *   disable cross-window blur; then the tint alone carries the
 *   recipe, unchanged). The tint paints identically in both
 *   mechanisms — blur only softens the translucent fraction — so
 *   the fallback is invisible as a design change.
 * - **DIALOG → [GlassMechanism.BACKDROP_BLUR] when the platform
 *   offers it** (the polish pass's route D, 2026-12-19). A dialog
 *   is its own platform window — a Compose `Dialog`'s window,
 *   reached through its `DialogWindowProvider`, or a classic
 *   alert dialog's window once shown — and the app writes its
 *   attributes, so the blur-behind route is the overlay's, with
 *   the overlay's gates. (Route D's applier, `DialogGlassFrost`,
 *   was retired with the glass kit in wave 1 of the Verdigrís
 *   Acústico language: dialogs no longer frost, and this kind
 *   stays in the matrix — unused — until the waves that own the
 *   window services settle the policy's final shape.) This is
 *   the modal case Mountain's sheets
 *   measure (the screen behind known but unreadable): on the
 *   platform side `SurfaceFlinger` blurs whatever sits behind the
 *   dialog window, the app's own activity included, and the blur
 *   reads through the window's translucent surround — a Compose
 *   dialog's scrim region — while the dialog's own material,
 *   contents and behaviour stay exactly as authored. Where the
 *   platform offers no cross-window blur the verdict is the tint,
 *   which for a dialog means today's rendering untouched: the
 *   fallback is the dialog as it has always been, not a fake
 *   blur. Final proof is the device pass, as with every window
 *   claim in this phase.
 *
 * This object is pure (no Android imports) so the matrix is a JVM
 * test, not a hope: `GlassBlurPolicyTest`. The window-side flag
 * application lives in [GlassWindowBlur]; no composable touches
 * it — blur is a window property, not a paint property. The
 * policy and its applier are the glass era's remainder in the
 * window services (the bubble, the IME, the live subtitles),
 * whose own waves (4 and 5 of the language) retire or re-seat
 * them; the Compose half's blur is already gone.
 */
object GlassBlurPolicy {

    /** `FLAG_BLUR_BEHIND`, `setBlurBehindRadius` and
     * `isCrossWindowBlurEnabled` all arrived in API 31. */
    const val CROSS_WINDOW_BLUR_MIN_SDK: Int = 31

    /** The house blur-behind radius (dp) the selected mechanism
     * applies, converted with the display density at the call
     * site. It lived on the retired glass token object until
     * wave 1; the policy is its remaining owner. */
    const val BLUR_BEHIND_RADIUS_DP: Float = 24f

    fun mechanism(
        kind: GlassWindowKind,
        sdkInt: Int,
        crossWindowBlurEnabled: Boolean,
    ): GlassMechanism = when (kind) {
        GlassWindowKind.ACTIVITY -> GlassMechanism.TINTED_TRANSLUCENCY
        GlassWindowKind.IME -> backdropBlurWhenOffered(sdkInt, crossWindowBlurEnabled)
        GlassWindowKind.OVERLAY -> backdropBlurWhenOffered(sdkInt, crossWindowBlurEnabled)
        GlassWindowKind.DIALOG -> backdropBlurWhenOffered(sdkInt, crossWindowBlurEnabled)
    }

    /** The shared gate of the window kinds whose `LayoutParams`
     * the app sets itself: real blur only on the API 31+ route
     * with the device's cross-window blur on. */
    private fun backdropBlurWhenOffered(
        sdkInt: Int,
        crossWindowBlurEnabled: Boolean,
    ): GlassMechanism =
        if (sdkInt >= CROSS_WINDOW_BLUR_MIN_SDK && crossWindowBlurEnabled) {
            GlassMechanism.BACKDROP_BLUR
        } else {
            GlassMechanism.TINTED_TRANSLUCENCY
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
            max(1, (BLUR_BEHIND_RADIUS_DP * density).roundToInt())
        } else {
            0
        }
}
