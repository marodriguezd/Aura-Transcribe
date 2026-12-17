package com.marodriguezd.auratranscribe

/** Serialises the resting bubble position to the `floating_bubble_pos`
 * marker and parses it back into screen coordinates. */
object OverlayBubblePosition {

    /** The marker form of a resting position: `"x,y"`. */
    @JvmStatic
    fun format(x: Int, y: Int): String {
        return "$x,$y"
    }

    /**
     * The Y worth persisting for a bubble whose current Y is `bubbleY`:
     * while the keyboard displaces the bubble, `preImeY` holds the
     * user's own resting Y and is the one to save — the displaced Y is a
     * keyboard-avoidance spot, never the resting position. A negative
     * `preImeY` means no displacement is in flight.
     */
    @JvmStatic
    fun restingY(bubbleY: Int, preImeY: Int): Int {
        return if (preImeY >= 0) preImeY else bubbleY
    }

    /**
     * Returns {x, y} clamped to the screen, or null when the marker is absent or malformed.
     * A position on the resting-pill band of either edge becomes that edge's resting spot.
     */
    @JvmStatic
    fun parse(
        saved: String?,
        screenWidth: Int,
        screenHeight: Int,
        restingWidth: Int,
        bubbleWidth: Int,
        bubbleHeight: Int,
    ): IntArray? {
        if (saved.isNullOrEmpty()) return null
        val comma = saved.indexOf(',')
        if (comma <= 0) return null
        try {
            var x = saved.substring(0, comma).trim().toInt()
            val y = saved.substring(comma + 1).trim().toInt()
            val maxY = maxOf(0, screenHeight - bubbleHeight)

            if (x <= 0 || x >= screenWidth - restingWidth) {
                x = OverlayWindowGeometry.calculateRestingX(x <= 0, screenWidth, restingWidth)
            } else {
                x = maxOf(0, minOf(x, maxOf(0, screenWidth - bubbleWidth)))
            }
            return intArrayOf(x, maxOf(0, minOf(y, maxY)))
        } catch (e: NumberFormatException) {
            return null
        }
    }
}
