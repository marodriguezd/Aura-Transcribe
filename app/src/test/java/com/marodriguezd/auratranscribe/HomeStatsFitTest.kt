package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.home.HomeStatsFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stats counter's auto-fit decision (Miguel's option A,
 * 2026-12-19): the size is the base while the measured text
 * fits the slot, the base scaled by the width ratio when it
 * does not, and the floor however far the count runs. The
 * count scenarios run over the A059 anchor modelled: at the
 * phone's density of 2.625 the row leaves the counter a
 * ≈543 px slot (the observed "0 palabras" render nearly
 * touches the detail column), and Syne ExtraBold advances
 * ≈54 px per character at the 36 sp base, so a rendered
 * count's natural width is its formatted length × 54 px.
 * The ratio cases pin the arithmetic itself.
 */
class HomeStatsFitTest {

    private val base = 36f
    private val floor = HomeStatsFit.MIN_FONT_SIZE_SP
    private val slotPx = 543f

    /** The natural width of a rendered count, per the model above. */
    private fun widthOf(rendered: String): Float = rendered.length * 54f

    private fun fitted(measured: Float, available: Float): Float =
        HomeStatsFit.fontSizeSp(measured, available, base)

    @Test
    fun aCounterThatFitsKeepsTheBaseSize() {
        assertEquals(36.0, fitted(400f, slotPx).toDouble(), 0.001)
        // An exact fit is still a fit: no shrink.
        assertEquals(36.0, fitted(slotPx, slotPx).toDouble(), 0.001)
    }

    @Test
    fun zeroWordsOnTheDeviceSlotKeepsTheBaseSize() {
        // The render the device pass observed: it nearly
        // touches the column but it fits, so nothing changes.
        assertEquals(36.0, fitted(widthOf("0 palabras"), slotPx).toDouble(), 0.001)
    }

    @Test
    fun aRealCountShrinksJustEnough() {
        // "444 palabras" — the count the device pass worried
        // about: the shrink is exactly the width ratio, and
        // the scaled render measures the slot, no more.
        val measured = widthOf("444 palabras")
        val size = fitted(measured, slotPx)
        assertEquals((base * slotPx / measured).toDouble(), size.toDouble(), 0.001)
        assertTrue(size < base)
        assertTrue(size / base * measured <= slotPx + 0.01f)
    }

    @Test
    fun theLifetimeCeilingStaysAboveTheFloor() {
        // 500 entries of five minutes cap a real history near
        // 375,000 words; even that render fits above the floor.
        val size = fitted(widthOf("375.000 palabras"), slotPx)
        assertEquals(22.625, size.toDouble(), 0.001)
        assertTrue(size > floor)
    }

    @Test
    fun millionsStayAboveTheFloor() {
        val size = fitted(widthOf("9.999.999 palabras"), slotPx)
        assertEquals(20.11, size.toDouble(), 0.01)
        assertTrue(size > floor)
    }

    @Test
    fun anAbsurdCountStopsAtTheFloor() {
        // A hundred times the slot: the scaled size would be
        // a third of a point; the floor is what renders.
        assertEquals(
            floor.toDouble(),
            fitted(slotPx * 100, slotPx).toDouble(),
            0.001,
        )
    }

    @Test
    fun theSizeNeverLeavesTheFloorToBaseRange() {
        // Sweep the overflow from exact fit to fifty times
        // the slot: the size is monotone non-increasing and
        // stays inside [floor, base] throughout — never zero,
        // never negative, never above the base.
        var previous = base
        var ratio = 1.0f
        while (ratio <= 50f) {
            val size = fitted(slotPx * ratio, slotPx)
            assertTrue(size >= floor)
            assertTrue(size <= base)
            assertTrue(size <= previous)
            previous = size
            ratio += 0.5f
        }
    }

    @Test
    fun degenerateMeasurementsKeepTheBaseSize() {
        // Nothing measured, no slot, a negative slot: there
        // is nothing to fit against, so the base stands.
        assertEquals(36.0, fitted(0f, slotPx).toDouble(), 0.001)
        assertEquals(36.0, fitted(-5f, slotPx).toDouble(), 0.001)
        assertEquals(36.0, fitted(540f, 0f).toDouble(), 0.001)
        assertEquals(36.0, fitted(540f, -1f).toDouble(), 0.001)
    }

    @Test
    fun aFloorAboveTheBaseNeverInflatesTheSize() {
        // A base smaller than the floor (a register the fit
        // is pointed at by mistake) renders at the base, not
        // at the floor: the fit only ever shrinks.
        assertEquals(
            14.0,
            HomeStatsFit.fontSizeSp(1000f, 100f, baseSizeSp = 14f).toDouble(),
            0.001,
        )
    }
}
