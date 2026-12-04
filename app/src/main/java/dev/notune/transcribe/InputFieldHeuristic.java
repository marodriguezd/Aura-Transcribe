package dev.notune.transcribe;

/**
 * Decides whether a node is a text field the user can actually type into.
 *
 * <p>Some apps keep an invisible, 1×1 editable view around as their
 * input-method client (the launcher does it to keep a connection warm). That
 * view holds input focus while no field is on screen at all, so a focus check
 * that only asked {@code isEditable()} would show the floating bubble over the
 * home screen. A field the user can reach also has to be laid out with a
 * touchable size.
 *
 * <p>Sensitive fields are refused as well: a password box marks itself with
 * {@code isPassword()}, and dictating into one would put the transcript on
 * screen and in the clipboard for no benefit. Desktop dictation tools step
 * aside there instead of offering the control.
 *
 * <p>The decision is pure and side-effect free so the whole table is
 * unit-testable off-device (see {@code InputFieldHeuristicTest}).
 */
final class InputFieldHeuristic {

    /**
     * Smallest laid-out size, in pixels, treated as a real text field. A stub
     * that exists only to hold an input connection is laid out at 0×0 or 1×1;
     * anything the user can tap into is far larger.
     */
    static final int MIN_VISIBLE_PX = 8;

    private InputFieldHeuristic() {
    }

    /**
     * Whether the focused node is a field the user can type into right now.
     *
     * @param ownPackage one of our own windows holds the focus (the overlay,
     *                   the voice keyboard or an activity), so it is never a
     *                   target field
     * @param editable   the node accepts text input
     * @param enabled    the node is enabled
     * @param password   the node is a password field, whose contents never
     *                   leave the app
     * @param widthPx    the node's laid-out width
     * @param heightPx   the node's laid-out height
     */
    static boolean isUsableTextField(boolean ownPackage,
                                     boolean editable,
                                     boolean enabled,
                                     boolean password,
                                     int widthPx,
                                     int heightPx) {
        if (ownPackage) return false;
        if (!editable || !enabled) return false;
        if (password) return false;
        return widthPx >= MIN_VISIBLE_PX && heightPx >= MIN_VISIBLE_PX;
    }
}
