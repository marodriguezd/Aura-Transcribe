package com.marodriguezd.auratranscribe

import android.content.Context
import android.graphics.Paint
import android.graphics.PixelFormat
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.marodriguezd.auratranscribe.ui.subtitles.SubtitleCaption
import com.marodriguezd.auratranscribe.ui.subtitles.SubtitleCaptionState
import com.marodriguezd.auratranscribe.ui.subtitles.SubtitleComposeHost
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import kotlin.math.max
import kotlin.math.min

/**
 * Display seam between [LiveSubtitleService] and the Compose caption
 * surface (`ui/subtitles/`): everything the service hands to its
 * [SubtitleComposeHost]. The service's display logic is ported here
 * minus its view writes, so the parity claim is checkable in code:
 * same inputs → same [SubtitleCaptionState] the `TextView` showed.
 *
 * What stays in the service (as caller state): the stabilizer, the
 * committed/segment buffers, the session generations, the
 * monotonic-display guard and the translation orchestration. What
 * lives here: only the final `setText` replacements — the snapshots
 * computed by the windowing ports below — plus the window params,
 * the overflow-cut measurer, the drag listener and the host factory.
 */
object SubtitleCaptionAdapter {

    private const val TAG = "LiveSubtitleService"

    // ------------------------------------------------------------------
    // (a) The window: the service's LayoutParams, value for value.
    // ------------------------------------------------------------------

    /**
     * `LiveSubtitleService.setupOverlay()`'s window params, copied
     * value for value: MATCH_PARENT × WRAP_CONTENT,
     * TYPE_APPLICATION_OVERLAY, NOT_FOCUSABLE | LAYOUT_IN_SCREEN |
     * KEEP_SCREEN_ON, TRANSLUCENT, gravity BOTTOM, y from
     * [SubtitlePrefs.getOverlayY]. The window does not change; only
     * what is painted inside it does. (The one post-build touch is
     * the service's, not this factory's: the visual phase's window
     * blur, applied to the returned params through the glass
     * policy before `addView` — a flag on the same params, like
     * the bubble service's, never a different window.)
     */
    fun windowParams(overlayY: Int): WindowManager.LayoutParams {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        )
        params.gravity = Gravity.BOTTOM
        params.y = overlayY
        return params
    }

    // ------------------------------------------------------------------
    // (b) Measurement: the overflow cut, with the service's own layout.
    // ------------------------------------------------------------------

    /**
     * The max-lines overflow cut the windowing math needs: how many
     * leading characters of [visible] to drop so the remainder fits
     * [maxLines] rendered lines. Abstracted so the windowing ports
     * below stay pure text functions, testable without a view.
     */
    fun interface CaptionCutMeasurer {
        fun overflowCut(visible: String, maxLines: Int): Int
    }

    /**
     * The service's `overflowCut()` verbatim, minus the view reads:
     * a standalone [StaticLayout] over the caption paint at the
     * caption's text width. Same paint + same width + same text →
     * same line count → same cut, by construction — it is the same
     * algorithm over the same inputs, not a re-implementation.
     *
     * Parity trap, kept deliberately: the service builds this layout
     * with the [StaticLayout.Builder] defaults, while the on-screen
     * `TextView` displayed with `breakStrategy="simple"` from the
     * XML. The two layouts can therefore break lines differently at
     * the margins. This port preserves the quirk; "fixing" it here
     * would change the cuts the app has always shown.
     *
     * The width arrives through [widthProvider] because in the
     * Compose world the text width exists only once the caption has
     * been measured on screen: the provider returns the composition's
     * real text width (reported by the caption's `onSizeChanged`),
     * the value the old code read as `TextView.getWidth()` minus its
     * (zero) padding. Until the first measurement reports, the
     * provider returns 0 and the cut is 0 — the same answer the old
     * `width <= 0` guard produced.
     */
    class StaticLayoutCaptionMeasurer(
        private val paint: TextPaint,
        private val widthProvider: () -> Int,
    ) : CaptionCutMeasurer {
        override fun overflowCut(visible: String, maxLines: Int): Int {
            val widthPx = widthProvider()
            if (widthPx <= 0 || visible.isEmpty()) return 0
            val layout = StaticLayout.Builder
                .obtain(visible, 0, visible.length, paint, widthPx)
                .build()
            val lineCount = layout.lineCount
            return if (lineCount > maxLines) layout.getLineStart(lineCount - maxLines) else 0
        }
    }

    /**
     * The caption paint as the XML declared it: 18 sp, default
     * typeface, anti-aliased — what `TextView.getPaint()` carried for
     * `service_subtitle.xml`'s text view. (The display shadow is not
     * part of the paint's measurement and is not reproduced here; the
     * composable paints it as a style shadow.)
     */
    fun captionPaint(context: Context): TextPaint {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        paint.textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 18f, context.resources.displayMetrics,
        )
        return paint
    }

    // ------------------------------------------------------------------
    // (b) The windowing ports: renderTranslatedCaption / updateDisplay
    //     with the setText calls replaced by the returned snapshot.
    // ------------------------------------------------------------------

    /**
     * `renderTranslatedCaption()`'s windowing, line for line: assemble
     * buffer text + tail, resolve the visible window through
     * [CaptionWindow], apply the overflow cut, and locate the tail
     * inside the window. Returns the snapshot to push and the new
     * window start the caller stores back into its
     * [CaptionSegmentBuffer] (the service's `setWindowStart` writes).
     * The span the service built is the tail range clamped to the
     * visible text; the tail is a suffix of the full text, so in the
     * snapshot "from [SubtitleCaptionState.partialTailStart] to the
     * end" is that same range.
     */
    fun translatedState(
        bufferText: String,
        tail: String,
        windowStart: Int,
        maxLines: Int,
        measurer: CaptionCutMeasurer,
    ): Pair<SubtitleCaptionState, Int> {
        val full = StringBuilder(bufferText)
        val hasTail = tail.isNotEmpty()
        val tailStart = full.length
        if (hasTail) full.append(tail)
        val text = full.toString()
        if (text.isEmpty()) return SubtitleCaptionState.EMPTY to windowStart

        var start = CaptionWindow.visibleStart(text, windowStart)
        var visible = text.substring(start)
        var tailVisibleStart = CaptionWindow.tailIndex(tailStart, start)

        if (maxLines > 0) {
            val cut = measurer.overflowCut(visible, maxLines)
            if (cut > 0) {
                start = CaptionWindow.advance(start, cut, text.length)
                visible = text.substring(start)
                tailVisibleStart = CaptionWindow.tailIndex(tailStart, start)
            }
        }

        val state = if (!hasTail || tailVisibleStart < 0 || tailVisibleStart >= visible.length) {
            SubtitleCaptionState(visible)
        } else {
            SubtitleCaptionState(visible, tailVisibleStart)
        }
        return state to start
    }

    /**
     * `updateDisplay()`'s windowing, line for line (the non-translation
     * path): the caller assembles `full` (committed text + partial) and
     * keeps the monotonic guard — both are service state and stay
     * there. Returns the snapshot and the new absolute window start
     * (the service's `mWindowStartAbs` write). With `maxLines <= 0`
     * the service set the full text uncut; so does this.
     */
    fun plainState(
        full: String,
        windowStartAbs: Long,
        committedBase: Long,
        maxLines: Int,
        measurer: CaptionCutMeasurer,
    ): Pair<SubtitleCaptionState, Long> {
        if (maxLines <= 0) return SubtitleCaptionState(full) to windowStartAbs
        val from = CaptionWindow.clamp(windowStartAbs - committedBase, full.length)
        val rel = CaptionWindow.skipSpaces(full, from)
        var visible = full.substring(rel)
        var newStartAbs = windowStartAbs
        val cut = measurer.overflowCut(visible, maxLines)
        if (cut > 0) {
            visible = visible.substring(cut)
            newStartAbs = committedBase + rel + cut
        }
        return SubtitleCaptionState(visible) to newStartAbs
    }

    // ------------------------------------------------------------------
    // Touch: the drag listener attaches to the host view unchanged.
    // ------------------------------------------------------------------

    /**
     * `makeOverlayDraggable()`'s listener, ported as a factory: it
     * operates on the window [params] and the view's height, never on
     * the painted content, so it attaches to the host's `ComposeView`
     * exactly as it attached to the inflated root. Dispatch parity:
     * the close button inside the composition consumes its own taps
     * (as the XML button did), everything else reaches this listener.
     * [persistY] is the service's `SubtitlePrefs.setOverlayY` write
     * on UP/CANCEL.
     */
    fun dragListener(
        windowManager: WindowManager,
        params: WindowManager.LayoutParams,
        persistY: (Int) -> Unit,
    ): View.OnTouchListener {
        return object : View.OnTouchListener {
            private var downRawY = 0f
            private var downParamsY = 0

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawY = event.rawY
                        downParamsY = params.y
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val maxY = v.resources.displayMetrics.heightPixels - v.height
                        params.y = max(0, min(maxY, downParamsY + (downRawY - event.rawY).toInt()))
                        try {
                            windowManager.updateViewLayout(v, params)
                        } catch (e: RuntimeException) {
                            Log.w(TAG, "updateViewLayout failed while dragging subtitle overlay", e)
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        v.performClick()
                        persistY(params.y)
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        persistY(params.y)
                        return true
                    }
                }
                return false
            }
        }
    }

    // ------------------------------------------------------------------
    // (c) Lifecycle: one host per session, created/disposed with it.
    // ------------------------------------------------------------------

    /**
     * Builds the session's host the way `setupOverlay()` does: owners
     * registered and lifecycle created **before** `addView`, content
     * set to the caption surface reading the host's snapshot flow,
     * wrapped in the house theme the host's pushed [darkTheme] flow
     * selects — the visual phase's glass strip resolves its tint
     * and text from the colour scheme, as the bubble's root does.
     * The caller pushes the waiting line into the snapshot before
     * adding `host.view` with [windowParams], attaches [dragListener]
     * to it, and on the stop path removes the view and calls
     * `host.dispose()` — the order `removeOverlay()` + teardown uses.
     * [onTextWidthChanged] feeds the overflow-cut measurer the
     * caption text's real laid-out width.
     */
    fun createHost(
        context: Context,
        onClose: () -> Unit,
        onTextWidthChanged: (Int) -> Unit,
    ): SubtitleComposeHost {
        val host = SubtitleComposeHost(context)
        host.create()
        host.setContent {
            val state by host.captionState.collectAsState()
            val darkTheme by host.darkTheme.collectAsState()
            AuraTheme(darkTheme = darkTheme) {
                SubtitleCaption(
                    state = state,
                    onClose = onClose,
                    onTextWidthChanged = onTextWidthChanged,
                )
            }
        }
        return host
    }
}
