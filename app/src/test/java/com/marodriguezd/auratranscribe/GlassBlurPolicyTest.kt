package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.theme.GlassBlurPolicy
import com.marodriguezd.auratranscribe.ui.theme.GlassMechanism
import com.marodriguezd.auratranscribe.ui.theme.GlassWindowKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The blur policy's matrix (visual phase V0, IME row revised by
 * V6R, DIALOG row added by the polish pass's route D): real
 * backdrop blur is selected only where its route is
 * platform-guaranteed — a window whose `LayoutParams` the app
 * itself sets (the overlay, the IME's service-owned
 * `SoftInputWindow`, a dialog's own window), on API 31+, with
 * the device's cross-window blur on. Everywhere else the tinted
 * translucency carries the recipe. The reasoning per kind is in
 * [GlassBlurPolicy]'s doc; this test is the matrix itself.
 */
class GlassBlurPolicyTest {

    private val sdks = listOf(26, 30, 31, 37)
    private val switches = listOf(false, true)

    @Test
    fun activityIsAlwaysTintedTranslucency() {
        // No in-composition backdrop API exists in the pinned
        // Compose BOM, and window blur-behind blurs behind the
        // window, not the app's own content inside it.
        for (sdk in sdks) for (enabled in switches) {
            assertEquals(
                GlassMechanism.TINTED_TRANSLUCENCY,
                GlassBlurPolicy.mechanism(GlassWindowKind.ACTIVITY, sdk, enabled),
            )
        }
    }

    @Test
    fun imeBlursOnlyWhenThePlatformOffersIt() {
        // V6R: the IME window is the service's own SoftInputWindow
        // (a Dialog) whose LayoutParams the service sets — the
        // same blur-behind route as the overlay's, with the same
        // gates. Below them the tint stands alone, as in V0–V6.
        assertEquals(
            GlassMechanism.BACKDROP_BLUR,
            GlassBlurPolicy.mechanism(GlassWindowKind.IME, 37, true),
        )
        assertEquals(
            GlassMechanism.BACKDROP_BLUR,
            GlassBlurPolicy.mechanism(GlassWindowKind.IME, 31, true),
        )
        assertEquals(
            GlassMechanism.TINTED_TRANSLUCENCY,
            GlassBlurPolicy.mechanism(GlassWindowKind.IME, 37, false),
        )
        assertEquals(
            GlassMechanism.TINTED_TRANSLUCENCY,
            GlassBlurPolicy.mechanism(GlassWindowKind.IME, 30, true),
        )
        assertEquals(
            GlassMechanism.TINTED_TRANSLUCENCY,
            GlassBlurPolicy.mechanism(GlassWindowKind.IME, 26, true),
        )
    }

    @Test
    fun overlayBlursOnlyWhenThePlatformOffersIt() {
        assertEquals(
            GlassMechanism.BACKDROP_BLUR,
            GlassBlurPolicy.mechanism(GlassWindowKind.OVERLAY, 37, true),
        )
        assertEquals(
            GlassMechanism.BACKDROP_BLUR,
            GlassBlurPolicy.mechanism(GlassWindowKind.OVERLAY, 31, true),
        )
        assertEquals(
            GlassMechanism.TINTED_TRANSLUCENCY,
            GlassBlurPolicy.mechanism(GlassWindowKind.OVERLAY, 37, false),
        )
        assertEquals(
            GlassMechanism.TINTED_TRANSLUCENCY,
            GlassBlurPolicy.mechanism(GlassWindowKind.OVERLAY, 30, true),
        )
        assertEquals(
            GlassMechanism.TINTED_TRANSLUCENCY,
            GlassBlurPolicy.mechanism(GlassWindowKind.OVERLAY, 26, true),
        )
    }

    @Test
    fun dialogBlursOnlyWhenThePlatformOffersIt() {
        // Route D: a dialog is its own platform window whose
        // attributes the app writes once it is shown — the
        // overlay's blur-behind route, with the overlay's gates.
        // Below them the dialog renders exactly as it always has.
        assertEquals(
            GlassMechanism.BACKDROP_BLUR,
            GlassBlurPolicy.mechanism(GlassWindowKind.DIALOG, 37, true),
        )
        assertEquals(
            GlassMechanism.BACKDROP_BLUR,
            GlassBlurPolicy.mechanism(GlassWindowKind.DIALOG, 31, true),
        )
        assertEquals(
            GlassMechanism.TINTED_TRANSLUCENCY,
            GlassBlurPolicy.mechanism(GlassWindowKind.DIALOG, 37, false),
        )
        assertEquals(
            GlassMechanism.TINTED_TRANSLUCENCY,
            GlassBlurPolicy.mechanism(GlassWindowKind.DIALOG, 30, true),
        )
        assertEquals(
            GlassMechanism.TINTED_TRANSLUCENCY,
            GlassBlurPolicy.mechanism(GlassWindowKind.DIALOG, 26, true),
        )
    }

    @Test
    fun radiusFollowsTheMechanismAndTheDensity() {
        assertEquals(
            48,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.OVERLAY, 37, true, 2.0f),
        )
        assertEquals(
            24,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.OVERLAY, 37, true, 1.0f),
        )
        assertEquals(
            12,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.OVERLAY, 37, true, 0.5f),
        )
        // A selected blur never rounds away to nothing.
        assertEquals(
            1,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.OVERLAY, 37, true, 0.01f),
        )
        // Every tinted-translucency verdict is a zero radius, so
        // applying it clears a previously set blur.
        assertEquals(
            0,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.OVERLAY, 37, false, 2.0f),
        )
        // The IME shares the overlay's radius when its route is
        // selected, and clears it under the tint verdict.
        assertEquals(
            48,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.IME, 37, true, 2.0f),
        )
        assertEquals(
            0,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.IME, 37, false, 2.0f),
        )
        // The dialog likewise: the house radius when its route is
        // selected, zero — a cleared window — under the tint.
        assertEquals(
            48,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.DIALOG, 37, true, 2.0f),
        )
        assertEquals(
            0,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.DIALOG, 37, false, 2.0f),
        )
        assertEquals(
            0,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.DIALOG, 30, true, 2.0f),
        )
        assertEquals(
            0,
            GlassBlurPolicy.blurBehindRadiusPx(GlassWindowKind.ACTIVITY, 37, true, 2.0f),
        )
    }
}
