package dev.notune.transcribe;

/**
 * Decides where the floating pill goes when it follows the caret of the field
 * the user is typing into.
 *
 * <p>Wispr Flow and the desktop dictation bubbles do not sit at a fixed spot on
 * the screen: the control appears next to the cursor of the active field, so it
 * is reachable without hunting for it after every focus change. Android's
 * accessibility API hands us the on-screen rectangle of the caret's character
 * (see {@code EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY}) or, when the field does
 * not publish character locations, only the field's own bounds; this policy
 * turns either into a window offset.
 *
 * <p>Everything here is pure and side-effect free, so the whole placement is
 * unit-testable off-device (see {@code OverlayAnchorPolicyTest}).
 */
final class OverlayAnchorPolicy {

    /**
     * Gap between the caret's line and the pill, in dp. Shared with the overlay
     * so the placement is measured with the same distance it is drawn with.
     */
    static final int GAP_DP = 12;

    private OverlayAnchorPolicy() {
    }

    /**
     * Window offsets ({@code x}, {@code y} for {@code Gravity.TOP |
     * Gravity.START}) that put the pill next to the caret's line.
     *
     * <p>The pill prefers the space above the caret's line, which is where a
     * dictation control belongs: it never covers the line being typed or the
     * text under the cursor. When the field sits at the very top of the screen
     * (or the status bar leaves no room), the pill goes under the caret's
     * line instead of over the text above it, and the result is always clamped
     * inside the safe area so the control cannot end up under the status bar,
     * the navigation bar or past a screen edge.
     *
     * @param caretX      the caret's left edge in screen pixels; when {@code
     *                    caretExact} is false this is the field's left edge
     * @param caretTop    the top of the caret's line, in screen pixels
     * @param caretBottom the bottom of the caret's line, in screen pixels
     * @param caretExact  true when the rectangle is the caret glyph itself,
     *                    false when only the field's bounds are known
     * @param pillWidth   the measured width of the pill, in pixels
     * @param pillHeight  the measured height of the pill, in pixels
     * @param screenWidth the full screen width, in overlay coordinates
     * @param screenHeight the full screen height, in overlay coordinates
     * @param topInset    the status bar inset, in pixels
     * @param bottomInset the navigation bar inset, in pixels
     * @param gap         the gap to keep from the caret and the screen edges
     * @return a new {@code int[]{x, y}} pair
     */
    static int[] offsets(float caretX,
                         float caretTop,
                         float caretBottom,
                         boolean caretExact,
                         int pillWidth,
                         int pillHeight,
                         int screenWidth,
                         int screenHeight,
                         int topInset,
                         int bottomInset,
                         int gap) {
        int safeTop = Math.max(0, topInset);
        int safeBottom = Math.max(safeTop, screenHeight - Math.max(0, bottomInset));
        int maxPillTop = Math.max(safeTop, safeBottom - pillHeight);

        int y = Math.round(caretTop - pillHeight - gap);
        if (y < safeTop + gap) {
            // No room above the caret's line: put the pill under it rather
            // than over the line above, which the user is not typing into
            // but may still be reading.
            y = Math.round(caretBottom + gap);
        }
        y = clamp(y, safeTop, maxPillTop);

        int x;
        if (caretExact) {
            // Centred on the caret, the way a cursor tooltip hangs from the
            // insertion point.
            x = Math.round(caretX - pillWidth / 2f);
        } else {
            // Only the field is known and the caret may sit anywhere inside
            // it: guessing a column would be a lie, so the pill lines up with
            // the field's own left edge.
            x = Math.round(caretX);
        }
        x = clamp(x, gap, Math.max(gap, screenWidth - pillWidth - gap));

        return new int[]{x, y};
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) return min;
        return Math.min(value, max);
    }
}
