package dev.notune.transcribe;

final class OverlayWindowGeometry {
    private OverlayWindowGeometry() {
    }

    static int calculateNearestEdgeX(int currentX, int bubbleWidth, int screenWidth) {
        int centerX = currentX + bubbleWidth / 2;
        if (centerX < screenWidth / 2) {
            return 0;
        }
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
        if (imeHeight <= 0) {
            return currentY;
        }
        int imeTop = screenHeight - imeHeight;
        if (currentY + bubbleHeight > imeTop) {
            return Math.max(statusBarHeight, imeTop - bubbleHeight - margin);
        }
        return currentY;
    }
}
