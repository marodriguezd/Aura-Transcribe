package com.marodriguezd.auratranscribe;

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

public final class CorrectionLearner {
    public static final String CUSTOM_WORDS_FILE = MarkerStore.CUSTOM_WORDS;
    public static final String CANDIDATES_FILE = MarkerStore.CUSTOM_WORDS_CANDIDATES;
    public static final String ORIGINS_FILE = MarkerStore.CUSTOM_WORDS_ORIGINS;
    public static final int MIN_PROMOTIONS = 2;
    public static final int MAX_CANDIDATES = 200;
    /** Most words a single multi-word fold correction may span. */
    public static final int MAX_FOLD_CORRECTION_WORDS = 3;
    public static final int MIN_WORD_LENGTH = 3;
    public static final int MAX_WORD_LENGTH = 40;
    public static final long OBSERVATION_WINDOW_MS = 10_000L;
    /**
     * The accessibility path's longer window: a correction made after
     * re-reading the inserted text still counts, and every edit slides
     * the deadline. Only the accessibility service asks for it — the
     * IME's own observer keeps the default window.
     */
    public static final long ACCESSIBILITY_OBSERVATION_WINDOW_MS = 30_000L;
    public static final long DEBOUNCE_MS = 2_500L;
    private static final Object IO_LOCK = new Object();
    private final File filesDir;

    public enum Outcome { IGNORED, RECORDED_CANDIDATE, PROMOTED }

    public CorrectionLearner(File filesDir) {
        this.filesDir = filesDir;
    }

    public static String extractSingleWordCorrection(String originalInserted,
                                                     String observedEdited) {
        String[] pair = extractCorrectionPair(originalInserted, observedEdited);
        return pair != null ? pair[1] : null;
    }

    /**
     * The full correction behind {@link #extractSingleWordCorrection}:
     * {@code {heardForm, correctedForm}} when the observed edit changes
     * exactly one word into a plausible correction of it, null otherwise.
     * Learning records the pair (see {@link #recordObservation}), because
     * the wrong form is what a future dictation needs pinned down.
     */
    public static String[] extractCorrectionPair(String originalInserted,
                                                 String observedEdited) {
        if (originalInserted == null || observedEdited == null) return null;
        List<String> orig = tokenize(originalInserted), obs = tokenize(observedEdited);
        int m = orig.size(), n = obs.size();
        if (m == 0 || n == 0 || n < m) return null;
        String oldWord = null, newWord = null;
        if (n == m) {
            int diffIdx = -1;
            for (int i = 0; i < m; i++) {
                if (orig.get(i).equals(obs.get(i))) continue;
                if (diffIdx >= 0) return null;
                diffIdx = i;
            }
            if (diffIdx < 0) return null;
            oldWord = orig.get(diffIdx);
            newWord = obs.get(diffIdx);
        } else {
            if (m < 2) return null;
            int matches = 0;
            for (int offset = 0; offset <= n - m; offset++) {
                int diffs = 0, diffIdx = -1;
                for (int k = 0; k < m; k++) {
                    if (orig.get(k).equals(obs.get(offset + k))) continue;
                    diffs++;
                    diffIdx = k;
                    if (diffs > 1) break;
                }
                if (diffs == 0) return null;
                if (diffs != 1) continue;
                String candidateOld = orig.get(diffIdx), candidateNew = obs.get(offset + diffIdx);
                if (matches++ == 0) {
                    oldWord = candidateOld;
                    newWord = candidateNew;
                } else if (!candidateOld.equals(oldWord) || !candidateNew.equals(newWord)) {
                    return null;
                }
            }
            if (matches == 0) return null;
        }
        return oldWord != null && newWord != null && isValidCandidateWord(newWord)
                && isPlausibleCorrection(oldWord, newWord)
                ? new String[]{oldWord, newWord} : null;
    }

    /** Canonical candidates-file key (and dictionary line) for a pair. */
    public static String pairCandidateKey(String wrongForm, String rightForm) {
        return wrongForm + " => " + rightForm;
    }

    /**
     * Whether a candidates-file key is a learnable pair: it parses as a
     * {@code wrong => right} line and both sides are valid candidate
     * words. Pair keys are stored in the same candidates file as plain
     * words (which never contain {@code =}), so old readers skip pair
     * lines and new readers keep accepting legacy word-only files.
     */
    public static boolean isValidPairCandidateKey(String key) {
        String[] pair = parsePair(key);
        return pair != null && isValidCandidateWord(pair[0]) && isValidCandidateWord(pair[1]);
    }

    public static boolean isValidCandidateWord(String word) {
        if (word == null) return false;
        int len = word.length();
        if (len < MIN_WORD_LENGTH || len > MAX_WORD_LENGTH
                || word.startsWith("#") || word.indexOf('@') >= 0 || word.indexOf('=') >= 0) {
            return false;
        }
        String lower = word.toLowerCase(Locale.ROOT);
        if (lower.contains("://") || lower.startsWith("www.")) return false;
        boolean hasLetter = false;
        for (int i = 0; i < len; i++) {
            char c = word.charAt(i);
            if (c < 0x20 || c == 0x7F || Character.isWhitespace(c)) return false;
            hasLetter |= Character.isLetter(c);
        }
        return hasLetter;
    }

    static boolean isPlausibleCorrection(String oldWord, String newWord) {
        if (oldWord == null || newWord == null || oldWord.equals(newWord)) return false;
        String a = foldForComparison(oldWord), b = foldForComparison(newWord);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        int maxLen = Math.max(a.length(), b.length());
        int dist = levenshtein(a, b);
        return dist <= Math.max(3, maxLen / 2) && dist < maxLen;
    }

    /**
     * Every learnable correction in one observed edit: the classic
     * single-word correction of {@link #extractCorrectionPair}, or —
     * when the edit changes two or three words — a multi-word
     * correction only if <em>every</em> changed word is the same word
     * modulo case and accents (a fold correction: "nueva york" →
     * "Nueva York"). That is the strictest plausibility class the
     * single-word path already trusts; a multi-word edit that rewrites
     * any word for a different one stays unlearnable, because at two
     * words the false-positive cost of guessing explodes. Punctuation
     * edits are invisible here by design: the tokenizer strips
     * surrounding punctuation before anything is compared.
     */
    public static List<String[]> extractCorrectionPairs(String originalInserted,
                                                        String observedEdited) {
        String[] single = extractCorrectionPair(originalInserted, observedEdited);
        if (single != null) {
            List<String[]> one = new ArrayList<>(1);
            one.add(single);
            return one;
        }
        if (originalInserted == null || observedEdited == null) {
            return Collections.emptyList();
        }
        List<String> orig = tokenize(originalInserted), obs = tokenize(observedEdited);
        if (orig.isEmpty() || orig.size() != obs.size()) return Collections.emptyList();
        List<String[]> pairs = new ArrayList<>();
        for (int i = 0; i < orig.size(); i++) {
            String heard = orig.get(i), corrected = obs.get(i);
            if (heard.equals(corrected)) continue;
            if (!foldForComparison(heard).equals(foldForComparison(corrected))
                    || !isValidCandidateWord(corrected)) {
                return Collections.emptyList();
            }
            pairs.add(new String[]{heard, corrected});
        }
        if (pairs.size() < 2 || pairs.size() > MAX_FOLD_CORRECTION_WORDS) {
            return Collections.emptyList();
        }
        return pairs;
    }

    /**
     * Records one observed correction as pair candidates
     * ({@code heard => corrected}). The pair — not just the corrected
     * word — is what gets learned: on the {@link #MIN_PROMOTIONS}th
     * sighting the pair line joins the dictionary, where the Rust
     * corrector applies it to the exact mishearing. A correction whose
     * pair is already in the dictionary, or whose corrected word is
     * already a dictionary word on its own (the phonetic corrector
     * already maps the mishearing to it), teaches nothing and is
     * ignored. Legacy word-only candidates recorded by older versions
     * keep loading and promoting as bare words.
     */
    public Outcome recordObservation(String originalInserted, String observedEdited) {
        if (filesDir == null) return Outcome.IGNORED;
        List<String[]> pairs = extractCorrectionPairs(originalInserted, observedEdited);
        if (pairs.isEmpty()) return Outcome.IGNORED;
        synchronized (IO_LOCK) {
            Set<String> existingWords = loadCustomWordsSetLocked();
            Map<String, Integer> candidates = loadCandidatesLocked();
            boolean changed = false, recorded = false, promoted = false;
            Set<String> seenInThisObservation = new LinkedHashSet<>();
            for (String[] pair : pairs) {
                String candidate = pairCandidateKey(pair[0], pair[1]);
                // The same correction twice in one text is one sighting,
                // never two: the two-sighting rule counts observations.
                if (!seenInThisObservation.add(candidate)) continue;
                if (existingWords.contains(candidate) || existingWords.contains(pair[1])) {
                    if (candidates.remove(candidate) != null) changed = true;
                    continue;
                }
                int nextCount = candidates.getOrDefault(candidate, 0) + 1;
                if (nextCount < MIN_PROMOTIONS) {
                    candidates.remove(candidate);
                    candidates.put(candidate, nextCount);
                    recorded = true;
                    changed = true;
                    continue;
                }
                if (!appendCustomWordLocked(candidate)) continue;
                existingWords.add(candidate);
                recordLearnedOriginLocked(candidate);
                if (candidates.remove(candidate) != null) changed = true;
                promoted = true;
            }
            if (changed) {
                trimCandidatesLocked(candidates);
                saveCandidatesLocked(candidates);
            }
            if (promoted) return Outcome.PROMOTED;
            return recorded ? Outcome.RECORDED_CANDIDATE : Outcome.IGNORED;
        }
    }

    public Map<String, Integer> loadCandidates() {
        if (filesDir == null) return Collections.emptyMap();
        synchronized (IO_LOCK) {
            return loadCandidatesLocked();
        }
    }

    /**
     * Promotes a pending candidate into the custom words right away (the
     * Dictionary screen's Accept action), without waiting for the second
     * sighting {@link #recordObservation} requires. Returns false when the
     * word is not a pending candidate or the dictionary write fails.
     */
    public boolean promoteCandidate(String word) {
        if (filesDir == null || word == null || word.trim().isEmpty()) return false;
        String candidate = word.trim();
        synchronized (IO_LOCK) {
            Map<String, Integer> candidates = loadCandidatesLocked();
            if (!candidates.containsKey(candidate)) return false;
            boolean alreadyInDictionary = loadCustomWordsSetLocked().contains(candidate);
            if (!alreadyInDictionary && !appendCustomWordLocked(candidate)) {
                return false;
            }
            if (!alreadyInDictionary) recordLearnedOriginLocked(candidate);
            candidates.remove(candidate);
            return saveCandidatesLocked(candidates);
        }
    }

    /**
     * The dictionary entries the learner itself put there, as opposed
     * to the ones the user typed. Origins live in their own sidecar
     * file (one entry per line, the entry's exact dictionary text): the
     * {@code custom_words} file is the Rust corrector's contract and
     * gains no annotation, so existing dictionaries — and older app
     * versions reading them — are untouched. A missing sidecar simply
     * means every entry counts as added by hand.
     */
    public Set<String> loadLearnedOrigins() {
        if (filesDir == null) return Collections.emptySet();
        synchronized (IO_LOCK) {
            return loadLearnedOriginsLocked();
        }
    }

    /** Drops the learned origin of entries that left the dictionary. */
    public int forgetLearnedOrigins(Collection<String> entries) {
        if (filesDir == null || entries == null || entries.isEmpty()) return 0;
        synchronized (IO_LOCK) {
            Set<String> origins = loadLearnedOriginsLocked();
            int removed = 0;
            for (String entry : entries) {
                if (entry != null && origins.remove(entry.trim())) removed++;
            }
            if (removed > 0) saveLearnedOriginsLocked(origins);
            return removed;
        }
    }

    private Set<String> loadLearnedOriginsLocked() {
        return parseCustomWords(
                MarkerFileHelper.readStringFromFile(filesDir, ORIGINS_FILE, ""));
    }

    private void recordLearnedOriginLocked(String entry) {
        Set<String> origins = loadLearnedOriginsLocked();
        if (origins.add(entry)) saveLearnedOriginsLocked(origins);
    }

    private void saveLearnedOriginsLocked(Set<String> origins) {
        StringBuilder sb = new StringBuilder();
        for (String origin : origins) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(origin);
        }
        MarkerFileHelper.writeStringToFile(filesDir, ORIGINS_FILE, sb.toString());
    }

    public boolean removeCandidate(String word) {
        if (filesDir == null || word == null || word.trim().isEmpty()) return false;
        synchronized (IO_LOCK) {
            Map<String, Integer> candidates = loadCandidatesLocked();
            return candidates.remove(word.trim()) != null && saveCandidatesLocked(candidates);
        }
    }

    public int removeCandidates(Collection<String> words) {
        if (filesDir == null || words == null || words.isEmpty()) return 0;
        synchronized (IO_LOCK) {
            Map<String, Integer> candidates = loadCandidatesLocked();
            int removed = 0;
            for (String w : words) if (w != null && candidates.remove(w.trim()) != null) removed++;
            if (removed > 0) saveCandidatesLocked(candidates);
            return removed;
        }
    }

    public static Set<String> parseCustomWords(String raw) {
        Set<String> words = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) return words;
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) words.add(trimmed);
        }
        return words;
    }

    /**
     * Splits a dictionary line into a replacement pair. A line of the form
     * {@code wrong => right} (the syntax the Rust corrector applies: the
     * wrong form, matched exactly or phonetically, is replaced by the right
     * form verbatim) returns {@code {wrong, right}}; any other line —
     * including a pair with an empty side or a {@code #} comment — returns
     * null. A pair line is a single entry everywhere else: {@link
     * #parseCustomWords} keeps it whole and the Dictionary screen edits it
     * as one row.
     */
    public static String[] parsePair(String line) {
        if (line == null) return null;
        String trimmed = line.trim();
        if (trimmed.startsWith("#")) return null;
        int arrow = trimmed.indexOf("=>");
        if (arrow < 0) return null;
        String wrong = trimmed.substring(0, arrow).trim();
        String right = trimmed.substring(arrow + 2).trim();
        if (wrong.isEmpty() || right.isEmpty()) return null;
        return new String[]{wrong, right};
    }

    public static boolean isPairLine(String line) {
        return parsePair(line) != null;
    }

    private Set<String> loadCustomWordsSetLocked() {
        return parseCustomWords(
                MarkerFileHelper.readStringFromFile(filesDir, CUSTOM_WORDS_FILE, ""));
    }

    private boolean appendCustomWordLocked(String word) {
        String existing = MarkerFileHelper.readStringFromFile(filesDir, CUSTOM_WORDS_FILE, "");
        String updated = (existing == null || existing.isEmpty()) ? word : existing + "\n" + word;
        return MarkerFileHelper.writeStringToFile(filesDir, CUSTOM_WORDS_FILE, updated);
    }

    private Map<String, Integer> loadCandidatesLocked() {
        Map<String, Integer> map = new LinkedHashMap<>();
        String raw = MarkerFileHelper.readStringFromFile(filesDir, CANDIDATES_FILE, null);
        if (raw == null || raw.isEmpty()) return map;
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.trim();
            int eq = trimmed.lastIndexOf('=');
            if (eq <= 0 || eq >= trimmed.length() - 1) continue;
            String word = trimmed.substring(0, eq).trim();
            if (isValidPairCandidateKey(word)) {
                String[] pair = parsePair(word);
                word = pairCandidateKey(pair[0], pair[1]);
            } else if (!isValidCandidateWord(word)) {
                continue;
            }
            try {
                int count = Integer.parseInt(trimmed.substring(eq + 1).trim());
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
        Iterator<Map.Entry<String, Integer>> it = candidates.entrySet().iterator();
        while (candidates.size() > MAX_CANDIDATES && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    private boolean saveCandidatesLocked(Map<String, Integer> candidates) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> entry : candidates.entrySet()) {
            if (sb.length() > 0) sb.append('\n');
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
            if (!cleaned.isEmpty()) tokens.add(cleaned);
        }
        return tokens;
    }

    private static String stripSurroundingPunctuation(String token) {
        if (token == null || token.isEmpty()) return "";
        int start = 0, end = token.length();
        while (start < end && !Character.isLetterOrDigit(token.charAt(start))) start++;
        while (end > start && !Character.isLetterOrDigit(token.charAt(end - 1))
                && token.charAt(end - 1) != '+') end--;
        return token.substring(start, end);
    }

    private static String foldForComparison(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    static int levenshtein(String a, String b) {
        int m = a.length(), n = b.length();
        int[] prev = new int[n + 1], curr = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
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

    public static final class ObservationWindow {
        private final String originalInserted, targetPackage;
        private final long startedAtMs, windowMs;
        private final boolean restartOnEdit, sessionAnchored;
        private String latestObserved;
        private long lastEditAtMs;
        private boolean hasEdit, finalized;

        public ObservationWindow(String originalInserted, String targetPackage, long startedAtMs) {
            this(originalInserted, targetPackage, startedAtMs, OBSERVATION_WINDOW_MS, false);
        }

        /**
         * A window with its own duration. With {@code restartOnEdit} the
         * deadline is measured from the latest accepted edit instead of
         * from the insertion, so a user who re-reads the text before
         * fixing it is still observed; without it the window is a fixed
         * span from the insertion, exactly as the default window.
         */
        public ObservationWindow(String originalInserted, String targetPackage, long startedAtMs,
                                 long windowMs, boolean restartOnEdit) {
            this(originalInserted, targetPackage, startedAtMs, windowMs, restartOnEdit, false);
        }

        /**
         * A session-anchored window: the clock does not close it before
         * the first edit lands. The insertion-anchored deadline silently
         * dropped every correction a user made after re-reading the
         * dictated text at their own pace (the accessibility window's
         * 30 s ran out minutes before the fix in real use, and the
         * learner recorded nothing at all). The owner ends the session
         * instead — the accessibility service evaluates the window when
         * the field's window changes, when a new insertion supersedes
         * it, or when the service unbinds — so the observation lasts
         * exactly as long as the field session that received the
         * insertion. Once an edit lands, the usual sliding deadline
         * applies again, so a half-finished correction still closes.
         */
        public ObservationWindow(String originalInserted, String targetPackage, long startedAtMs,
                                 long windowMs, boolean restartOnEdit, boolean sessionAnchored) {
            this.originalInserted = originalInserted != null ? originalInserted : "";
            this.targetPackage = targetPackage != null ? targetPackage : "";
            this.startedAtMs = startedAtMs;
            this.windowMs = windowMs > 0 ? windowMs : OBSERVATION_WINDOW_MS;
            this.restartOnEdit = restartOnEdit;
            this.sessionAnchored = sessionAnchored;
        }

        public String getOriginalInserted() { return originalInserted; }
        public String getTargetPackage() { return targetPackage; }

        private long deadlineMs() {
            if (sessionAnchored && !hasEdit) return Long.MAX_VALUE;
            return (restartOnEdit && hasEdit ? lastEditAtMs : startedAtMs) + windowMs;
        }

        public boolean onEdit(String observedText, long nowMs) {
            if (finalized || observedText == null) return false;
            if (nowMs > deadlineMs()) {
                finalized = true;
                return false;
            }
            latestObserved = observedText;
            lastEditAtMs = nowMs;
            hasEdit = true;
            return true;
        }

        public boolean isExpired(long nowMs) {
            return finalized || nowMs > deadlineMs();
        }

        public boolean isDebounceElapsed(long nowMs) {
            return !finalized && hasEdit && nowMs - lastEditAtMs >= DEBOUNCE_MS;
        }

        public String consumeForEvaluation() {
            String result = finalized || !hasEdit ? null : latestObserved;
            finalized = true;
            return result;
        }

        public void cancel() {
            finalized = true;
            latestObserved = null;
            hasEdit = false;
        }

        @Override
        public String toString() {
            return "ObservationWindow{originalLen=" + originalInserted.length()
                    + ", hasEdit=" + hasEdit + ", finalized=" + finalized + "}";
        }
    }
}
