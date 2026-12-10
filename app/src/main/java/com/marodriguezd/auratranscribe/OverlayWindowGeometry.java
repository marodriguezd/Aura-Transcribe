package com.marodriguezd.auratranscribe;

final class OverlayWindowGeometry {
    private OverlayWindowGeometry() {
    }

    static int calculateNearestEdgeX(int currentX, int bubbleWidth, int screenWidth) {
        int centerX = currentX + bubbleWidth / 2;
        if (centerX < screenWidth / 2) return 0;
        return Math.max(0, screenWidth - bubbleWidth);
    }

    static int clampY(int y, int bubbleHeight, int screenHeight, int statusBarHeight) {
        int maxY = Math.max(0, screenHeight - bubbleHeight);
        int effectiveStatusBar = Math.min(statusBarHeight, maxY);
        return Math.max(effectiveStatusBar, Math.min(y, maxY));
    }

    static int calculateRestingX(boolean isLeft, int screenWidth, int restingWidth) {
        return isLeft ? 0 : Math.max(0, screenWidth - restingWidth);
    }

    static int calculateImeAvoidanceY(int currentY, int bubbleHeight, int screenHeight,
                                      int statusBarHeight, int imeHeight, int margin) {
        if (imeHeight <= 0) return currentY;
        int imeTop = screenHeight - imeHeight;
        if (currentY + bubbleHeight > imeTop) return Math.max(statusBarHeight, imeTop - bubbleHeight - margin);
        return currentY;
    }

    /** {@link #clampY} with a visible keyboard as an extra ceiling: the
     * bubble's bottom edge stays at least {@code margin} above the
     * keyboard's top edge, wherever the placement came from (a saved
     * spot, a drag, a snap, a session start). The event-driven lift
     * ({@link #calculateImeAvoidanceY}) only fires when the keyboard's
     * height changes; this clamp is what every placement applies so a
     * bubble placed while the keyboard is already up never lands under
     * it. A keyboard so tall that even the status-bar floor would
     * overlap it leaves the bubble at the floor: reachable beats the
     * margin. Without a keyboard ({@code imeHeight <= 0}) this is
     * exactly {@link #clampY}. */
    static int clampYAboveKeyboard(int y, int bubbleHeight, int screenHeight,
                                   int statusBarHeight, int imeHeight, int margin) {
        int clamped = clampY(y, bubbleHeight, screenHeight, statusBarHeight);
        if (imeHeight <= 0) return clamped;
        int maxY = Math.max(0, screenHeight - bubbleHeight);
        int floor = Math.min(statusBarHeight, maxY);
        int ceiling = Math.max(floor,
                screenHeight - imeHeight - Math.max(0, margin) - bubbleHeight);
        return Math.min(clamped, ceiling);
    }

    /** The bottom inset an anchor must respect: the navigation bar's,
     * or the keyboard's (plus its margin) when the keyboard is the
     * taller obstruction. Without a keyboard this is the navigation
     * inset alone, so anchoring behaves exactly as before. */
    static int effectiveBottomInset(int navBarInset, int imeHeight, int imeMargin) {
        int nav = Math.max(0, navBarInset);
        if (imeHeight <= 0) return nav;
        return Math.max(nav, imeHeight + Math.max(0, imeMargin));
    }

    /** Width of the three-piece pill row in pixels: the centre piece plus one
     * circle and one gap per visible end piece ([X] left, [✓] / spinner
     * right). The gaps are part of the row, so the window that wraps it
     * keeps the pieces apart instead of squeezing them together. */
    static int threePieceRowWidth(int centreWidth, boolean showCancel, boolean showConfirm,
                                  int circleSize, int gap) {
        int width = centreWidth;
        if (showCancel) width += circleSize + gap;
        if (showConfirm) width += gap + circleSize;
        return width;
    }

    /** Window width for a pill row in pixels: the row plus the shadow margin
     * on both sides, so the pieces' elevation shadows are drawn instead of
     * clipped at the window edge. */
    static int windowWidthForRow(int rowWidth, int shadowMargin) {
        return rowWidth + 2 * shadowMargin;
    }
}
