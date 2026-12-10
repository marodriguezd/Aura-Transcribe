package com.marodriguezd.auratranscribe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Pure snippet matcher: replaces trigger phrases in a finished dictation
 * with their saved expansions. Deliberately independent of the LLM
 * post-processing — the overlay calls it on the final text whether or not
 * post-processing ran, and because it runs after post-processing the
 * expansion is inserted verbatim, never rewritten by a model.
 *
 * <p>Matching rules:
 * <ul>
 *   <li>Case-insensitive (per-character fold).</li>
 *   <li>Word boundaries on both sides: the characters immediately before
 *       and after the matched span must not be letters or digits, so
 *       "email" never fires inside "emails" or "myemail".</li>
 *   <li>Longest trigger wins where triggers overlap at one position.</li>
 *   <li>A single space in a trigger matches any run of whitespace in the
 *       text (dictation spacing is not exact); the matched span covers
 *       the whole run.</li>
 *   <li>Single pass over the original text: inserted expansions are
 *       never re-scanned, so an expansion containing another trigger
 *       stays literal and expansion always terminates.</li>
 * </ul>
 */
public final class SnippetExpander {

    private SnippetExpander() {
    }

    /** A trigger prepared for matching: whitespace-collapsed, case-folded. */
    private static final class Prepared {
        final String foldedTrigger;
        final String expansion;

        Prepared(String foldedTrigger, String expansion) {
            this.foldedTrigger = foldedTrigger;
            this.expansion = expansion;
        }
    }

    public static String expand(String text, List<SnippetStore.Snippet> snippets) {
        if (text == null || text.isEmpty() || snippets == null || snippets.isEmpty()) {
            return text;
        }
        List<Prepared> prepared = prepare(snippets);
        if (prepared.isEmpty()) return text;
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        int n = text.length();
        while (i < n) {
            int matchEnd = -1;
            String expansion = null;
            if (i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1))) {
                for (Prepared candidate : prepared) {
                    int end = matchAt(text, i, candidate.foldedTrigger);
                    if (end > i) {
                        matchEnd = end;
                        expansion = candidate.expansion;
                        break;
                    }
                }
            }
            if (matchEnd > i) {
                out.append(expansion);
                i = matchEnd;
            } else {
                out.append(text.charAt(i));
                i++;
            }
        }
        return out.toString();
    }

    private static List<Prepared> prepare(List<SnippetStore.Snippet> snippets) {
        List<Prepared> prepared = new ArrayList<>();
        for (SnippetStore.Snippet snippet : snippets) {
            if (snippet == null) continue;
            String folded = foldTrigger(snippet.trigger);
            if (folded.isEmpty() || snippet.expansion == null) continue;
            prepared.add(new Prepared(folded, snippet.expansion));
        }
        // Longest first, so at any position the longest trigger wins.
        Collections.sort(prepared,
                Comparator.comparingInt((Prepared p) -> p.foldedTrigger.length()).reversed());
        return prepared;
    }

    /** Trims, collapses whitespace runs to one space, and case-folds. */
    static String foldTrigger(String trigger) {
        if (trigger == null) return "";
        String lowered = trigger.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lowered.length());
        boolean pendingSpace = false;
        for (int i = 0; i < lowered.length(); i++) {
            char c = lowered.charAt(i);
            if (Character.isWhitespace(c)) {
                pendingSpace = sb.length() > 0;
            } else {
                if (pendingSpace) sb.append(' ');
                pendingSpace = false;
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Tries to match {@code foldedTrigger} at {@code start} in
     * {@code text}; returns the end index (exclusive) of the matched
     * span, or -1. The caller has already checked the boundary before
     * {@code start}; this checks the boundary after the span.
     */
    private static int matchAt(String text, int start, String foldedTrigger) {
        int p = start;
        int n = text.length();
        int m = foldedTrigger.length();
        for (int t = 0; t < m; t++) {
            char tc = foldedTrigger.charAt(t);
            if (tc == ' ') {
                if (p >= n || !Character.isWhitespace(text.charAt(p))) return -1;
                while (p < n && Character.isWhitespace(text.charAt(p))) p++;
            } else {
                if (p >= n || Character.toLowerCase(text.charAt(p)) != tc) return -1;
                p++;
            }
        }
        if (p < n && Character.isLetterOrDigit(text.charAt(p))) return -1;
        return p;
    }
}
