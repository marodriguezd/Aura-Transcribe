package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.home.substitutionRanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Piece M7c: placing the claimed substitutions in the entry's
 * original text — verbatim search, moving cursor, no false marks.
 */
class HistoryOriginalTest {

    @Test
    fun placesEachHeardSideInOrder() {
        val ranges = substitutionRanges(
            "il cui nome è Charge B, e uso kubernets",
            listOf("Charge B," to "ChargeBee", "kubernets" to "Kubernetes"),
        )
        assertEquals(2, ranges.size)
        assertEquals(14..22, ranges[0].first)
        assertEquals(0, ranges[0].second)
        assertEquals(30..38, ranges[1].first)
        assertEquals(1, ranges[1].second)
    }

    @Test
    fun repeatedHeardSidesClaimSuccessiveOccurrences() {
        val ranges = substitutionRanges(
            "madriz y otra vez madriz",
            listOf("madriz" to "Madrid", "madriz" to "Madrid"),
        )
        assertEquals(2, ranges.size)
        assertEquals(0..5, ranges[0].first)
        assertEquals(18..23, ranges[1].first)
    }

    @Test
    fun unplaceableHeardSidesAreSkippedWithoutMovingTheCursor() {
        val ranges = substitutionRanges(
            "uso kubernets a diario",
            listOf("ausente" to "Nada", "kubernets" to "Kubernetes"),
        )
        assertEquals(1, ranges.size)
        assertEquals(4..12, ranges[0].first)
        assertEquals(1, ranges[0].second)
    }

    @Test
    fun noPairsNoRanges() {
        assertTrue(substitutionRanges("texto", emptyList()).isEmpty())
    }
}
