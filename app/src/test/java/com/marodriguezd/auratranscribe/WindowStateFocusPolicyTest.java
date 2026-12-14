package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WindowStateFocusPolicyTest {

    // onWindowStateChanged(packageName, className)

    @Test
    public void theClipboardOverlayDoesNotTakeTheFieldAway() {
        // The regression, device-observed 2026-12-14: our ACTION_PASTE
        // lands, SystemUI raises its clipboard overlay, its window-state
        // event used to clear the tracked field and the bubble went
        // GONE for good — the field never lost focus, so no focus event
        // ever brought the bubble back.
        assertEquals(WindowStateFocusPolicy.ACTION_KEEP_AND_REVERIFY,
                WindowStateFocusPolicy.onWindowStateChanged(
                        "com.android.systemui",
                        "com.android.systemui.clipboardoverlay.ClipboardOverlayView"));
        assertTrue(WindowStateFocusPolicy.isTransientSystemWindow(
                "com.android.systemui",
                "com.android.systemui.clipboardoverlay.ClipboardOverlayView"));
    }

    @Test
    public void aClipboardOverlayKeepsItsClassNameAcrossOemPackages() {
        assertEquals(WindowStateFocusPolicy.ACTION_KEEP_AND_REVERIFY,
                WindowStateFocusPolicy.onWindowStateChanged(
                        "com.samsung.android.systemui",
                        "com.android.systemui.clipboardoverlay.ClipboardOverlayController"));
    }

    @Test
    public void otherSystemUiWindowsAreTransientToo() {
        // The notification shade and friends are layers over the field,
        // not a move away from it: the field is still focused behind
        // them, and a real move afterwards still arrives as its own
        // event from the destination's package.
        assertEquals(WindowStateFocusPolicy.ACTION_KEEP_AND_REVERIFY,
                WindowStateFocusPolicy.onWindowStateChanged(
                        "com.android.systemui", "com.android.systemui.shade.ShadeWindowView"));
        assertEquals(WindowStateFocusPolicy.ACTION_KEEP_AND_REVERIFY,
                WindowStateFocusPolicy.onWindowStateChanged("android", "android.widget.FrameLayout"));
    }

    @Test
    public void aRealWindowChangeStillClearsTheField() {
        // The invariant: leaving the field for real — another app, the
        // launcher — still drops the tracked field, so the bubble
        // still hides when the user abandons the field.
        assertEquals(WindowStateFocusPolicy.ACTION_CLEAR_FOCUSED_FIELD,
                WindowStateFocusPolicy.onWindowStateChanged(
                        "com.whatsapp", "com.whatsapp.Main"));
        assertEquals(WindowStateFocusPolicy.ACTION_CLEAR_FOCUSED_FIELD,
                WindowStateFocusPolicy.onWindowStateChanged(
                        "com.google.android.apps.nexuslauncher",
                        "com.google.android.apps.nexuslauncher.NexusLauncherActivity"));
        assertFalse(WindowStateFocusPolicy.isTransientSystemWindow(
                "com.whatsapp", "com.whatsapp.Main"));
    }

    @Test
    public void unknownSourcesFallBackToClearing() {
        // No package and no recognisable class: the pre-fix behaviour
        // wins, so an unidentifiable window change can never leave the
        // bubble stranded over a field the user already left.
        assertEquals(WindowStateFocusPolicy.ACTION_CLEAR_FOCUSED_FIELD,
                WindowStateFocusPolicy.onWindowStateChanged(null, null));
        assertEquals(WindowStateFocusPolicy.ACTION_CLEAR_FOCUSED_FIELD,
                WindowStateFocusPolicy.onWindowStateChanged("", ""));
        assertFalse(WindowStateFocusPolicy.isTransientSystemWindow(null, null));
    }
}
