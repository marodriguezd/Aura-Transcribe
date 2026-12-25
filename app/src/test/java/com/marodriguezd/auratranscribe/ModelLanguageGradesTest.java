package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModelLanguageGradesTest {

    @Test
    public void primaryLanguageTakesTheSubtag() {
        assertEquals("es", ModelLanguageGrades.primaryLanguage("es-ES"));
        assertEquals("zh", ModelLanguageGrades.primaryLanguage("zh-CN"));
        assertEquals("en", ModelLanguageGrades.primaryLanguage("en"));
        assertEquals("", ModelLanguageGrades.primaryLanguage(null));
        assertEquals("", ModelLanguageGrades.primaryLanguage(""));
    }

    @Test
    public void spanishGradesFollowTheVerifiedCards() {
        // Spanish: Qwen3 and Cohere are A, Nemotron/Parakeet V3/Canary B,
        // Whisper Turbo A, SenseVoice and Parakeet 110M do not cover it.
        assertEquals(ModelLanguageGrades.Grade.A,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.QWEN3_ASR, "es-ES"));
        assertEquals(ModelLanguageGrades.Grade.A,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.COHERE, "es"));
        assertEquals(ModelLanguageGrades.Grade.A,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.WHISPER_TURBO, "es"));
        assertEquals(ModelLanguageGrades.Grade.B,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.NEMOTRON, "es"));
        assertEquals(ModelLanguageGrades.Grade.B,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.PARAKEET_V3, "es"));
        assertEquals(ModelLanguageGrades.Grade.B,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.CANARY_180M, "es"));
        assertEquals(ModelLanguageGrades.Grade.F,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.SENSEVOICE, "es"));
        assertEquals(ModelLanguageGrades.Grade.F,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.PARAKEET_110M, "es"));
    }

    @Test
    public void cohereNanoCoversAllSixFleetLanguagesIncludingChinese() {
        // The Nano's card lists 14 languages and the fleet's six are
        // all among them — Chinese included, which Parakeet V3 lacks
        // (it grades F for zh in parakeetV3CoversOnlyThe25EuropeanLanguages).
        for (String lang : new String[]{"es", "en", "de", "fr", "it", "zh"}) {
            assertEquals(ModelLanguageGrades.Grade.A,
                    ModelLanguageGrades.gradeFor(ModelLanguageGrades.COHERE, lang));
        }
        assertEquals(ModelLanguageGrades.Grade.F,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.COHERE, "uk"));
    }

    @Test
    public void nemotronTiersSeparateReadyBroadAndAdaptationLocales() {
        assertEquals(ModelLanguageGrades.Grade.B,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.NEMOTRON, "en"));
        assertEquals(ModelLanguageGrades.Grade.C,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.NEMOTRON, "pl"));
        assertEquals(ModelLanguageGrades.Grade.C,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.NEMOTRON, "zh"));
        // Greek is adaptation-ready: tokenizer-only, no transcription.
        assertEquals(ModelLanguageGrades.Grade.F,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.NEMOTRON, "el"));
        assertEquals(ModelLanguageGrades.Grade.F,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.NEMOTRON, "he"));
        // Indonesian is outside Nemotron's 40 locales entirely.
        assertEquals(ModelLanguageGrades.Grade.F,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.NEMOTRON, "id"));
    }

    @Test
    public void parakeetV3CoversOnlyThe25EuropeanLanguages() {
        assertEquals(ModelLanguageGrades.Grade.B,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.PARAKEET_V3, "uk"));
        assertEquals(ModelLanguageGrades.Grade.F,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.PARAKEET_V3, "zh"));
        assertEquals(ModelLanguageGrades.Grade.F,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.PARAKEET_V3, "ar"));
    }

    @Test
    public void senseVoiceGradesItsFiveLanguages() {
        assertEquals(ModelLanguageGrades.Grade.B,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.SENSEVOICE, "zh"));
        assertEquals(ModelLanguageGrades.Grade.B,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.SENSEVOICE, "yue"));
        assertEquals(ModelLanguageGrades.Grade.C,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.SENSEVOICE, "ja"));
        assertEquals(ModelLanguageGrades.Grade.F,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.SENSEVOICE, "es"));
    }

    @Test
    public void unknownModelOrLanguageIsUnknownNotAGuess() {
        assertEquals(ModelLanguageGrades.Grade.UNKNOWN,
                ModelLanguageGrades.gradeFor("no-such-model", "es"));
        assertEquals(ModelLanguageGrades.Grade.UNKNOWN,
                ModelLanguageGrades.gradeFor(ModelLanguageGrades.NEMOTRON, null));
    }

    @Test
    public void fastestIsTheSmallestSupportingModel() {
        assertEquals(ModelLanguageGrades.PARAKEET_110M,
                ModelLanguageGrades.fastestFor("en"));
        assertEquals(ModelLanguageGrades.CANARY_180M,
                ModelLanguageGrades.fastestFor("es"));
        assertEquals(ModelLanguageGrades.SENSEVOICE,
                ModelLanguageGrades.fastestFor("zh"));
        assertEquals(ModelLanguageGrades.WHISPER_SMALL,
                ModelLanguageGrades.fastestFor("pt"));
    }

    @Test
    public void sizesDeriveFromTheDownloadCatalog() {
        // One source of truth: the size fastestFor() sorts by is the
        // catalog's pinned byte size for every downloadable model, so
        // the two tables can never diverge again (the grades table
        // once carried Canary at 210 MB against the catalog's
        // 139,223,744 bytes, and Cohere at 481 MB against 283,641,920).
        for (ModelDownloadCatalog.Entry entry : ModelDownloadCatalog.entries()) {
            assertEquals(entry.sizeBytes,
                    ModelLanguageGrades.sizeBytesFor(entry.key));
        }
        // The Turbo has no catalog entry (hand-imported files only):
        // it keeps its own approximate size, still a heavyweight.
        assertTrue(ModelLanguageGrades.sizeBytesFor(ModelLanguageGrades.WHISPER_TURBO)
                > ModelLanguageGrades.sizeBytesFor(ModelLanguageGrades.COHERE));
        assertEquals(Long.MAX_VALUE,
                ModelLanguageGrades.sizeBytesFor("no-such-model"));
    }

    @Test
    public void fastestWithCatalogSizesKeepsTheSameWinners() {
        // With the derived byte sizes the closest calls still land
        // where the old approximate table put them: German only has
        // Canary below Whisper Small, Japanese is SenseVoice's, and
        // Italian stays Whisper Small's (269,751,136 < Cohere's
        // 283,641,920 — the old table had Cohere at 481 MB).
        assertEquals(ModelLanguageGrades.CANARY_180M,
                ModelLanguageGrades.fastestFor("de"));
        assertEquals(ModelLanguageGrades.SENSEVOICE,
                ModelLanguageGrades.fastestFor("ja"));
        assertEquals(ModelLanguageGrades.WHISPER_SMALL,
                ModelLanguageGrades.fastestFor("it"));
    }

    @Test
    public void mostAccuratePrefersTurboThenCohereThenQwen3() {
        assertEquals(ModelLanguageGrades.WHISPER_TURBO,
                ModelLanguageGrades.mostAccurateFor("es"));
        assertEquals(ModelLanguageGrades.WHISPER_TURBO,
                ModelLanguageGrades.mostAccurateFor("ja"));
        // Whisper Turbo is A everywhere, so it always wins.
        assertEquals(ModelLanguageGrades.WHISPER_TURBO,
                ModelLanguageGrades.mostAccurateFor("en"));
    }

    @Test
    public void everyDownloadLinkNameMapsToAModelKey() {
        String[] linkNames = {
                "Parakeet TDT 110M", "Canary 180M Flash", "SenseVoice Small",
                "Whisper Small", "Nemotron 3.5 Streaming 0.6B",
                "Parakeet TDT 0.6B v3 Q4", "Whisper Large-v3-Turbo",
                "Qwen3-ASR 0.6B", "Cohere Transcribe 2 Nano",
        };
        for (String name : linkNames) {
            String key = ModelLanguageGrades.keyForLinkName(name);
            if (key == null) {
                throw new AssertionError("No model key for link: " + name);
            }
        }
        assertNull(ModelLanguageGrades.keyForLinkName("huggingface.co/handy-computer"));
        assertNull(ModelLanguageGrades.keyForLinkName(null));
    }
}
