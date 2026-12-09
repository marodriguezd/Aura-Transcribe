package dev.notune.transcribe;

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
