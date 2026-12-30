package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class OverlayThemingTest {

    // The cardSurfaceAlpha tests retired with the verdict itself
    // in wave 4: the Ruta B card is opaque and carries no alpha.

    @Test
    public void bluetoothSwapsTheBubbleGlyph() {
        assertEquals(R.drawable.ic_headset, OverlayTheming.bubbleIconRes(true));
        assertEquals(R.drawable.ic_mic, OverlayTheming.bubbleIconRes(false));
    }

    @Test
    public void recordingSwapsTheWaveformColor() {
        assertEquals(androidx.appcompat.R.attr.colorPrimary,
                OverlayTheming.waveColorAttr(true));
        assertEquals(com.google.android.material.R.attr.colorOnSurfaceVariant,
                OverlayTheming.waveColorAttr(false));
    }

    @Test
    public void recordingSwapsTheRecordCircleColor() {
        assertEquals(androidx.appcompat.R.attr.colorError,
                OverlayTheming.recordCircleAttr(true));
        assertEquals(com.google.android.material.R.attr.colorPrimaryContainer,
                OverlayTheming.recordCircleAttr(false));
    }

    @Test
    public void recordingSwapsTheMicIconTint() {
        assertEquals(com.google.android.material.R.attr.colorOnError,
                OverlayTheming.micIconAttr(true));
        assertEquals(com.google.android.material.R.attr.colorOnPrimaryContainer,
                OverlayTheming.micIconAttr(false));
    }
}
