package com.marodriguezd.auratranscribe

/** Theme tokens the floating overlay picks for each session state. */
object OverlayTheming {
    // The card's surface-alpha verdict (cardSurfaceAlpha and its
    // two constants) retired in wave 4 of the Verdigrís Acústico
    // language, with the bubble window's blur: the Ruta B card is
    // opaque and its state carries no alpha. What remains here
    // is the View-era attribute picks the service still consults.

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
