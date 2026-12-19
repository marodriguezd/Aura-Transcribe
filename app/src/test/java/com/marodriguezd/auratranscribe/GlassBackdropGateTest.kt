package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.theme.AuraGlass
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The backdrop mode's gate (polish pass P1): the mode paints a
 * captured, blurred background only when a root provided a source
 * and the platform renders the capture (SDK ≥ 31). The gate is a
 * pure function on the token object precisely so its whole truth
 * table is a JVM test; the composable reads the platform SDK once
 * and asks.
 */
class GlassBackdropGateTest {

    @Test
    fun rendersWhenASourceIsProvidedAtOrAboveTheFloor() {
        assertTrue(AuraGlass.backdropRenders(sourcePresent = true, sdkInt = 31))
        assertTrue(AuraGlass.backdropRenders(sourcePresent = true, sdkInt = 37))
    }

    @Test
    fun fallsBackBelowTheFloorSdk() {
        assertFalse(AuraGlass.backdropRenders(sourcePresent = true, sdkInt = 30))
    }

    @Test
    fun fallsBackWithoutASourceOnAnySdk() {
        assertFalse(AuraGlass.backdropRenders(sourcePresent = false, sdkInt = 31))
        assertFalse(AuraGlass.backdropRenders(sourcePresent = false, sdkInt = 37))
    }
}
