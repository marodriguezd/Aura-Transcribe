package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class SnippetExpanderTest {

    private static SnippetStore.Snippet snippet(String trigger, String expansion) {
        return new SnippetStore.Snippet(trigger, expansion);
    }

    private static String expand(String text, SnippetStore.Snippet... snippets) {
        return SnippetExpander.expand(text, Arrays.asList(snippets));
    }

    @Test
    public void testTriggerAloneExpands() {
        assertEquals("miguel@example.com",
                expand("my email", snippet("my email", "miguel@example.com")));
    }

    @Test
    public void testTriggerMidSentenceExpands() {
        assertEquals("Send it to miguel@example.com please",
                expand("Send it to my email please",
                        snippet("my email", "miguel@example.com")));
    }

    @Test
    public void testMatchingIsCaseInsensitive() {
        assertEquals("Write to miguel@example.com",
                expand("Write to My Email",
                        snippet("my email", "miguel@example.com")));
        assertEquals("Write to miguel@example.com",
                expand("Write to my email",
                        snippet("MY EMAIL", "miguel@example.com")));
    }

    @Test
    public void testWordBoundariesAreRespected() {
        List<SnippetStore.Snippet> snippets =
                Collections.singletonList(snippet("email", "E"));
        // Inside a longer word on either side: no expansion.
        assertEquals("emails are great", SnippetExpander.expand("emails are great", snippets));
        assertEquals("myemail here", SnippetExpander.expand("myemail here", snippets));
        assertEquals("email2 fast", SnippetExpander.expand("email2 fast", snippets));
        // Punctuation neighbours are boundaries.
        assertEquals("E, please", SnippetExpander.expand("email, please", snippets));
        assertEquals("(E)", SnippetExpander.expand("(email)", snippets));
        assertEquals("the E.", SnippetExpander.expand("the email.", snippets));
    }

    @Test
    public void testLongestTriggerWins() {
        assertEquals("LONG",
                expand("my email address",
                        snippet("my email", "SHORT"),
                        snippet("my email address", "LONG")));
        // And the shorter one still applies where the longer does not.
        assertEquals("SHORT",
                expand("my email", snippet("my email", "SHORT"),
                        snippet("my email address", "LONG")));
    }

    @Test
    public void testEveryOccurrenceExpands() {
        assertEquals("X and X",
                expand("my email and my email",
                        snippet("my email", "X")));
    }

    @Test
    public void testTriggerWhitespaceMatchesAnyWhitespaceRun() {
        assertEquals("X",
                expand("my  email", snippet("my email", "X")));
        assertEquals("X",
                expand("my\temail", snippet("my email", "X")));
        // A trigger typed with sloppy spacing is folded the same way.
        assertEquals("X",
                expand("my email", snippet("my   email", "X")));
    }

    @Test
    public void testExpansionIsVerbatimAndNeverRescanned() {
        // The expansion contains another trigger verbatim: it must stay
        // literal (single pass), which also guarantees termination.
        assertEquals("reach me at my email",
                expand("contact card",
                        snippet("contact card", "reach me at my email"),
                        snippet("my email", "miguel@example.com")));
        // Multi-line expansions land untouched.
        assertEquals("Regards,\nMiguel",
                expand("my signature", snippet("my signature", "Regards,\nMiguel")));
    }

    @Test
    public void testNoSnippetsOrNoTextIsIdentity() {
        assertEquals("my email",
                SnippetExpander.expand("my email", Collections.emptyList()));
        assertEquals("my email", SnippetExpander.expand("my email", null));
        assertEquals("", expand("", snippet("my email", "X")));
        assertEquals(null, SnippetExpander.expand(null,
                Collections.singletonList(snippet("my email", "X"))));
    }

    @Test
    public void testFoldTrigger() {
        assertEquals("my email", SnippetExpander.foldTrigger("  My   Email "));
        assertEquals("", SnippetExpander.foldTrigger("   "));
        assertEquals("", SnippetExpander.foldTrigger(null));
    }
}
