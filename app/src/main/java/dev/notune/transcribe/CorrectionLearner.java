package dev.notune.transcribe;

import java.io.File;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Automatically learns vocabulary into {@code filesDir()/custom_words} when the
 * user manually fixes a single misrecognized word shortly after dictation
 * insertion.
 *
 * <p>Pure Java (zero {@code android.*} imports) so all diffing, candidate
 * filtering, counter persistence, promotion, and observation-window rules are
 * directly unit-testable on the JVM. Never includes user words in
 * {@link #toString()}.</p>
 */
public final class CorrectionLearner {

    /** Persistent dictionary file read by {@code src/corrector.rs}. */
    public static final String CUSTOM_WORDS_FILE = "custom_words";

    /** Pending candidate counts ({@code word=count}, UTF-8 lines). */
    public static final String CANDIDATES_FILE = "custom_words_candidates";

    /** Number of consistent observations required to promote a candidate. */
    public static final int MIN_PROMOTIONS = 2;

    /** Maximum number of pending candidates retained on disk. */
    public static final int MAX_CANDIDATES = 200;

    /** Minimum accepted candidate word length. */
    public static final int MIN_WORD_LENGTH = 3;

    /** Maximum accepted candidate word length. */
    public static final int MAX_WORD_LENGTH = 40;

    /** Post-dictation observation window in milliseconds. */
    public static final long OBSERVATION_WINDOW_MS = 10_000L;

    /** Debounce delay in milliseconds to filter intermediate keystrokes. */
    public static final long DEBOUNCE_MS = 2_500L;

    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Object IO_LOCK = new Object();

    /** Outcome of evaluating a post-dictation edit observation. */
    public enum Outcome {
        IGNORED,
        RECORDED_CANDIDATE,
        PROMOTED
    }

    private final File filesDir;

    public CorrectionLearner(File filesDir) {
        this.filesDir = filesDir;
    }

    /**
     * Extracts a single-word substitution from {@code originalInserted} to
     * {@code observedEdited}, returning the corrected word or {@code null} when
     * the edit is not a clean single-word correction.
     *
     * <p>Supports exact token-count matches with one differing token as well as
     * {@code observedEdited} containing unchanged surrounding context anchored
     * by matching prefix/suffix tokens.</p>
     */
    public static String extractSingleWordCorrection(String originalInserted,
                                                     String observedEdited) {
        if (originalInserted == null || observedEdited == null) return null;
        List<String> orig = tokenize(originalInserted);
        List<String> obs = tokenize(observedEdited);
        int m = orig.size();
        int n = obs.size();
        if (m == 0 || n == 0 || n < m) {
            return null;
        }

        String oldWord = null;
        String newWord = null;

        if (n == m) {
            int diffIdx = -1;
            for (int i = 0; i < m; i++) {
                if (!orig.get(i).equals(obs.get(i))) {
                    if (diffIdx >= 0) return null; // More than 1 differing token
                    diffIdx = i;
                }
            }
            if (diffIdx < 0) return null;
            oldWord = orig.get(diffIdx);
            newWord = obs.get(diffIdx);
        } else {
            // observedEdited has surrounding context; require at least one
            // matching anchor token (m >= 2) to locate the dictated span safely.
            if (m < 2) return null;
            int matches = 0;
            for (int offset = 0; offset <= n - m; offset++) {
                int diffs = 0;
                int diffIdx = -1;
                for (int k = 0; k < m; k++) {
                    if (!orig.get(k).equals(obs.get(offset + k))) {
                        diffs++;
                        diffIdx = k;
                        if (diffs > 1) break;
                    }
                }
                if (diffs == 0) {
                    // The original dictated span is still verbatim inside the field.
                    return null;
                }
                if (diffs == 1) {
                    String candidateOld = orig.get(diffIdx);
                    String candidateNew = obs.get(offset + diffIdx);
                    if (matches == 0) {
                        oldWord = candidateOld;
                        newWord = candidateNew;
                        matches = 1;
                    } else if (!candidateOld.equals(oldWord) || !candidateNew.equals(newWord)) {
                        // Ambiguous alignment across multiple windows.
                        return null;
                    }
                }
            }
            if (matches == 0) return null;
        }

        if (oldWord == null || newWord == null) return null;
        if (!isValidCandidateWord(newWord)) return null;
        if (!isPlausibleCorrection(oldWord, newWord)) return null;
        return newWord;
    }

    /**
     * Validates a candidate word against length, character, number, email, URL,
     * and file-format constraints.
     */
    public static boolean isValidCandidateWord(String word) {
        if (word == null) return false;
        int len = word.length();
        if (len < MIN_WORD_LENGTH || len > MAX_WORD_LENGTH) return false;
        if (word.startsWith("#")) return false;
        if (word.indexOf('@') >= 0) return false;
        if (word.indexOf('=') >= 0) return false;
        String lower = word.toLowerCase(Locale.ROOT);
        if (lower.contains("://") || lower.startsWith("www.")) return false;

        boolean hasLetter = false;
        for (int i = 0; i < len; i++) {
            char c = word.charAt(i);
            if (c < 0x20 || c == 0x7F || Character.isWhitespace(c)) {
                return false;
            }
            if (Character.isLetter(c)) {
                hasLetter = true;
            }
        }
        return hasLetter;
    }

    /**
     * Checks that {@code oldWord -> newWord} is either a case/diacritics fix or
     * within a bounded case-insensitive, diacritics-folded Levenshtein distance
     * ({@code <= Math.max(3, maxLen / 2)} and strictly less than {@code maxLen}
     * so completely unrelated short-word swaps are rejected).
     */
    static boolean isPlausibleCorrection(String oldWord, String newWord) {
        if (oldWord == null || newWord == null || oldWord.equals(newWord)) {
            return false;
        }
        String a = foldForComparison(oldWord);
        String b = foldForComparison(newWord);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) {
            // Pure case or diacritics correction (e.g. "nemotrón" -> "Nemotron").
            return true;
        }
        int maxLen = Math.max(a.length(), b.length());
        int maxDist = Math.max(3, maxLen / 2);
        int dist = levenshtein(a, b);
        return dist <= maxDist && dist < maxLen;
    }

    /**
     * Evaluates a post-dictation edit observation, incrementing the pending
     * candidate counter or promoting the word into {@code custom_words} once it
     * reaches {@value #MIN_PROMOTIONS}.
     */
    public Outcome recordObservation(String originalInserted, String observedEdited) {
        if (filesDir == null) return Outcome.IGNORED;
        String candidate = extractSingleWordCorrection(originalInserted, observedEdited);
        if (candidate == null) return Outcome.IGNORED;

        synchronized (IO_LOCK) {
            Set<String> existingWords = loadCustomWordsSetLocked();
            Map<String, Integer> candidates = loadCandidatesLocked();
            if (existingWords.contains(candidate)) {
                if (candidates.remove(candidate) != null) {
                    saveCandidatesLocked(candidates);
                }
                return Outcome.IGNORED;
            }

            int nextCount = candidates.getOrDefault(candidate, 0) + 1;
            if (nextCount >= MIN_PROMOTIONS) {
                if (!appendCustomWordLocked(candidate)) {
                    return Outcome.IGNORED;
                }
                candidates.remove(candidate);
                saveCandidatesLocked(candidates);
                return Outcome.PROMOTED;
            }

            // Refresh recency order by removing before inserting at tail.
            candidates.remove(candidate);
            candidates.put(candidate, nextCount);
            trimCandidatesLocked(candidates);
            saveCandidatesLocked(candidates);
            return Outcome.RECORDED_CANDIDATE;
        }
    }

    /** Loads pending candidates in recency order (oldest first). */
    public Map<String, Integer> loadCandidates() {
        if (filesDir == null) return Collections.emptyMap();
        synchronized (IO_LOCK) {
            return loadCandidatesLocked();
        }
    }

    /** Removes a single word from the pending candidates store. */
    public boolean removeCandidate(String word) {
        if (filesDir == null || word == null || word.trim().isEmpty()) return false;
        synchronized (IO_LOCK) {
            Map<String, Integer> candidates = loadCandidatesLocked();
            if (candidates.remove(word.trim()) == null) {
                return false;
            }
            return saveCandidatesLocked(candidates);
        }
    }

    /** Removes multiple words from the pending candidates store in one write. */
    public int removeCandidates(Collection<String> words) {
        if (filesDir == null || words == null || words.isEmpty()) return 0;
        synchronized (IO_LOCK) {
            Map<String, Integer> candidates = loadCandidatesLocked();
            int removed = 0;
            for (String w : words) {
                if (w != null && candidates.remove(w.trim()) != null) {
                    removed++;
                }
            }
            if (removed > 0) {
                saveCandidatesLocked(candidates);
            }
            return removed;
        }
    }

    /**
     * Parses non-comment, non-blank terms from raw {@code custom_words} content
     * (matching {@code src/corrector.rs} and {@link CustomWordsActivity}).
     */
    public static Set<String> parseCustomWords(String raw) {
        Set<String> words = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) return words;
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            if (line == null) continue;
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            words.add(trimmed);
        }
        return words;
    }

    private Set<String> loadCustomWordsSetLocked() {
        String raw = MarkerFileHelper.readStringFromFile(filesDir, CUSTOM_WORDS_FILE, "");
        return parseCustomWords(raw);
    }

    private boolean appendCustomWordLocked(String word) {
        String existing = MarkerFileHelper.readStringFromFile(filesDir, CUSTOM_WORDS_FILE, "");
        String updated = (existing == null || existing.isEmpty())
                ? word
                : (existing + "\n" + word);
        return MarkerFileHelper.writeStringToFile(filesDir, CUSTOM_WORDS_FILE, updated);
    }

    private Map<String, Integer> loadCandidatesLocked() {
        Map<String, Integer> map = new LinkedHashMap<>();
        String raw = MarkerFileHelper.readStringFromFile(filesDir, CANDIDATES_FILE, null);
        if (raw == null || raw.isEmpty()) return map;
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            if (line == null) continue;
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            int eq = trimmed.lastIndexOf('=');
            if (eq <= 0 || eq >= trimmed.length() - 1) continue;
            String word = trimmed.substring(0, eq).trim();
            String countStr = trimmed.substring(eq + 1).trim();
            if (!isValidCandidateWord(word)) continue;
            try {
                int count = Integer.parseInt(countStr);
                if (count > 0) {
                    map.remove(word);
                    map.put(word, count);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        trimCandidatesLocked(map);
        return map;
    }

    private static void trimCandidatesLocked(Map<String, Integer> candidates) {
        while (candidates.size() > MAX_CANDIDATES) {
            Iterator<Map.Entry<String, Integer>> it = candidates.entrySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
    }

    private boolean saveCandidatesLocked(Map<String, Integer> candidates) {
        if (candidates.isEmpty()) {
            return MarkerFileHelper.writeStringToFile(filesDir, CANDIDATES_FILE, "");
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> entry : candidates.entrySet()) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return MarkerFileHelper.writeStringToFile(filesDir, CANDIDATES_FILE, sb.toString());
    }

    static List<String> tokenize(String text) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        String[] parts = text.trim().split("\\s+");
        List<String> tokens = new ArrayList<>(parts.length);
        for (String part : parts) {
            String cleaned = stripSurroundingPunctuation(part);
            if (!cleaned.isEmpty()) {
                tokens.add(cleaned);
            }
        }
        return tokens;
    }

    private static String stripSurroundingPunctuation(String token) {
        if (token == null || token.isEmpty()) return "";
        int start = 0;
        int end = token.length();
        while (start < end && isStrippableLeading(token.charAt(start))) {
            start++;
        }
        while (end > start && isStrippableTrailing(token.charAt(end - 1))) {
            end--;
        }
        return token.substring(start, end);
    }

    private static boolean isStrippableLeading(char c) {
        return !Character.isLetterOrDigit(c);
    }

    private static boolean isStrippableTrailing(char c) {
        return !Character.isLetterOrDigit(c) && c != '+';
    }

    private static String foldForComparison(String value) {
        String nfd = Normalizer.normalize(value, Normalizer.Form.NFD);
        return COMBINING_MARKS.matcher(nfd).replaceAll("").toLowerCase(Locale.ROOT);
    }

    static int levenshtein(String a, String b) {
        int m = a.length();
        int n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = (ca == b.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(
                        Math.min(curr[j - 1] + 1, prev[j] + 1),
                        prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }

    @Override
    public String toString() {
        return "CorrectionLearner{minPromotions=" + MIN_PROMOTIONS
                + ", maxCandidates=" + MAX_CANDIDATES + "}";
    }

    /**
     * Pure-Java state machine enforcing the post-dictation observation window
     * ({@value #OBSERVATION_WINDOW_MS} ms) and edit debounce
     * ({@value #DEBOUNCE_MS} ms) so intermediate keystrokes never pollute
     * candidate counts and each insertion is evaluated at most once.
     */
    public static final class ObservationWindow {
        private final String originalInserted;
        private final String targetPackage;
        private final long startedAtMs;
        private String latestObserved;
        private long lastEditAtMs;
        private boolean hasEdit;
        private boolean finalized;

        public ObservationWindow(String originalInserted, String targetPackage, long startedAtMs) {
            this.originalInserted = originalInserted != null ? originalInserted : "";
            this.targetPackage = targetPackage != null ? targetPackage : "";
            this.startedAtMs = startedAtMs;
        }

        public String getOriginalInserted() {
            return originalInserted;
        }

        public String getTargetPackage() {
            return targetPackage;
        }

        /**
         * Records an observed text update if still within the observation
         * window. Returns {@code true} if the debounce timer should be reset.
         */
        public boolean onEdit(String observedText, long nowMs) {
            if (finalized || observedText == null) return false;
            if (nowMs - startedAtMs > OBSERVATION_WINDOW_MS) {
                finalized = true;
                return false;
            }
            this.latestObserved = observedText;
            this.lastEditAtMs = nowMs;
            this.hasEdit = true;
            return true;
        }

        /** Whether the session has expired or already been finalized. */
        public boolean isExpired(long nowMs) {
            return finalized || (nowMs - startedAtMs > OBSERVATION_WINDOW_MS);
        }

        /** Whether an edit has been observed and the debounce period has elapsed. */
        public boolean isDebounceElapsed(long nowMs) {
            return !finalized && hasEdit && (nowMs - lastEditAtMs >= DEBOUNCE_MS);
        }

        /**
         * Finalizes this window and returns the latest observed text for a
         * single {@link CorrectionLearner#recordObservation} evaluation, or
         * {@code null} if already finalized or no edits were observed.
         */
        public String consumeForEvaluation() {
            if (finalized || !hasEdit) {
                finalized = true;
                return null;
            }
            finalized = true;
            return latestObserved;
        }

        /** Cancels the window without evaluating any edits. */
        public void cancel() {
            finalized = true;
            latestObserved = null;
            hasEdit = false;
        }

        @Override
        public String toString() {
            return "ObservationWindow{originalLen=" + originalInserted.length()
                    + ", hasEdit=" + hasEdit
                    + ", finalized=" + finalized + "}";
        }
    }
}
