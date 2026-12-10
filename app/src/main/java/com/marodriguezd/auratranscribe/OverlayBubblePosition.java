package com.marodriguezd.auratranscribe;

/** Parses the persisted {@code floating_bubble_pos} marker back into screen coordinates. */
final class OverlayBubblePosition {

    private OverlayBubblePosition() {}

    /**
     * Returns {x, y} clamped to the screen, or null when the marker is absent or malformed.
     * A position on the resting-pill band of either edge becomes that edge's resting spot.
     */
    static int[] parse(String saved, int screenWidth, int screenHeight,
                       int restingWidth, int bubbleWidth, int bubbleHeight) {
        if (saved == null || saved.isEmpty()) return null;
        int comma = saved.indexOf(',');
        if (comma <= 0) return null;
        try {
            int x = Integer.parseInt(saved.substring(0, comma).trim());
            int y = Integer.parseInt(saved.substring(comma + 1).trim());
            int maxY = Math.max(0, screenHeight - bubbleHeight);

            if (x <= 0 || x >= screenWidth - restingWidth) {
                x = OverlayWindowGeometry.calculateRestingX(x <= 0, screenWidth, restingWidth);
            } else {
                x = Math.max(0, Math.min(x, Math.max(0, screenWidth - bubbleWidth)));
            }
            return new int[]{x, Math.max(0, Math.min(y, maxY))};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
