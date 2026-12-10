package com.marodriguezd.auratranscribe;

/** Pure rules for the overlay pill's touch gesture. */
final class OverlayGestures {
    static final int DRAG_SLOP = 10;

    enum Release { HIDE_FOR_NOW, SNAP, RESTING_TAP, PILL_TAP }

    private OverlayGestures() {}

    static boolean startsDrag(int dx, int dy) {
        return Math.abs(dx) > DRAG_SLOP || Math.abs(dy) > DRAG_SLOP;
    }

    static Release onRelease(boolean dismissRequested, boolean wasHoldRecording, boolean click,
                             boolean restingOnDown, boolean sessionRanDuringGesture) {
        if (dismissRequested) return Release.HIDE_FOR_NOW;
        if (wasHoldRecording) return Release.SNAP;
        if (click) {
            if (restingOnDown && !sessionRanDuringGesture) return Release.RESTING_TAP;
            if (!restingOnDown) return Release.PILL_TAP;
        }
        return Release.SNAP;
    }

    static int dragOriginX(boolean restingLeft, int screenWidth, int fullWidth) {
        return restingLeft ? 0 : Math.max(0, screenWidth - fullWidth);
    }
}
