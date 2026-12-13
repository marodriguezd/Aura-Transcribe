package com.marodriguezd.auratranscribe;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The dictionary's second source: the terms list ({@code
 * dictionary_terms}), one term per line, each carrying its correct
 * spelling — a name, a brand, a piece of jargon — with no wrong side.
 * The Rust corrector merges this file over the replacement pairs in
 * {@code custom_words} and matches the final text against the terms
 * with the same phonetic rules as the pairs, so the first mishearing
 * of a known term is caught before any correction pair exists for it.
 * Pairs stay sovereign: where a pair and a term could both claim a
 * span of text, the pair wins (the matcher's order, not this file's).
 *
 * <p>The list is edited by hand on the Dictionary screen (Handy's
 * manual route): with the full pipeline running, the raw ASR error is
 * not always visible, so a list the user curates from the words they
 * know fail is the reliable half of the hybrid.
 *
 * <p>Storage follows the dictionary's existing conventions: a marker
 * file in {@code filesDir()} written through {@link MarkerFileHelper}
 * (an empty value deletes the file), one entry per line, {@code #}
 * lines are comments. A line is never a pair here — a {@code wrong =>
 * right} line belongs in {@code custom_words} and is skipped by the
 * parser, exactly as the Rust side skips it.
 */
public final class DictionaryTerms {
    public static final String TERMS_FILE = MarkerStore.DICTIONARY_TERMS;
    public static final String CUSTOM_WORDS_FILE = MarkerStore.CUSTOM_WORDS;
    private static final Object IO_LOCK = new Object();
    private final File filesDir;

    public DictionaryTerms(File filesDir) {
        this.filesDir = filesDir;
    }

    /**
     * The terms in a terms file's raw content: trimmed non-blank lines
     * in file order, comments and pair lines skipped, duplicates
     * dropped. Mirrors {@link CorrectionLearner#parseCustomWords} for
     * the pairs file so both sources read the same way.
     */
    public static Set<String> parseTerms(String raw) {
        Set<String> terms = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) return terms;
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            if (trimmed.contains("=>")) continue;
            terms.add(trimmed);
        }
        return terms;
    }

    /** The terms file's content for a set of terms, one per line. */
    public static String joinTerms(Set<String> terms) {
        StringBuilder sb = new StringBuilder();
        if (terms != null) {
            for (String term : terms) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(term);
            }
        }
        return sb.toString();
    }

    /**
     * Splits {@code custom_words} content into what stays and what
     * moves: returns {@code {pairsContent, termsContent}} where the
     * pairs content keeps the pair lines and the comments (the pairs
     * file's own annotations) and the terms content takes the plain
     * lines. Blank lines are dropped from both.
     */
    public static String[] splitPlainLines(String customWordsRaw) {
        StringBuilder pairs = new StringBuilder();
        StringBuilder terms = new StringBuilder();
        if (customWordsRaw != null) {
            for (String line : customWordsRaw.split("\\r?\\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                StringBuilder target =
                        trimmed.startsWith("#") || CorrectionLearner.isPairLine(trimmed)
                                ? pairs : terms;
                if (target.length() > 0) target.append('\n');
                target.append(trimmed);
            }
        }
        return new String[]{pairs.toString(), terms.toString()};
    }

    /** The stored terms, in file order. */
    public Set<String> loadTerms() {
        if (filesDir == null) return new LinkedHashSet<>();
        synchronized (IO_LOCK) {
            return parseTerms(
                    MarkerFileHelper.readStringFromFile(filesDir, TERMS_FILE, ""));
        }
    }

    /** Replaces the stored terms; an empty set deletes the file. */
    public boolean saveTerms(Set<String> terms) {
        if (filesDir == null) return false;
        synchronized (IO_LOCK) {
            return MarkerFileHelper.writeStringToFile(
                    filesDir, TERMS_FILE, joinTerms(terms));
        }
    }

    /**
     * One-time move of the plain lines out of {@code custom_words}
     * into the terms list, run when the Dictionary screen loads:
     * before the hybrid, terms lived as plain lines among the pairs,
     * and each entry should have exactly one home and one editor.
     * Pair lines and comments stay where they are, learned pair
     * origins (keyed by the pair lines' exact text) are untouched, and
     * a plain line the learner later appends as a bare word moves on
     * the next run like any other. Returns the full terms set after
     * the move; when there is nothing to move, no file is written.
     */
    public Set<String> migratePlainTerms() {
        if (filesDir == null) return new LinkedHashSet<>();
        synchronized (IO_LOCK) {
            Set<String> terms = parseTerms(
                    MarkerFileHelper.readStringFromFile(filesDir, TERMS_FILE, ""));
            String customWords =
                    MarkerFileHelper.readStringFromFile(filesDir, CUSTOM_WORDS_FILE, "");
            String[] split = splitPlainLines(customWords);
            Set<String> moving = parseTerms(split[1]);
            if (moving.isEmpty()) return terms;
            terms.addAll(moving);
            if (MarkerFileHelper.writeStringToFile(filesDir, TERMS_FILE, joinTerms(terms))) {
                MarkerFileHelper.writeStringToFile(filesDir, CUSTOM_WORDS_FILE, split[0]);
            }
            return terms;
        }
    }
}
