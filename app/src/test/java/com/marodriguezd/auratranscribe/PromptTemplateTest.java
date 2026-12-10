package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class PromptTemplateTest {

    private static final DictationContext SELECTION =
            DictationContext.of("com.example.app", "before", "selected");

    @Test
    public void aPromptWithoutSelectionIsKeptAsIs() {
        assertEquals("polish this", PromptTemplate.select("polish this",
                DictationContext.EMPTY, true, "voice edit"));
    }

    @Test
    public void aPromptThatPlacesTheSelectionWins() {
        assertEquals("rewrite ${selected_text}",
                PromptTemplate.select("rewrite ${selected_text}", SELECTION, true, "voice edit"));
    }

    @Test
    public void aSelectionFallsBackToTheVoiceEditPrompt() {
        assertEquals("voice edit", PromptTemplate.select("polish this", SELECTION, true,
                "voice edit"));
    }

    @Test
    public void voiceEditIsIgnoredWhenDisabled() {
        assertEquals("polish this", PromptTemplate.select("polish this", SELECTION, false,
                "voice edit"));
    }

    @Test
    public void aBlankVoiceEditPromptIsIgnored() {
        assertEquals("polish this", PromptTemplate.select("polish this", SELECTION, true, "  "));
        assertEquals("polish this", PromptTemplate.select("polish this", SELECTION, true, null));
    }

    @Test
    public void aMissingContextNeverSelectsTheVoiceEditPrompt() {
        assertEquals("polish this",
                PromptTemplate.select("polish this", null, true, "voice edit"));
    }

    @Test
    public void aPromptWithoutPlaceholdersRendersUnchanged() {
        assertEquals("polish this", PromptTemplate.render("polish this", "raw", SELECTION));
    }

    @Test
    public void aMissingTemplateRendersNull() {
        assertNull(PromptTemplate.render(null, "raw", SELECTION));
    }

    @Test
    public void theOutputPlaceholderTakesTheTranscript() {
        assertEquals("Polish: hello", PromptTemplate.render("Polish: ${output}", "hello",
                DictationContext.EMPTY));
    }

    @Test
    public void everyContextPlaceholderIsReplaced() {
        assertEquals("app=com.example.app before=before selected=selected",
                PromptTemplate.render("app=${app_package} before=${text_before}"
                        + " selected=${selected_text}", "raw", SELECTION));
    }

    @Test
    public void anUnknownPlaceholderIsLeftAlone() {
        assertEquals("keep ${other} here",
                PromptTemplate.render("keep ${other} here", "raw", SELECTION));
    }

    @Test
    public void missingTranscriptAndContextRenderEmptyReplacements() {
        assertEquals("[]", PromptTemplate.render("[${output}]", null, null));
        assertEquals("[]", PromptTemplate.render("[${selected_text}]", "raw", null));
    }

    @Test
    public void replacementTextIsInsertedLiterally() {
        assertEquals("a$b\\c", PromptTemplate.render("${output}", "a$b\\c",
                DictationContext.EMPTY));
    }

    @Test
    public void placeholdersAreReplacedEverywhere() {
        assertEquals("x y x", PromptTemplate.render("${output} y ${output}", "x",
                DictationContext.EMPTY));
    }
}
