package dev.notune.transcribe;

import android.text.InputType;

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
 * <p>Digital fields are refused too: a numeric, phone or date field holds an
 * amount, a number or a date, not a sentence, and Wispr Flow's bubble steps
 * aside there as well. The field class is what the platform exposes
 * ({@code getInputType()}); a text field of any variation (email, URL,
 * search, multiline) is still accepted.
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
     * @param inputType  the node's {@code getInputType()}, whose class tells
     *                   a text field from a numeric, phone or date one
     * @param widthPx    the node's laid-out width
     * @param heightPx   the node's laid-out height
     */
    static boolean isUsableTextField(boolean ownPackage,
                                     boolean editable,
                                     boolean enabled,
                                     boolean password,
                                     int inputType,
                                     int widthPx,
                                     int heightPx) {
        if (ownPackage) return false;
        if (!editable || !enabled) return false;
        if (password) return false;
        if (isDigitalField(inputType)) return false;
        return widthPx >= MIN_VISIBLE_PX && heightPx >= MIN_VISIBLE_PX;
    }

    /**
     * Whether the field holds a number, a phone number or a date instead of
     * text.
     *
     * <p>The check is on the input class, not on the variation: a numeric field
     * that only accepts decimals is just as digital, while every text variation
     * (email, URL, search, multi-line) still takes a dictated sentence.
     * {@code TYPE_NULL} is a text field with no type set, not a digital one.
     */
    static boolean isDigitalField(int inputType) {
        int cls = inputType & InputType.TYPE_MASK_CLASS;
        return cls == InputType.TYPE_CLASS_NUMBER
                || cls == InputType.TYPE_CLASS_PHONE
                || cls == InputType.TYPE_CLASS_DATETIME;
    }
}
