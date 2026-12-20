package com.marodriguezd.auratranscribe

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Piece M7c: the pair write behind the history card's fix sheet —
 * `wrong => right` lines in `custom_words`, everything else in the
 * file preserved verbatim.
 */
class DictionaryPairsTest {
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("dictionary-pairs").toFile()
    }

    private fun content(): String =
        MarkerFileHelper.readStringFromFile(dir, MarkerStore.CUSTOM_WORDS, "") ?: ""

    @Test
    fun upsertIntoAnEmptyFileWritesThePair() {
        assertTrue(DictionaryPairs.upsertPair(dir, "kubernets", "Kubernetes"))
        assertEquals("kubernets => Kubernetes", content())
    }

    @Test
    fun upsertAppendsPreservingTermsPairsAndComments() {
        MarkerFileHelper.writeStringToFile(
            dir, MarkerStore.CUSTOM_WORDS, "# mis términos\nMadrid\ncasa => Casa"
        )
        assertTrue(DictionaryPairs.upsertPair(dir, "kubernets", "Kubernetes"))
        assertEquals(
            "# mis términos\nMadrid\ncasa => Casa\nkubernets => Kubernetes",
            content()
        )
    }

    @Test
    fun upsertReplacesThePairForTheSameHeardSide() {
        MarkerFileHelper.writeStringToFile(
            dir, MarkerStore.CUSTOM_WORDS, "kubernets => Kubernets\nMadrid"
        )
        assertTrue(DictionaryPairs.upsertPair(dir, "Kubernets", "Kubernetes"))
        assertEquals("Madrid\nKubernets => Kubernetes", content())
    }

    @Test
    fun blankSidesAndMissingDirAreRefused() {
        assertFalse(DictionaryPairs.upsertPair(dir, "  ", "Kubernetes"))
        assertFalse(DictionaryPairs.upsertPair(dir, "kubernets", " "))
        assertFalse(DictionaryPairs.upsertPair(dir, null, "Kubernetes"))
        assertFalse(DictionaryPairs.upsertPair(null, "kubernets", "Kubernetes"))
        assertEquals("", content())
    }
}
