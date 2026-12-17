package com.marodriguezd.auratranscribe

/** Theme tokens the floating overlay picks for each session state. */
object OverlayTheming {
    /** With live cross-window blur the surface can stay light; the blur does the legibility work. */
    const val CARD_ALPHA_WITH_BLUR: Int = 192

    /**
     * No blur means the card sits directly over arbitrary third-party content:
     * keep it near-opaque so small dictated text never competes with what is behind.
     */
    const val CARD_ALPHA_SCRIM: Int = 240

    @JvmStatic
    fun cardSurfaceAlpha(expanded: Boolean, blur: Boolean): Int {
        return if (expanded) (if (blur) CARD_ALPHA_WITH_BLUR else CARD_ALPHA_SCRIM) else 255
    }

    @JvmStatic
    fun bubbleIconRes(bluetooth: Boolean): Int {
        return if (bluetooth) R.drawable.ic_headset else R.drawable.ic_mic
    }

    @JvmStatic
    fun waveColorAttr(recording: Boolean): Int {
        return if (recording) {
            androidx.appcompat.R.attr.colorPrimary
        } else {
            com.google.android.material.R.attr.colorOnSurfaceVariant
        }
    }

    @JvmStatic
    fun recordCircleAttr(recording: Boolean): Int {
        return if (recording) {
            androidx.appcompat.R.attr.colorError
        } else {
            com.google.android.material.R.attr.colorPrimaryContainer
        }
    }

    @JvmStatic
    fun micIconAttr(recording: Boolean): Int {
        return if (recording) {
            com.google.android.material.R.attr.colorOnError
        } else {
            com.google.android.material.R.attr.colorOnPrimaryContainer
        }
    }
}
