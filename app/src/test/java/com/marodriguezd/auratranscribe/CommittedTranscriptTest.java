package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CommittedTranscriptTest {

    @Test
    public void firstPieceIsNotPadded() {
        CommittedTranscript transcript = new CommittedTranscript();
        transcript.append("hola");
        assertEquals("hola", transcript.text());
        assertEquals(4, transcript.length());
        assertEquals(0, transcript.base());
    }

    @Test
    public void piecesAreJoinedWithOneSpace() {
        CommittedTranscript transcript = new CommittedTranscript();
        transcript.append("hola");
        transcript.append("mundo");
        assertEquals("hola mundo", transcript.text());
        assertEquals(10, transcript.length());
    }

    @Test
    public void emptyTranscriptHasNoText() {
        CommittedTranscript transcript = new CommittedTranscript();
        assertEquals("", transcript.text());
        assertEquals(0, transcript.length());
        assertEquals(0, transcript.base());
    }

    @Test
    public void trimmingPastTheCapAdvancesTheBaseByTheRemovedChars() {
        CommittedTranscript transcript = new CommittedTranscript();
        StringBuilder piece = new StringBuilder();
        for (int i = 0; i < CommittedTranscript.MAX_CHARS; i++) piece.append('a');
        transcript.append(piece.toString());
        assertEquals(CommittedTranscript.MAX_CHARS, transcript.length());
        assertEquals(0, transcript.base());

        transcript.append("b");
        assertEquals(CommittedTranscript.MAX_CHARS, transcript.length());
        assertEquals(2, transcript.base());
        assertEquals('a', transcript.text().charAt(0));
        assertEquals("b", transcript.text().substring(transcript.length() - 1));
    }

    @Test
    public void aPieceLongerThanTheCapKeepsItsTail() {
        CommittedTranscript transcript = new CommittedTranscript();
        StringBuilder piece = new StringBuilder();
        for (int i = 0; i < CommittedTranscript.MAX_CHARS + 10; i++) piece.append('a');
        piece.append('z');
        transcript.append(piece.toString());
        assertEquals(CommittedTranscript.MAX_CHARS, transcript.length());
        assertEquals(11, transcript.base());
        assertEquals("z", transcript.text().substring(transcript.length() - 1));
    }

    @Test
    public void clearResetsTextAndBase() {
        CommittedTranscript transcript = new CommittedTranscript();
        StringBuilder piece = new StringBuilder();
        for (int i = 0; i < CommittedTranscript.MAX_CHARS + 5; i++) piece.append('a');
        transcript.append(piece.toString());
        assertEquals(5, transcript.base());
        transcript.clear();
        assertEquals("", transcript.text());
        assertEquals(0, transcript.length());
        assertEquals(0, transcript.base());
    }
}
