package com.marodriguezd.auratranscribe;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Voice-triggered snippets (Wispr Flow parity, adapted): the user saves a
 * trigger phrase and the text it expands to; when the finished dictation
 * contains the phrase, {@link SnippetExpander} swaps that span for the
 * saved text. Fully on-device and independent of post-processing.
 *
 * <p>Storage follows the {@link DictationHistory} pattern: one marker
 * file ({@link MarkerStore#SNIPPETS}) in {@code filesDir()}, written
 * atomically through {@link MarkerFileHelper}, one line per snippet,
 * {@code <base64(trigger)>\t<base64(expansion)>} in UTF-8. Base64 keeps
 * multi-line expansions and any punctuation from breaking the line
 * format, and malformed lines are skipped on load instead of failing
 * the whole list. The list is capped at {@link #MAX_SNIPPETS} entries so
 * the whole-file rewrite on every edit stays trivial.
 */
public final class SnippetStore {
    public static final String FILE_NAME = MarkerStore.SNIPPETS;
    public static final int MAX_TRIGGER_CHARS = 60;
    public static final int MAX_EXPANSION_CHARS = 4000;
    public static final int MAX_SNIPPETS = 200;

    private SnippetStore() {
    }

    /** One saved snippet: a trigger phrase and its expansion text. */
    public static final class Snippet {
        public final String trigger;
        public final String expansion;

        public Snippet(String trigger, String expansion) {
            this.trigger = trigger;
            this.expansion = expansion;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Snippet)) return false;
            Snippet that = (Snippet) other;
            return Objects.equals(trigger, that.trigger)
                    && Objects.equals(expansion, that.expansion);
        }

        @Override
        public int hashCode() {
            return Objects.hash(trigger, expansion);
        }

        @Override
        public String toString() {
            return "Snippet{trigger=" + trigger + ", expansionChars="
                    + (expansion != null ? expansion.length() : 0) + "}";
        }
    }

    /** Why a candidate snippet cannot be saved; {@link #NONE} when it can. */
    public enum Problem {
        NONE,
        EMPTY_TRIGGER,
        TRIGGER_TOO_LONG,
        EMPTY_EXPANSION,
        EXPANSION_TOO_LONG
    }

    /**
     * Validates a trigger/expansion pair as the editor collects it. The
     * trigger is judged trimmed (that is how it is stored and matched);
     * the expansion is judged as typed, so deliberate leading or trailing
     * spacing survives, but an all-whitespace expansion is empty.
     */
    public static Problem validate(String trigger, String expansion) {
        String trimmedTrigger = trigger != null ? trigger.trim() : "";
        if (trimmedTrigger.isEmpty()) return Problem.EMPTY_TRIGGER;
        if (trimmedTrigger.length() > MAX_TRIGGER_CHARS) return Problem.TRIGGER_TOO_LONG;
        if (expansion == null || expansion.trim().isEmpty()) return Problem.EMPTY_EXPANSION;
        if (expansion.length() > MAX_EXPANSION_CHARS) return Problem.EXPANSION_TOO_LONG;
        return Problem.NONE;
    }

    /** The stored form of a trigger: trimmed, as the user typed it. */
    public static String normalizeTrigger(String trigger) {
        return trigger != null ? trigger.trim() : "";
    }

    /** Identity used for duplicates and matching: trimmed, case-folded. */
    public static String triggerKey(String trigger) {
        return normalizeTrigger(trigger).toLowerCase(Locale.ROOT);
    }

    public static List<Snippet> parse(String raw) {
        List<Snippet> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        Map<String, Snippet> byKey = new LinkedHashMap<>();
        for (String line : raw.split("\\r?\\n")) {
            if (line.isEmpty()) continue;
            int tab = line.indexOf('\t');
            if (tab <= 0 || tab >= line.length() - 1) continue;
            String trigger;
            String expansion;
            try {
                trigger = new String(Base64.getDecoder().decode(line.substring(0, tab)),
                        StandardCharsets.UTF_8);
                expansion = new String(Base64.getDecoder().decode(line.substring(tab + 1)),
                        StandardCharsets.UTF_8);
            } catch (IllegalArgumentException malformed) {
                continue;
            }
            if (validate(trigger, expansion) != Problem.NONE) continue;
            String key = triggerKey(trigger);
            if (!byKey.containsKey(key)) {
                byKey.put(key, new Snippet(normalizeTrigger(trigger), expansion));
            }
            if (byKey.size() >= MAX_SNIPPETS) break;
        }
        out.addAll(byKey.values());
        return out;
    }

    public static String serialize(List<Snippet> snippets) {
        if (snippets == null || snippets.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        Base64.Encoder encoder = Base64.getEncoder();
        int written = 0;
        for (Snippet snippet : snippets) {
            if (snippet == null || validate(snippet.trigger, snippet.expansion) != Problem.NONE) {
                continue;
            }
            if (written > 0) sb.append('\n');
            sb.append(encoder.encodeToString(
                    normalizeTrigger(snippet.trigger).getBytes(StandardCharsets.UTF_8)));
            sb.append('\t');
            sb.append(encoder.encodeToString(
                    snippet.expansion.getBytes(StandardCharsets.UTF_8)));
            written++;
            if (written >= MAX_SNIPPETS) break;
        }
        return sb.toString();
    }

    public static List<Snippet> load(File filesDir) {
        if (filesDir == null) return Collections.emptyList();
        return parse(MarkerFileHelper.readStringFromFile(filesDir, FILE_NAME, ""));
    }

    /**
     * Whole-file save; an empty list removes the file (the helper deletes on
     * empty content, and {@link #load} treats a missing file as empty). The
     * read-back therefore defaults to "" — with a null default an empty save
     * could never verify, because the deleted file reads back as null.
     */
    public static boolean save(File filesDir, List<Snippet> snippets) {
        if (filesDir == null) return false;
        String content = serialize(snippets);
        if (!MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, content)) return false;
        return content.equals(
                MarkerFileHelper.readStringFromFile(filesDir, FILE_NAME, ""));
    }
}
