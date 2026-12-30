package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.recognize.RecognizeLanguageTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The popup's language-tag rule (§3.11's seat, the engine's
 * §8.1 prior): pinned model language, then device prior, then
 * the device language; `auto` names nothing; the label is the
 * endonym.
 */
class RecognizeLanguageTagTest {

    @Test
    fun thePinnedModelLanguageWins() {
        assertEquals(
            "Español",
            RecognizeLanguageTag.label("es", "en", "en"),
        )
    }

    @Test
    fun autoFallsThroughToTheDevicePrior() {
        assertEquals(
            "Deutsch",
            RecognizeLanguageTag.label("auto", "de", "en"),
        )
    }

    @Test
    fun theDeviceLanguageIsTheLastResort() {
        assertEquals(
            "Français",
            RecognizeLanguageTag.label(null, "auto", "fr"),
        )
    }

    @Test
    fun noLanguageAnywhereHidesTheTag() {
        assertNull(RecognizeLanguageTag.label("auto", null, ""))
        assertNull(RecognizeLanguageTag.label(null, null, null))
    }

    @Test
    fun aRegionTagNamesItsLanguage() {
        assertEquals(
            "Português",
            RecognizeLanguageTag.label("pt-BR", null, "en"),
        )
    }

    @Test
    fun anUnknownCodeFallsBackToTheCodeItself() {
        assertEquals(
            "XX",
            RecognizeLanguageTag.label("xx", null, "en"),
        )
    }
}
