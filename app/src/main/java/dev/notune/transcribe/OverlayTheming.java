package dev.notune.transcribe;

/** Theme tokens the floating overlay picks for each session state. */
final class OverlayTheming {
    static final int CARD_ALPHA_WITH_BLUR = 184;
    static final int CARD_ALPHA_SCRIM = 224;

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
