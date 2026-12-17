package com.marodriguezd.auratranscribe

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.marodriguezd.auratranscribe.ui.bubble.BubbleAnnouncement
import com.marodriguezd.auratranscribe.ui.bubble.BubbleComposeHost
import com.marodriguezd.auratranscribe.ui.bubble.BubbleGlyph
import com.marodriguezd.auratranscribe.ui.bubble.BubblePill
import com.marodriguezd.auratranscribe.ui.bubble.BubblePillState
import com.marodriguezd.auratranscribe.ui.bubble.BubbleRightCircle
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/**
 * SPIKE (P4) — entry point and policy adapter for the Compose bubble
 * prototype. NOT wired into [FloatingOverlayService]: the production
 * bubble is untouched by this piece. The implementation PR deletes
 * this object, moves [pillState] into the service where
 * `updatePillGlyph()` lives today, and constructs the host where
 * `setupOverlayView()` inflates the XML today.
 *
 * [pillState] is the seam the whole design hangs on: it is
 * `updatePillGlyph()`'s decision block with the view writes removed —
 * the same [OverlayPillPolicy] calls, in the same order, over the same
 * inputs — producing the immutable [BubblePillState] the composable
 * paints. Everything else the service does (window params, gestures,
 * the 400 ms IME poll, scope and snooze) never touches the painted
 * content and stays exactly where it is.
 */
object BubbleComposeSpike {

    /**
     * The overlay window contract, copied value-for-value from
     * `FloatingOverlayService.createWindowParams()`: the Compose host's
     * view goes into the SAME window — same type, same flags, same
     * gravity — so nothing about the window (focusability, insets
     * behaviour, z-order) changes when the content becomes Compose.
     */
    fun windowParams(x: Int, y: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }

    /**
     * Builds a ready-to-attach host: lifecycle created, content set.
     * The caller (today: nobody — the spike is not wired in; in the
     * implementation: the service) adds [BubbleComposeHost.view] to
     * the window with [windowParams], and calls
     * [BubbleComposeHost.dispose] from its own teardown.
     *
     * The context must be the same themed context the production
     * inflater uses (`ThemePrefs.wrapForNight` +
     * `ContextThemeWrapper(AppTheme)` in `inflateThemedOverlay()`):
     * vector drawables and the legacy attr lookups inside the
     * composition resolve against it, while the Material colours come
     * from [AuraTheme].
     */
    fun createHost(context: Context): BubbleComposeHost {
        val host = BubbleComposeHost(context)
        host.create()
        host.setContent {
            val state by host.pillState.collectAsState()
            val level by host.audioLevel.collectAsState()
            AuraTheme {
                BubblePill(state = state, level = level)
            }
        }
        return host
    }

    /**
     * Adapter: the service's five pill inputs → the snapshot. Mirrors
     * the policy calls in `updatePillGlyph()` one for one:
     * [OverlayPillPolicy.restingSurface] picks the surface,
     * [OverlayPillPolicy.restingGlyph] / [OverlayPillPolicy.glyph] the
     * glyph, [OverlayPillPolicy.showsRestingBadge] /
     * [OverlayPillPolicy.showsRestingPasteBadge] the badges (resting
     * surface only), [OverlayPillPolicy.showsCancel] /
     * [OverlayPillPolicy.rightCircle] the action circles, and
     * [OverlayPillPolicy.restingAnnouncement] the TalkBack text.
     */
    fun pillState(
        recording: Boolean,
        resultPending: Boolean,
        panelOpen: Boolean,
        transcriptWaiting: Boolean,
        accessibilityMissing: Boolean,
    ): BubblePillState {
        val resting = OverlayPillPolicy.restingSurface(recording, resultPending, panelOpen)
        val glyph = if (resting) {
            OverlayPillPolicy.restingGlyph()
        } else {
            OverlayPillPolicy.glyph(recording, resultPending, transcriptWaiting, accessibilityMissing)
        }
        return BubblePillState(
            glyph = BubbleGlyph.valueOf(glyph.name),
            restingSurface = resting,
            showsCancel = OverlayPillPolicy.showsCancel(recording, resultPending),
            rightCircle = BubbleRightCircle.valueOf(
                OverlayPillPolicy.rightCircle(recording, resultPending).name
            ),
            restingBadge = resting && OverlayPillPolicy.showsRestingBadge(accessibilityMissing),
            pasteBadge = resting && OverlayPillPolicy.showsRestingPasteBadge(transcriptWaiting),
            announcement = if (resting) {
                BubbleAnnouncement.valueOf(
                    OverlayPillPolicy.restingAnnouncement(transcriptWaiting, accessibilityMissing).name
                )
            } else {
                null
            },
        )
    }

    /**
     * Spike instrumentation for the touch claim: installs an observing
     * touch listener on the host view that records every action and
     * consumes NOTHING (returns false), demonstrating that a view-level
     * listener on the [androidx.compose.ui.platform.ComposeView] sees
     * the full event stream the composition does not consume —
     * `BubblePill` installs no pointer-input handlers on the pill body.
     * Production attaches the service's `PillTouchListener` instead,
     * which returns true and drives the window params; the dispatch
     * path is the same one today's root view uses.
     */
    fun observeTouches(host: BubbleComposeHost, sink: (Int) -> Unit) {
        host.view.setOnTouchListener { _, event ->
            sink(event.actionMasked)
            false
        }
    }
}
