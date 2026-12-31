package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pieza 6b of the live-subtitle line (grill T4): the downloaded-pack
 * management policy — what the start screen lists from the store's
 * raw report, and when a deletion may run. ML Kit stores one model
 * per language, so the list is languages; a code the subtitle
 * engine cannot serve must never surface as a subtitle pack (the
 * remote-model store is ML Kit-wide), and a deletion never runs
 * under a live session.
 */
class SubtitlePackPolicyTest {

    @Test
    fun servableLanguagesAreListedOnceInStableOrder() {
        assertEquals(
            listOf("de", "es", "zh"),
            SubtitlePackPolicy.listableCodes(listOf("zh", "es", "de"))
        )
    }

    @Test
    fun duplicatesBlanksAndNullsCollapse() {
        assertEquals(
            listOf("es"),
            SubtitlePackPolicy.listableCodes(listOf("es", "es", " ES ", "", null))
        )
    }

    @Test
    fun languagesTheEngineCannotServeAreNotListed() {
        // A language ML Kit can hold but the subtitle engine cannot
        // serve (tl), a malformed code and the pickers' "auto" tag
        // all stay off the management list.
        assertEquals(
            listOf("es"),
            SubtitlePackPolicy.listableCodes(listOf("es", "tl", "xx", "auto"))
        )
    }

    @Test
    fun anEmptyReportListsNothing() {
        assertEquals(
            emptyList<String>(),
            SubtitlePackPolicy.listableCodes(emptyList())
        )
    }

    @Test
    fun deletionIsBlockedWhileASessionIsActive() {
        assertFalse(SubtitlePackPolicy.deletionAllowed(sessionActive = true))
        assertTrue(SubtitlePackPolicy.deletionAllowed(sessionActive = false))
    }
}
