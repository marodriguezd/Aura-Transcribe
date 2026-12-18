package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.notes.NoteCardPresentation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The N1 reading of a stored note (DV-6.5): the first line is the
 * card's title, everything after it is the body, and a single-line
 * note has no body. The store holds only timestamp and text, so
 * the split invents nothing — these tests pin exactly that.
 */
class NoteCardPresentationTest {

    @Test
    fun singleLineNoteIsATitleWithNoBody() {
        val card = NoteCardPresentation.cardFor("Comprar café y llamar a Clara")
        assertEquals("Comprar café y llamar a Clara", card.title)
        assertNull(card.body)
    }

    @Test
    fun firstLineIsTheTitleAndTheRestIsTheBody() {
        val card = NoteCardPresentation.cardFor(
            "Lista de la compra\nFruta, verdura y pan de masa madre."
        )
        assertEquals("Lista de la compra", card.title)
        assertEquals("Fruta, verdura y pan de masa madre.", card.body)
    }

    @Test
    fun bodyKeepsItsOwnLineBreaks() {
        val card = NoteCardPresentation.cardFor("Ideas\nPrimera idea.\nSegunda idea.")
        assertEquals("Ideas", card.title)
        assertEquals("Primera idea.\nSegunda idea.", card.body)
    }

    @Test
    fun trailingNewlineLeavesNoBody() {
        val card = NoteCardPresentation.cardFor("Solo título\n")
        assertEquals("Solo título", card.title)
        assertNull(card.body)
    }

    @Test
    fun blankLinesBetweenTitleAndBodyAreNotShown() {
        val card = NoteCardPresentation.cardFor("Título\n\n\nCuerpo")
        assertEquals("Título", card.title)
        assertEquals("Cuerpo", card.body)
    }

    @Test
    fun titleAndBodyAreTrimmedForDisplay() {
        val card = NoteCardPresentation.cardFor("  Título con espacios  \n  Cuerpo  ")
        assertEquals("Título con espacios", card.title)
        assertEquals("Cuerpo", card.body)
    }
}
