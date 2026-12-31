package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pieza 6a of the live-subtitle line (grill T5): the route policy
 * behind the English bridge — a pair the engine serves runs direct,
 * a pair it cannot serve is bridged through English, and a pair
 * involving English itself never pivots (it runs direct, or fails
 * declared). The reading of "floja" is the design's L2: the pair
 * the engine cannot serve, never a runtime quality judgement.
 */
class SubtitlePivotPolicyTest {

    @Test
    fun aServablePairRunsDirect() {
        assertEquals(
            SubtitlePivotPolicy.Route.DIRECT,
            SubtitlePivotPolicy.route("zh", "es", directServable = true)
        )
        assertEquals(
            listOf("zh" to "es"),
            SubtitlePivotPolicy.legs(
                "zh", "es", SubtitlePivotPolicy.route("zh", "es", directServable = true)
            )
        )
    }

    @Test
    fun anUnservablePairIsBridgedThroughEnglish() {
        val route = SubtitlePivotPolicy.route("zh", "es", directServable = false)
        assertEquals(SubtitlePivotPolicy.Route.PIVOT, route)
        assertEquals(
            listOf("zh" to "en", "en" to "es"),
            SubtitlePivotPolicy.legs("zh", "es", route)
        )
    }

    @Test
    fun aPairInvolvingEnglishNeverPivots() {
        // English is the bridge: there is nothing behind it, so an
        // unservable pair with English on either side runs direct
        // and fails declared instead.
        assertEquals(
            SubtitlePivotPolicy.Route.DIRECT,
            SubtitlePivotPolicy.route("en", "es", directServable = false)
        )
        assertEquals(
            SubtitlePivotPolicy.Route.DIRECT,
            SubtitlePivotPolicy.route("zh", "en", directServable = false)
        )
        assertFalse(SubtitlePivotPolicy.canPivot("en", "es"))
        assertFalse(SubtitlePivotPolicy.canPivot("zh", "en"))
    }

    @Test
    fun sameLanguageAndMalformedPairsNeverPivot() {
        assertFalse(SubtitlePivotPolicy.canPivot("es", "es"))
        assertFalse(SubtitlePivotPolicy.canPivot(null, "es"))
        assertFalse(SubtitlePivotPolicy.canPivot("zh", null))
        assertFalse(SubtitlePivotPolicy.canPivot(null, null))
        assertEquals(
            SubtitlePivotPolicy.Route.DIRECT,
            SubtitlePivotPolicy.route("es", "es", directServable = false)
        )
    }

    @Test
    fun theBridgeOnlyEngagesWhenTheDirectRouteIsUnservable() {
        // The "via English" declaration keys off this decision: it
        // is shown for a bridged pair and for nothing else — a
        // served pair never reports the bridge.
        assertTrue(SubtitlePivotPolicy.canPivot("zh", "es"))
        assertEquals(
            SubtitlePivotPolicy.Route.PIVOT,
            SubtitlePivotPolicy.route("zh", "es", directServable = false)
        )
        assertEquals(
            SubtitlePivotPolicy.Route.DIRECT,
            SubtitlePivotPolicy.route("zh", "es", directServable = true)
        )
    }
}
