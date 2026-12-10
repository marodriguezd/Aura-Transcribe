package com.marodriguezd.auratranscribe;

/** Theme tokens the floating overlay picks for each session state. */
final class OverlayTheming {
    /** With live cross-window blur the surface can stay light; the blur does the legibility work. */
    static final int CARD_ALPHA_WITH_BLUR = 192;
    /**
     * No blur means the card sits directly over arbitrary third-party content:
     * keep it near-opaque so small dictated text never competes with what is behind.
     */
    static final int CARD_ALPHA_SCRIM = 240;

    private OverlayTheming() {}

    static int cardSurfaceAlpha(boolean expanded, boolean blur) {
        return expanded ? (blur ? CARD_ALPHA_WITH_BLUR : CARD_ALPHA_SCRIM) : 255;
    }

    static int bubbleIconRes(boolean bluetooth) {
        return bluetooth ? R.drawable.ic_headset : R.drawable.ic_mic;
    }

    static int waveColorAttr(boolean recording) {
        return recording
                ? androidx.appcompat.R.attr.colorPrimary
                : com.google.android.material.R.attr.colorOnSurfaceVariant;
    }

    static int recordCircleAttr(boolean recording) {
        return recording
                ? androidx.appcompat.R.attr.colorError
                : com.google.android.material.R.attr.colorPrimaryContainer;
    }

    static int micIconAttr(boolean recording) {
        return recording
                ? com.google.android.material.R.attr.colorOnError
                : com.google.android.material.R.attr.colorOnPrimaryContainer;
    }
}
