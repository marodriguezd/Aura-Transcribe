package com.marodriguezd.auratranscribe;

/**
 * What a {@code TYPE_WINDOW_STATE_CHANGED} event may do to the tracked
 * text-field focus.
 *
 * <p>A window-state change used to be read as "the field is gone": the
 * accessibility service dropped its focused node on every such event
 * and the bubble hid. That reading is wrong for the transient windows
 * the system itself layers over the field — above all the clipboard
 * overlay SystemUI raises right after an {@code ACTION_PASTE} (device
 * evidence, 2026-12-14: paste at 17:21:41.829, the overlay's window
 * event at 17:21:42.0, the bubble GONE with no later event to bring it
 * back). The field never lost input focus under those windows, so no
 * {@code TYPE_VIEW_FOCUSED} ever arrives to restore what the clear
 * took away, and the bubble stayed hidden until the user cycled the
 * keyboard.
 *
 * <p>The rule: a window-state change from a transient system window
 * keeps the tracked field and only re-verifies it (the re-check finds
 * the field still focused and re-asserts it, or leaves the state
 * untouched). A window-state change from any other package is a real
 * move — another app, the launcher — and clears the field exactly as
 * before, so a field the user truly leaves still hides the bubble.
 */
final class WindowStateFocusPolicy {

    /** Drop the tracked field: the window change is a real move. */
    static final int ACTION_CLEAR_FOCUSED_FIELD = 0;

    /** Keep the tracked field and re-verify it once the transient
     * window settles: the field was never lost. */
    static final int ACTION_KEEP_AND_REVERIFY = 1;

    private static final String SYSTEM_UI_PACKAGE = "com.android.systemui";
    private static final String ANDROID_PACKAGE = "android";
    private static final String CLIPBOARD_OVERLAY_MARKER = "ClipboardOverlay";

    private WindowStateFocusPolicy() {
    }

    static int onWindowStateChanged(CharSequence packageName, CharSequence className) {
        return isTransientSystemWindow(packageName, className)
                ? ACTION_KEEP_AND_REVERIFY
                : ACTION_CLEAR_FOCUSED_FIELD;
    }

    /**
     * Whether the window behind a window-state event is one of the
     * system's own transient layers rather than the user's destination:
     * anything SystemUI or the framework itself raises (the clipboard
     * overlay lives in SystemUI), plus a clipboard overlay under any
     * OEM package that keeps the platform class name.
     */
    static boolean isTransientSystemWindow(CharSequence packageName, CharSequence className) {
        if (className != null && className.toString().contains(CLIPBOARD_OVERLAY_MARKER)) {
            return true;
        }
        if (packageName == null) return false;
        String pkg = packageName.toString();
        return SYSTEM_UI_PACKAGE.equals(pkg) || ANDROID_PACKAGE.equals(pkg);
    }
}
