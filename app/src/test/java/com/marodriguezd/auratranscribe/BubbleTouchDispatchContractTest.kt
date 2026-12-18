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
 * compositions must paint with [com.marodriguezd.auratranscribe.ui.bubble.BubbleSurface]
 * (which installs no pointer-input node), the one deliberate pointer
 * consumer on the pill body stays the action circles' `clickable`,
 * and the service must keep installing its listener on the host
 * view.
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
