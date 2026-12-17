package com.marodriguezd.auratranscribe

object OverlayWindowGeometry {

    @JvmStatic
    fun calculateNearestEdgeX(currentX: Int, bubbleWidth: Int, screenWidth: Int): Int {
        val centerX = currentX + bubbleWidth / 2
        if (centerX < screenWidth / 2) return 0
        return maxOf(0, screenWidth - bubbleWidth)
    }

    @JvmStatic
    fun clampY(y: Int, bubbleHeight: Int, screenHeight: Int, statusBarHeight: Int): Int {
        val maxY = maxOf(0, screenHeight - bubbleHeight)
        val effectiveStatusBar = minOf(statusBarHeight, maxY)
        return maxOf(effectiveStatusBar, minOf(y, maxY))
    }

    @JvmStatic
    fun calculateRestingX(isLeft: Boolean, screenWidth: Int, restingWidth: Int): Int {
        return if (isLeft) 0 else maxOf(0, screenWidth - restingWidth)
    }

    @JvmStatic
    fun calculateImeAvoidanceY(
        currentY: Int,
        bubbleHeight: Int,
        screenHeight: Int,
        statusBarHeight: Int,
        imeHeight: Int,
        margin: Int,
    ): Int {
        if (imeHeight <= 0) return currentY
        val imeTop = screenHeight - imeHeight
        if (currentY + bubbleHeight > imeTop) return maxOf(statusBarHeight, imeTop - bubbleHeight - margin)
        return currentY
    }

    /** [clampY] with a visible keyboard as an extra ceiling: the
     * bubble's bottom edge stays at least `margin` above the
     * keyboard's top edge, wherever the placement came from (a saved
     * spot, a drag, a snap, a session start). The event-driven lift
     * ([calculateImeAvoidanceY]) only fires when the keyboard's
     * height changes; this clamp is what every placement applies so a
     * bubble placed while the keyboard is already up never lands under
     * it. A keyboard so tall that even the status-bar floor would
     * overlap it leaves the bubble at the floor: reachable beats the
     * margin. Without a keyboard (`imeHeight <= 0`) this is
     * exactly [clampY]. */
    @JvmStatic
    fun clampYAboveKeyboard(
        y: Int,
        bubbleHeight: Int,
        screenHeight: Int,
        statusBarHeight: Int,
        imeHeight: Int,
        margin: Int,
    ): Int {
        val clamped = clampY(y, bubbleHeight, screenHeight, statusBarHeight)
        if (imeHeight <= 0) return clamped
        val maxY = maxOf(0, screenHeight - bubbleHeight)
        val floor = minOf(statusBarHeight, maxY)
        val ceiling = maxOf(
            floor,
            screenHeight - imeHeight - maxOf(0, margin) - bubbleHeight
        )
        return minOf(clamped, ceiling)
    }

    /** Width of the three-piece pill row in pixels: the centre piece plus one
     * circle and one gap per visible end piece ([X] left, [✓] / spinner
     * right). The gaps are part of the row, so the window that wraps it
     * keeps the pieces apart instead of squeezing them together. */
    @JvmStatic
    fun threePieceRowWidth(
        centreWidth: Int,
        showCancel: Boolean,
        showConfirm: Boolean,
        circleSize: Int,
        gap: Int,
    ): Int {
        var width = centreWidth
        if (showCancel) width += circleSize + gap
        if (showConfirm) width += gap + circleSize
        return width
    }

    /** Window width for a pill row in pixels: the row plus the shadow margin
     * on both sides, so the pieces' elevation shadows are drawn instead of
     * clipped at the window edge. */
    @JvmStatic
    fun windowWidthForRow(rowWidth: Int, shadowMargin: Int): Int {
        return rowWidth + 2 * shadowMargin
    }
}
