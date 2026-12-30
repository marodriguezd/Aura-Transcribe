package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the bubble window's touch-dispatch contract behind the 1.3.0
 * tap failure (device-reported 2026-12-18: the bubble rendered and
 * followed its scope, but tapping it never opened the recording
 * surface and dragging never moved it).
 *
 * The mechanism, established against the shipped libraries'
 * bytecode: every Material3 `Surface` (material3 1.5.0) installs an
 * empty pointer-input block over its whole area; Compose UI 1.13.1's
 * `AndroidComposeView.dispatchTouchEvent` returns true whenever an
 * event was DISPATCHED to any pointer-input node, consumed or not;
 * and a `ViewGroup` whose child handles the DOWN never falls back to
 * its own `OnTouchListener` for that gesture. The pill's gestures
 * (tap, drag, hold-to-talk) live in the service's `PillTouchListener`
 * on the host `ComposeView`, so one `Surface` anywhere in the bubble
 * window's composition starves the listener of every touch on the
 * area it covers — the resting square covered the whole pill.
 *
 * `FloatingOverlayService` is Android-bound (no Robolectric in this
 * project), so the contract is pinned structurally, like
 * [LiveSubtitleSessionLifecycleTest]: the bubble window's
 * compositions must paint with
 * [com.marodriguezd.auratranscribe.ui.bubble.BubbleSurface] or —
 * while the card wore the kit's surface (V5's glass, then
 * wave 1's opaque monolith) —
 * [com.marodriguezd.auratranscribe.ui.theme.AuraSurface],
 * which paints with `BubbleSurface`'s exact chain and likewise
 * installs no pointer-input node. Since wave 4 the card paints
 * through `BubbleSurface` itself, in the Ruta B family; the one
 * deliberate pointer consumer on the pill body stays the action
 * circles' `clickable`, and the service must keep installing
 * its listener on the host view.
 */
class BubbleTouchDispatchContractTest {

    private fun bubbleFile(name: String): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/ui/bubble/$name"
    )

    @Test
    fun bubbleWindowCompositionsContainNoMaterialSurface() {
        // A plain `Surface(` call — not `BubbleSurface(`, whose name
        // ends in the same word — anywhere in the window's
        // compositions reintroduces the touch blocker.
        val plainSurfaceCall = Regex("(?<![A-Za-z])Surface\\s*\\(")
        for (name in listOf(
            "BubblePill.kt",
            "BubbleCard.kt",
            "BubbleOverlayRoot.kt",
            "BubbleDismissTargetContent.kt",
            "BubbleSurface.kt",
        )) {
            val source = bubbleFile(name)
            assertFalse(
                "$name imports Material3 Surface",
                source.contains("import androidx.compose.material3.Surface"),
            )
            assertFalse(
                "$name composes a Material3 Surface",
                plainSurfaceCall.containsMatchIn(source),
            )
        }
    }

    @Test
    fun bubbleSurfaceInstallsNoPointerInput() {
        // The replacement surface must stay dispatch-transparent:
        // any pointer-input modifier on it reclaims the touches the
        // host listener exists to receive.
        val source = bubbleFile("BubbleSurface.kt")
        assertFalse(source.contains("pointerInput("))
        assertFalse(source.contains("androidx.compose.ui.input.pointer"))
    }

    @Test
    fun monolithSurfaceInstallsNoPointerInput() {
        // V5 painted the card with the visual phase's glass and
        // wave 1 re-seats it as the kit's opaque monolith, so the
        // contract extends to it: the surface must stay
        // dispatch-transparent in exactly the same way (its paint
        // chain is BubbleSurface's — see its doc).
        // VisualFoundationContractTest pins the same property from
        // the kit's side; here it is pinned as the bubble window's
        // own contract, so a kit change that broke dispatch would
        // fail the window's suite by name.
        val source = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "ui/theme/AuraSurface.kt"
        )
        assertFalse(source.contains("pointerInput("))
        assertFalse(source.contains("androidx.compose.ui.input.pointer"))
        assertFalse(source.contains("import androidx.compose.material3.Surface"))
    }

    @Test
    fun pillAndCardPaintTheRutaBFamily() {
        // The materials, pinned per the maintainer's Ruta B verdict
        // (2026-12-27): the pill's listening surfaces compose the
        // concentric acoustic chamber, NOT the tinted glass — on
        // device the glass washed the resting square out over light
        // apps. The card kept the glass until wave 1, wore the
        // opaque floating monolith until wave 4, and since wave 4
        // wears the family itself: the bezel body on the
        // expanded-card squircle through BubbleSurface, with the
        // acoustic well as its header band (audit D-33).
        val pill = bubbleFile("BubblePill.kt")
        assertFalse(pill.contains("AuraSurface("))
        assertTrue(pill.contains("ChamberSurface("))
        val card = bubbleFile("BubbleCard.kt")
        assertTrue(card.contains("BubbleSurface("))
        assertTrue(card.contains("AuraSquircleCardExp"))
        assertTrue(card.contains("AuraBubbleTokens.BezelBase"))
        assertFalse(card.contains("AuraSurface("))
        assertFalse(card.contains("AuraSurfaceTier"))
    }

    @Test
    fun actionTilesWearTheSeedsFullQuadrantSpan() {
        // The capsule's action tiles (cancel, confirm/busy and the
        // M8 copy tile, all through the one ActionTile) are 48 dp
        // seats whose Lamé span is the seed's 24 dp quadrant
        // semi-axis — AuraSquircleSmall capped at h/2, n = 3,7
        // (SEMILLA-BURBUJA §2). The seat once passed 14 dp, the
        // token's equivalent radius mistaken for the span, and the
        // tiles rendered with half the mandated corner depth
        // (re-audit R-01b, measured on device).
        val pill = bubbleFile("BubblePill.kt")
        assertTrue(pill.contains("AuraSquircleShape(24.dp, 3.7f)"))
        assertFalse(pill.contains("AuraSquircleShape(14.dp"))
    }

    @Test
    fun restingSeatReassertsFullAlpha() {
        // The seed fixes the resting bubble opaque (SEMILLA-BURBUJA
        // §4.1: bisel opaco, alpha = 1.0f; §4.2: la marca a 10,46:1;
        // LENGUAJE §1.1: el único material 100 % opaco). No code in
        // the window may attenuate the resting square: the tokens
        // are full-alpha literals and the resting composable paints
        // with no alpha of its own, so the only writers that can
        // reach the square are the host view's transient fades —
        // and the dock, the audited resting state, disowns their
        // residue by re-asserting the full alpha, the touch-down
        // reset's twin. The window params never take an alpha at
        // all. Re-audit nº 3 (N-02) measured the docked square at
        // alpha ≈ 0.30 on device (bezel, well and mark all at
        // 0,28–0,31 × their tokens) beside a capsule at 100 %.
        val service = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.kt"
        )
        val dock = service.substringAfter("private fun applyRestingAppearance")
            .substringBefore("private fun applyPillAppearance")
        assertTrue(dock.contains("mOverlayView?.alpha = 1.0f"))
        assertFalse(service.contains("mParams?.alpha"))
        val pill = bubbleFile("BubblePill.kt")
        val resting = pill.substringAfter("private fun RestingSquare")
            .substringBefore("private fun DeliveryCheckGlyph")
        assertFalse(resting.contains(".alpha("))
        assertFalse(resting.contains("graphicsLayer"))
    }

    @Test
    fun pillBodyKeepsOnlyTheCirclesClickable() {
        // The View-era fall-through, restated: the pill body itself
        // installs no gesture handling; the two action circles are
        // the one deliberate consumer, exactly the XML era's
        // clickable circle wrappers.
        val source = bubbleFile("BubblePill.kt")
        assertTrue(source.contains(".clickable(onClick = onClick)"))
        assertFalse(source.contains("detectTapGestures"))
        assertFalse(source.contains("detectDragGestures"))
    }

    @Test
    fun serviceInstallsThePillTouchListenerOnTheHostView() {
        val source = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/FloatingOverlayService.kt"
        )
        assertTrue(source.contains("mOverlayView?.setOnTouchListener(PillTouchListener())"))
    }
}
