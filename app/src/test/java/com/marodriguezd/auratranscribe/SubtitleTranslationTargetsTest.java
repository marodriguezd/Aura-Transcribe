package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SubtitleTranslationTargetsTest {

    @Test
    public void autoIsTheOnlyNoTranslationValue() {
        assertTrue(SubtitleTranslationTargets.isValid(SubtitleTranslationTargets.AUTO));
        assertNull(SubtitleTranslationTargets.languageCode(SubtitleTranslationTargets.AUTO));
        assertTrue(SubtitleTranslationTargets.isValidSource(SubtitleTranslationTargets.AUTO));
    }

    @Test
    public void offeredTagsAreAllValidAndUnknownOnesAreNot() {
        for (String tag : SubtitleTranslationTargets.TAGS) {
            assertTrue(tag, SubtitleTranslationTargets.isValid(tag));
        }
        for (String tag : SubtitleTranslationTargets.SOURCE_TAGS) {
            assertTrue(tag, SubtitleTranslationTargets.isValidSource(tag));
        }
        for (String invalid : new String[]{null, "", "xx-XX", "fr-CA"}) {
            assertFalse(String.valueOf(invalid), SubtitleTranslationTargets.isValid(invalid));
        }
        // Pieza 6a: Chinese (Simplified), Japanese and Korean are
        // offered as targets too — the Red Note case (zh→es) needs
        // Chinese on both sides of the pair.
        assertTrue(SubtitleTranslationTargets.isValid("zh-CN"));
        assertTrue(SubtitleTranslationTargets.isValid("ja-JP"));
        assertTrue(SubtitleTranslationTargets.isValid("ko-KR"));
        assertTrue(SubtitleTranslationTargets.isValidSource("ja-JP"));
        assertFalse(SubtitleTranslationTargets.isValidSource("xx-XX"));
    }

    @Test
    public void languageCodesCoverTheShippedUiLocales() {
        List<String> shipped = Arrays.asList("en-US", "es-ES", "fr-FR", "de-DE", "it-IT", "pt-PT", "ru-RU");
        for (String tag : shipped) {
            assertEquals(tag, SubtitleTranslationTargets.primaryTag(tag),
                    SubtitleTranslationTargets.languageCode(tag));
        }
        assertNull(SubtitleTranslationTargets.languageCode("xx-XX"));
        assertNull(SubtitleTranslationTargets.languageCode(null));
    }

    @Test
    public void languageCodesCoverThePivotTargets() {
        // Pieza 6a: the codes the engine serves for the new targets
        // are the ones the translator's supported set already knows.
        for (String tag : new String[]{"zh-CN", "ja-JP", "ko-KR"}) {
            assertEquals(tag, SubtitleTranslationTargets.primaryTag(tag),
                    SubtitleTranslationTargets.languageCode(tag));
        }
    }

    @Test
    public void primaryTagLowercasesTheSubtagAndRejectsAutoOrBlank() {
        assertEquals("en", SubtitleTranslationTargets.primaryTag("en-US"));
        assertEquals("zh", SubtitleTranslationTargets.primaryTag("zh-CN"));
        assertEquals("es", SubtitleTranslationTargets.primaryTag("es"));
        assertEquals("es", SubtitleTranslationTargets.primaryTag("ES-es"));
        for (String none : new String[]{"auto", "Auto", "", "  ", null}) {
            assertNull(String.valueOf(none), SubtitleTranslationTargets.primaryTag(none));
        }
    }
}
