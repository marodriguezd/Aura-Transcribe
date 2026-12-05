package dev.notune.transcribe;

final class OverlayAnchorPolicy {
    static final int GAP_DP = 12;

    private OverlayAnchorPolicy() {
    }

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
            y = Math.round(caretBottom + gap);
        }
        y = clamp(y, safeTop, maxPillTop);
        int x;
        if (caretExact) {
            x = Math.round(caretX - pillWidth / 2f);
        } else {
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
