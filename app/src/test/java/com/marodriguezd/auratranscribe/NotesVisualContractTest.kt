package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V3 Notas (DV-6.5 · N1
 * «Lectura primero»), in the [RepoSource] pattern of
 * `HomeVisualContractTest`: the properties no JVM seam can
 * exercise — the reading cards' flat step, the T3 headline, the date
 * at the foot, the actions' survival — are pinned against the
 * sources. The runtime-testable card reading has its own suite
 * (`NoteCardPresentationTest`).
 */
class NotesVisualContractTest {

    private fun screenSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/notes/NotesScreen.kt"
    )

    private fun cardSource(): String = screenSource()
        .substringAfter("private fun NoteCard")
        .substringBefore("private fun NoteEditDialog")

    @Test
    fun theHeadlineUsesTheT3ScreenRegister() {
        val source = screenSource()
        assertTrue(source.contains("AuraT3Type.ScreenHeadline"))
        assertTrue(source.contains("R.string.notes_title"))
    }

    @Test
    fun theNewNoteActionIsTheHousePillInTheHeader() {
        // The board's «+ Nueva nota» pill: the house primary pill
        // beside the headline, opening the same editor the FAB
        // opened, under its own spoken label. The FAB is gone.
        val source = screenSource()
        assertTrue(source.contains("AuraButton("))
        assertTrue(source.contains("R.string.notes_add"))
        assertTrue(source.contains("NotesDialog.Edit(null)"))
        assertFalse(source.contains("FloatingActionButton"))
    }

    @Test
    fun notesAreFlowReadingCards() {
        // The kit's flow tier (the flat register of the
        // similarity pass, 2026-12-19), the title/body reading coming from the
        // JVM-tested presentation model, the whole card still
        // copying on tap as the old row did.
        val card = cardSource()
        assertTrue(card.contains("AuraSurface("))
        assertTrue(card.contains("tier = AuraSurfaceTier.MonolithFlow"))
        assertTrue(card.contains("NoteCardPresentation.cardFor(note.text)"))
        assertTrue(card.contains(".clickable(onClick = onCopy)"))
        assertTrue(card.contains("card.title"))
        assertTrue(card.contains("card.body"))
    }

    @Test
    fun theDateSitsQuietAtTheFootOfTheCard() {
        // The date renders after the body inside the card, in the
        // quiet small register — never above the text as the old
        // row had it.
        val card = cardSource()
        assertTrue(card.contains("text = timeLabel"))
        assertTrue(card.contains("MaterialTheme.typography.bodySmall"))
        assertTrue(
            card.indexOf("text = timeLabel") >
                card.indexOf("card.body")
        )
    }

    @Test
    fun editAndDeleteStayVisibleOnTheCard() {
        // Behaviour parity: the card's edit and delete are the
        // same visible icon buttons with the same spoken labels,
        // opening the same dialogs — never hidden behind a
        // gesture the old screen did not have.
        val card = cardSource()
        assertTrue(card.contains("R.string.notes_edit"))
        assertTrue(card.contains("R.string.notes_delete"))
        assertTrue(card.contains("IconButton(onClick = onEdit)"))
        assertTrue(card.contains("IconButton(onClick = onDelete)"))
    }

    @Test
    fun bothDialogsStillBackTheScreen() {
        // Behaviour parity: add/edit and delete run through the
        // same two dialogs and the same activity lambdas.
        val source = screenSource()
        assertTrue(source.contains("dialog = NotesDialog.Edit(note)"))
        assertTrue(source.contains("dialog = NotesDialog.Delete(note)"))
        assertTrue(source.contains("is NotesDialog.Edit ->"))
        assertTrue(source.contains("is NotesDialog.Delete ->"))
        assertTrue(source.contains("onSaveNote(current.existing, typed)"))
        assertTrue(source.contains("onDeleteNote(current.note)"))
    }

    @Test
    fun theCardInventsNoMetadata() {
        // The store holds only timestamp and text (the N3 flag of
        // the design round): the card must not promise an origin,
        // a duration or any other field the entry does not have.
        val card = cardSource()
        assertFalse(card.contains("duration"))
        assertFalse(card.contains("origin"))
        assertFalse(card.contains("note.text.length"))
    }

    @Test
    fun theOldRowGrammarIsGone() {
        val source = screenSource()
        assertFalse(source.contains("private fun NoteRow"))
        assertFalse(source.contains("TopAppBar("))
    }

    @Test
    fun theScreenRestsOnTheN0Canvas() {
        // §3.7 (wave 7): the background takes the N0 canvas with
        // its zenithal breath — the activity roots the screen on
        // the aurora shell and the screen's Scaffold paints
        // transparent over it, the Models screen's own wiring.
        val activity = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "NotesActivity.kt"
        )
        assertTrue(activity.contains("AuraAuroraShell {"))
        assertTrue(screenSource().contains("containerColor = Color.Transparent"))
    }

    @Test
    fun theCloseGlyphTakesOnSurfaceExplicitly() {
        // R-02 (reaudit 2): the header's close glyph must carry
        // the scheme's onSurface as its tint in the source —
        // left to the ambient content colour it rendered in a
        // fixed near-black and was invisible on the dark canvas
        // (1,17:1 measured on device).
        val closeIcon = screenSource()
            .substringAfter("Icons.Filled.Close")
            .substringBefore(")")
        assertTrue(closeIcon.contains("tint = MaterialTheme.colorScheme.onSurface"))
    }
}
