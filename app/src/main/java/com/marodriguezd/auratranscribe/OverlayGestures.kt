package com.marodriguezd.auratranscribe

import kotlin.math.abs

/** Pure rules for the overlay pill's touch gesture. */
object OverlayGestures {
    const val DRAG_SLOP: Int = 10

    enum class Release { HIDE_FOR_NOW, SNAP, RESTING_TAP, PILL_TAP }

    @JvmStatic
    fun startsDrag(dx: Int, dy: Int): Boolean {
        return abs(dx) > DRAG_SLOP || abs(dy) > DRAG_SLOP
    }

    @JvmStatic
    fun onRelease(
        dismissRequested: Boolean,
        wasHoldRecording: Boolean,
        click: Boolean,
        restingOnDown: Boolean,
        sessionRanDuringGesture: Boolean,
    ): Release {
        if (dismissRequested) return Release.HIDE_FOR_NOW
        if (wasHoldRecording) return Release.SNAP
        if (click) {
            if (restingOnDown && !sessionRanDuringGesture) return Release.RESTING_TAP
            if (!restingOnDown) return Release.PILL_TAP
        }
        return Release.SNAP
    }

    @JvmStatic
    fun dragOriginX(restingLeft: Boolean, screenWidth: Int, fullWidth: Int): Int {
        return if (restingLeft) 0 else maxOf(0, screenWidth - fullWidth)
    }
}
