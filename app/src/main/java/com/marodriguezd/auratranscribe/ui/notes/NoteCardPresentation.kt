package com.marodriguezd.auratranscribe.ui.notes

/**
 * The reading of one stored note as a card (DV-6.5 · N1 «Lectura
 * primero»): the note's first line is its title and everything
 * after it is the body. [com.marodriguezd.auratranscribe.NotesStore.Entry]
 * stores only a timestamp and the text — there is no title field
 * and none is invented here; the split is a pure function of the
 * text the store already holds, and a note written as a single
 * line is a title with no body. Stored texts are trimmed when
 * written, so the first line is never blank in practice; the
 * title and body are trimmed here as well so a hand-edited store
 * file renders the same calm shape.
 */
object NoteCardPresentation {

    /** One note as its card shows it: a title and, when the note
     *  runs past its first line, the remaining text as body. */
    data class Card(val title: String, val body: String?)

    fun cardFor(text: String): Card {
        val title = text.substringBefore('\n').trim()
        val body = text.substringAfter('\n', "").trim()
        return Card(title = title, body = body.ifEmpty { null })
    }
}
