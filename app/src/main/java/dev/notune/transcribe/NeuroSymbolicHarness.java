package dev.notune.transcribe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic Neuro-Symbolic Harness wrapping compact on-device LLMs
 * (~0.5B–1B {@code Q4_K_M}) for dictation post-processing.
 *
 * <p>Instead of synthetic placeholder masking (which tiny models frequently
 * corrupt), this harness uses three deterministic stages:
 * <ol>
 *   <li><strong>Stage A ({@link #preProcess}):</strong> whitespace normalization,
 *       conservative adjacent ASR stutter collapse, invariant extraction
 *       (digit skeletons, technical tokens, URLs/emails, ES+EN negations,
 *       quotes/fences), and cursor-aligned deterministic fallback generation.</li>
 *   <li><strong>Stage B ({@link #buildLocalPrompt}):</strong> caps
 *       {@code ${text_before}} to the last {@value #LOCAL_TEXT_BEFORE_MAX_CHARS}
 *       characters and selects a low-token system prompt for default dictation
 *       while honoring custom {@link PromptProfiles}, {@link AppProfileRules},
 *       and Voice Edit Mode.</li>
 *   <li><strong>Stage C ({@link #postVerify}):</strong> strips reasoning tags,
 *       accidental fences, conversational preambles, and spurious quotes;
 *       rejects repetition loops; verifies length ratio, numbers, negations,
 *       and URLs/emails in dictation mode; restores protected technical casing;
 *       and aligns leading case for mid-sentence cursor continuation.</li>
 * </ol>
 *
 * <p>Pure Java (zero {@code android.*} imports). {@code toString()} on all
 * result types intentionally omits user text.</p>
 */
public final class NeuroSymbolicHarness {

    /** Maximum trailing characters of {@code textBeforeCursor} injected into local prompts. */
    public static final int LOCAL_TEXT_BEFORE_MAX_CHARS = 160;

    /** Compact, low-token default system prompt tuned for 0.5B–1B local LLMs. */
    static final String COMPACT_LOCAL_SYSTEM_PROMPT =
            "Clean the dictated transcript: fix punctuation, capitalization, grammar, "
                    + "filler words, and spoken self-corrections. Keep the exact language, "
                    + "meaning, negations, numbers, URLs, emails, and technical identifiers "
                    + "unchanged. Output ONLY the cleaned text with no preamble, quotes, "
                    + "or explanation.";

    // Adjacent case-insensitive word stutter of length >= 2 (letters only; digits untouched).
    private static final Pattern STUTTER_PATTERN = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}_])([\\p{L}]{2,})(?:[ \\t]+\\1)+(?![\\p{L}\\p{N}_])");

    // Standalone numeric tokens (digits with optional separators or trailing %).
    private static final Pattern NUMBER_TOKEN_PATTERN = Pattern.compile(
            "(?<![\\p{L}_])\\d+(?:[.,:/-]\\d+)*%?(?![\\p{L}_])");

    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?i)(?:https?://|www\\.)[^\\s<>\"'()]+");

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "(?<![\\p{L}\\p{N}._%+-])[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}(?![\\p{L}\\p{N}._%+-])");

    // ES+EN explicit negation words and English negative contractions (don't, can't, etc.).
    private static final Pattern NEGATION_PATTERN = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}_])(?:"
                    + "no|nunca|jamás|jamas|tampoco|ningún|ningun|ninguno|ninguna|sin|"
                    + "not|never|neither|nor|without|"
                    + "(?:do|does|did|is|are|was|were|has|have|had|wo|ca|sha|would|could|should|must|might|need|ai)n['’]t"
                    + ")(?![\\p{L}\\p{N}_])");

    private static final Pattern CLI_FLAG_PATTERN = Pattern.compile(
            "^--[A-Za-z0-9][A-Za-z0-9_-]*$");

    private static final Pattern VERSION_TAG_PATTERN = Pattern.compile(
            "^v\\d+(?:\\.\\d+)+$");

    private static final Pattern KEBAB_CASE_PATTERN = Pattern.compile(
            "^[A-Za-z0-9]+-[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$");

    private static final Pattern WORD_TOKEN_PATTERN = Pattern.compile(
            "[\\p{L}\\p{N}]+");

    // Common small-model conversational preambles in EN and ES.
    private static final Pattern PREAMBLE_PATTERN = Pattern.compile(
            "(?iu)^\\s*(?:"
                    + "here(?:'s|’s| is) the (?:corrected|cleaned|refined|edited|revised|updated|final) (?:text|transcript|output|version)|"
                    + "(?:corrected|cleaned|refined|edited|revised|final) (?:text|transcript|output|version)|"
                    + "output|result|answer|response|"
                    + "aquí tienes el texto (?:corregido|limpio|editado|revisado|final)|"
                    + "aqui tienes el texto (?:corregido|limpio|editado|revisado|final)|"
                    + "texto (?:corregido|limpio|editado|revisado|final)|"
                    + "resultado|salida|respuesta"
                    + ")(?:\\s*[:\\-–—]\\s*|\\s*\\r?\\n)\\s*");

    public enum Verdict {
        ACCEPTED,
        FALLBACK_EMPTY,
        FALLBACK_LOOP,
        FALLBACK_LENGTH,
        FALLBACK_NUMBERS,
        FALLBACK_NEGATION,
        FALLBACK_URL_EMAIL
    }

    public static final class InvariantSnapshot {
        public final Set<String> numberSkeletons;
        public final List<String> protectedTokens;
        public final Set<String> urlOrEmailTokens;
        public final int negationCount;
        public final boolean originallyQuoted;
        public final boolean originallyFenced;

        public InvariantSnapshot(Set<String> numberSkeletons,
                                 List<String> protectedTokens,
                                 Set<String> urlOrEmailTokens,
                                 int negationCount,
                                 boolean originallyQuoted,
                                 boolean originallyFenced) {
            this.numberSkeletons = Collections.unmodifiableSet(new LinkedHashSet<>(numberSkeletons));
            this.protectedTokens = Collections.unmodifiableList(new ArrayList<>(protectedTokens));
            this.urlOrEmailTokens = Collections.unmodifiableSet(new LinkedHashSet<>(urlOrEmailTokens));
            this.negationCount = negationCount;
            this.originallyQuoted = originallyQuoted;
            this.originallyFenced = originallyFenced;
        }

        @Override
        public String toString() {
            return "InvariantSnapshot{"
                    + "numbers=" + numberSkeletons.size()
                    + ", protectedTokens=" + protectedTokens.size()
                    + ", urlOrEmail=" + urlOrEmailTokens.size()
                    + ", negationCount=" + negationCount
                    + ", originallyQuoted=" + originallyQuoted
                    + ", originallyFenced=" + originallyFenced
                    + '}';
        }
    }

    public static final class PreResult {
        public final String rawText;
        public final String cleanedText;
        public final String deterministicFallbackText;
        public final InvariantSnapshot invariants;

        public PreResult(String rawText,
                         String cleanedText,
                         String deterministicFallbackText,
                         InvariantSnapshot invariants) {
            this.rawText = rawText;
            this.cleanedText = cleanedText;
            this.deterministicFallbackText = deterministicFallbackText;
            this.invariants = invariants;
        }

        @Override
        public String toString() {
            return "PreResult{rawLen=" + rawText.length()
                    + ", cleanedLen=" + cleanedText.length()
                    + ", fallbackLen=" + deterministicFallbackText.length()
                    + ", invariants=" + invariants + '}';
        }
    }

    public static final class LocalPrompt {
        public final String systemPrompt;
        public final String userPrompt;

        public LocalPrompt(String systemPrompt, String userPrompt) {
            this.systemPrompt = systemPrompt != null ? systemPrompt : "";
            this.userPrompt = userPrompt != null ? userPrompt : "";
        }

        @Override
        public String toString() {
            return "LocalPrompt{systemLen=" + systemPrompt.length()
                    + ", userLen=" + userPrompt.length() + '}';
        }
    }

    public static final class VerificationResult {
        private final String finalText;
        private final Verdict verdict;

        public VerificationResult(String finalText, Verdict verdict) {
            this.finalText = finalText != null ? finalText : "";
            this.verdict = verdict != null ? verdict : Verdict.ACCEPTED;
        }

        public String finalText() {
            return finalText;
        }

        public Verdict verdict() {
            return verdict;
        }

        @Override
        public String toString() {
            return "VerificationResult{verdict=" + verdict
                    + ", finalTextLen=" + finalText.length() + '}';
        }
    }

    private NeuroSymbolicHarness() {
    }

    // ------------------------------------------------------------------
    // Stage A — Symbolic Pre-Processor
    // ------------------------------------------------------------------

    /**
     * Normalizes whitespace, collapses obvious adjacent ASR stutter duplicates,
     * extracts invariants, and computes a cursor-aligned deterministic fallback.
     */
    public static PreResult preProcess(String rawTranscript,
                                       DictationContext ctx,
                                       boolean isVoiceEditMode) {
        String safeRaw = rawTranscript != null ? rawTranscript : "";
        String normalized = normalizeWhitespace(safeRaw);
        String cleaned = collapseAdjacentStutters(normalized);

        Set<String> numberSkeletons = extractNumberSkeletons(cleaned);
        Set<String> urlOrEmailTokens = extractUrlsAndEmails(cleaned);
        List<String> protectedTokens = extractProtectedTokens(cleaned, urlOrEmailTokens);
        int negationCount = countNegations(cleaned);
        boolean originallyQuoted = isWrappedInQuotes(cleaned);
        boolean originallyFenced = cleaned.contains("```");

        InvariantSnapshot invariants = new InvariantSnapshot(
                numberSkeletons,
                protectedTokens,
                urlOrEmailTokens,
                negationCount,
                originallyQuoted,
                originallyFenced);

        String fallback = isVoiceEditMode
                ? cleaned
                : applyCursorContinuationAlignment(cleaned, cleaned, ctx, invariants.protectedTokens);

        return new PreResult(safeRaw, cleaned, fallback, invariants);
    }

    // ------------------------------------------------------------------
    // Stage B — Compact Local Prompt Builder
    // ------------------------------------------------------------------

    /**
     * Builds the {@code (systemPrompt, userPrompt)} pair for {@code local_llm}.
     *
     * <p>Caps {@code ${text_before}} to the last {@value #LOCAL_TEXT_BEFORE_MAX_CHARS}
     * characters so small models stay comfortably within the 1024-token baseline
     * budget. Uses a compact default prompt when the active profile is the
     * unmodified built-in default in dictation mode, and honors custom profiles,
     * per-app rules, and Voice Edit Mode otherwise.</p>
     */
    public static LocalPrompt buildLocalPrompt(String resolvedPrompt,
                                               boolean isDefaultBuiltInPrompt,
                                               String preparedText,
                                               DictationContext ctx,
                                               boolean isVoiceEditMode) {
        String safePrepared = preparedText != null ? preparedText : "";
        DictationContext safeCtx = ctx != null ? ctx : DictationContext.EMPTY;
        String cappedBefore = capTail(safeCtx.getTextBeforeCursor(), LOCAL_TEXT_BEFORE_MAX_CHARS);
        DictationContext localCtx = DictationContext.of(
                safeCtx.getAppPackage(), cappedBefore, safeCtx.getSelectedText());

        if (isDefaultBuiltInPrompt && !isVoiceEditMode) {
            String system = cappedBefore.isEmpty()
                    ? COMPACT_LOCAL_SYSTEM_PROMPT
                    : COMPACT_LOCAL_SYSTEM_PROMPT + "\nText before cursor: " + cappedBefore;
            return new LocalPrompt(system, safePrepared);
        }

        boolean injected = resolvedPrompt != null && resolvedPrompt.contains("${output}");
        String renderedSystem = PostProcessor.renderPromptTemplate(
                resolvedPrompt, safePrepared, localCtx);
        String cleanSystem = renderedSystem != null ? renderedSystem.trim() : "";
        String userPrompt = injected
                ? "Apply the instructions to the transcript above."
                : safePrepared;
        return new LocalPrompt(cleanSystem, userPrompt);
    }

    // ------------------------------------------------------------------
    // Stage C — Symbolic Post-LLM Verifier & Repair Gate
    // ------------------------------------------------------------------

    /**
     * Sanitizes, audits, repairs, and aligns raw local LLM output. Always
     * returns a non-null {@link VerificationResult} whose {@code finalText} is
     * guaranteed clean (falling back to {@code pre.deterministicFallbackText}
     * on any violation).
     */
    public static VerificationResult postVerify(String llmOutput,
                                                PreResult pre,
                                                DictationContext ctx,
                                                boolean isVoiceEditMode) {
        String fallback = pre != null ? pre.deterministicFallbackText : "";
        InvariantSnapshot inv = pre != null
                ? pre.invariants
                : new InvariantSnapshot(
                        Collections.emptySet(), Collections.emptyList(),
                        Collections.emptySet(), 0, false, false);
        String cleanedInput = pre != null ? pre.cleanedText : "";

        if (llmOutput == null) {
            return new VerificationResult(fallback, Verdict.FALLBACK_EMPTY);
        }

        // 1. Deterministic sanitization (both modes).
        String candidate = stripThinkBlocks(llmOutput).trim();
        if (!inv.originallyFenced) {
            candidate = stripOuterCodeFences(candidate).trim();
        }
        candidate = stripConversationalPreamble(candidate).trim();
        if (!inv.originallyQuoted) {
            candidate = stripSpuriousWrappingQuotes(candidate).trim();
        }
        if (candidate.isEmpty()) {
            return new VerificationResult(fallback, Verdict.FALLBACK_EMPTY);
        }

        // 2. Repetition-loop guard (both modes).
        if (hasDegenerateRepetitionLoop(candidate, cleanedInput)) {
            return new VerificationResult(fallback, Verdict.FALLBACK_LOOP);
        }

        // 3. Faithfulness & invariant audits (dictation mode ONLY).
        if (!isVoiceEditMode) {
            int inLen = cleanedInput.length();
            if (inLen >= 20) {
                int maxLen = Math.max((int) (inLen * 1.45) + 24, inLen + 40);
                int minLen = (int) (inLen * 0.45);
                if (candidate.length() > maxLen || candidate.length() < minLen) {
                    return new VerificationResult(fallback, Verdict.FALLBACK_LENGTH);
                }
            }

            if (!inv.numberSkeletons.isEmpty()) {
                Set<String> outNumbers = extractNumberSkeletons(candidate);
                if (!outNumbers.containsAll(inv.numberSkeletons)) {
                    return new VerificationResult(fallback, Verdict.FALLBACK_NUMBERS);
                }
            }

            if (inv.negationCount > 0 && countNegations(candidate) == 0) {
                return new VerificationResult(fallback, Verdict.FALLBACK_NEGATION);
            }

            if (!inv.urlOrEmailTokens.isEmpty()) {
                String lowerOut = candidate.toLowerCase(Locale.ROOT);
                for (String token : inv.urlOrEmailTokens) {
                    if (!lowerOut.contains(token.toLowerCase(Locale.ROOT))) {
                        return new VerificationResult(fallback, Verdict.FALLBACK_URL_EMAIL);
                    }
                }
            }

            // 4. Deterministic technical casing restoration (dictation mode).
            candidate = restoreProtectedTokenCasing(candidate, inv.protectedTokens);

            // 5. Cursor-continuation alignment (dictation mode).
            candidate = applyCursorContinuationAlignment(
                    candidate, cleanedInput, ctx, inv.protectedTokens);
        }

        return new VerificationResult(candidate, Verdict.ACCEPTED);
    }

    // ------------------------------------------------------------------
    // Internal Helpers
    // ------------------------------------------------------------------

    static String normalizeWhitespace(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String unified = input.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = unified.split("\n", -1);
        StringBuilder out = new StringBuilder(unified.length());
        int consecutiveBlanks = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].replaceAll("[ \\t\\u00A0]+", " ").trim();
            if (line.isEmpty()) {
                if (out.length() > 0 && consecutiveBlanks == 0) {
                    out.append('\n');
                    consecutiveBlanks++;
                }
            } else {
                if (out.length() > 0) {
                    out.append('\n');
                }
                out.append(line);
                consecutiveBlanks = 0;
            }
        }
        return out.toString().trim();
    }

    static String collapseAdjacentStutters(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        return STUTTER_PATTERN.matcher(input).replaceAll("$1");
    }

    static Set<String> extractNumberSkeletons(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> skeletons = new LinkedHashSet<>();
        Matcher matcher = NUMBER_TOKEN_PATTERN.matcher(text);
        while (matcher.find()) {
            String digits = matcher.group().replaceAll("[^0-9]", "");
            if (!digits.isEmpty()) {
                skeletons.add(digits);
            }
        }
        return skeletons;
    }

    static Set<String> extractUrlsAndEmails(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> tokens = new LinkedHashSet<>();
        Matcher urlMatcher = URL_PATTERN.matcher(text);
        while (urlMatcher.find()) {
            String cleaned = trimTrailingUrlPunctuation(urlMatcher.group());
            if (!cleaned.isEmpty()) {
                tokens.add(cleaned);
            }
        }
        Matcher emailMatcher = EMAIL_PATTERN.matcher(text);
        while (emailMatcher.find()) {
            tokens.add(emailMatcher.group());
        }
        return tokens;
    }

    private static String trimTrailingUrlPunctuation(String raw) {
        int end = raw.length();
        while (end > 0) {
            char c = raw.charAt(end - 1);
            if (c == '.' || c == ',' || c == ';' || c == ':' || c == '!' || c == '?'
                    || c == ')' || c == ']' || c == '}') {
                end--;
            } else {
                break;
            }
        }
        return raw.substring(0, end);
    }

    static List<String> extractProtectedTokens(String text, Set<String> urlOrEmailTokens) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        LinkedHashSet<String> result = new LinkedHashSet<>(urlOrEmailTokens);
        String[] parts = text.split("\\s+");
        for (String rawPart : parts) {
            String token = stripOuterTokenPunctuation(rawPart);
            if (token.length() < 2) {
                continue;
            }
            if (isProtectedTechnicalToken(token)) {
                result.add(token);
            }
        }
        return new ArrayList<>(result);
    }

    private static String stripOuterTokenPunctuation(String raw) {
        int start = 0;
        int end = raw.length();
        while (start < end) {
            char c = raw.charAt(start);
            // Preserve leading "--" for CLI flags and leading "/" for paths.
            if (c == '-' && start + 1 < end && raw.charAt(start + 1) == '-') {
                break;
            }
            if (c == '/' && start + 1 < end && Character.isLetterOrDigit(raw.charAt(start + 1))) {
                break;
            }
            if (isOuterPunctuation(c)) {
                start++;
            } else {
                break;
            }
        }
        while (end > start && isOuterPunctuation(raw.charAt(end - 1))) {
            end--;
        }
        return raw.substring(start, end);
    }

    private static boolean isOuterPunctuation(char c) {
        return c == '.' || c == ',' || c == ';' || c == ':' || c == '!' || c == '?'
                || c == '(' || c == ')' || c == '[' || c == ']' || c == '{' || c == '}'
                || c == '"' || c == '\'' || c == '«' || c == '»' || c == '`';
    }

    private static boolean isProtectedTechnicalToken(String token) {
        if (CLI_FLAG_PATTERN.matcher(token).matches()) {
            return true;
        }
        if (VERSION_TAG_PATTERN.matcher(token).matches()) {
            return true;
        }
        if (token.contains("_") && containsLetter(token)) {
            return true;
        }
        if ((token.contains("/") || token.contains("\\")) && containsLetter(token)) {
            return true;
        }
        if (KEBAB_CASE_PATTERN.matcher(token).matches() && containsLetter(token)) {
            return true;
        }
        if (isCamelOrPascalCase(token)) {
            return true;
        }
        if (isAllCapsAcronym(token)) {
            return true;
        }
        return false;
    }

    private static boolean containsLetter(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isLetter(s.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCamelOrPascalCase(String token) {
        boolean hasLower = false;
        boolean hasInternalUpper = false;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (Character.isLowerCase(c)) {
                hasLower = true;
            } else if (Character.isUpperCase(c) && i > 0) {
                hasInternalUpper = true;
            }
        }
        return hasLower && hasInternalUpper;
    }

    private static boolean isAllCapsAcronym(String token) {
        if (token.length() < 2) {
            return false;
        }
        int letters = 0;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (Character.isLetter(c)) {
                if (!Character.isUpperCase(c)) {
                    return false;
                }
                letters++;
            } else if (!Character.isDigit(c)) {
                return false;
            }
        }
        return letters >= 2;
    }

    static int countNegations(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int count = 0;
        Matcher matcher = NEGATION_PATTERN.matcher(text);
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static boolean isWrappedInQuotes(String trimmed) {
        if (trimmed.length() < 2) {
            return false;
        }
        char first = trimmed.charAt(0);
        char last = trimmed.charAt(trimmed.length() - 1);
        return (first == '"' && last == '"')
                || (first == '\'' && last == '\'')
                || (first == '«' && last == '»');
    }

    private static String capTail(String text, int maxChars) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.length() <= maxChars) {
            return text;
        }
        return text.substring(text.length() - maxChars);
    }

    private static String stripThinkBlocks(String input) {
        String lower = input.toLowerCase(Locale.ROOT);
        final String openTag = "<think>";
        final String closeTag = "</think>";

        if (!lower.contains(openTag) && !lower.contains(closeTag)) {
            return input;
        }

        StringBuilder out = new StringBuilder(input.length());
        int cursor = 0;

        int firstClose = lower.indexOf(closeTag);
        if (firstClose >= 0) {
            int firstOpen = lower.indexOf(openTag);
            if (firstOpen < 0 || firstClose < firstOpen) {
                cursor = firstClose + closeTag.length();
            }
        }

        while (cursor < input.length()) {
            int openIdx = lower.indexOf(openTag, cursor);
            if (openIdx >= 0) {
                out.append(input, cursor, openIdx);
                int afterOpen = openIdx + openTag.length();
                int closeIdx = lower.indexOf(closeTag, afterOpen);
                if (closeIdx >= 0) {
                    cursor = closeIdx + closeTag.length();
                } else {
                    break;
                }
            } else {
                out.append(input, cursor, input.length());
                break;
            }
        }
        return out.toString();
    }

    private static String stripOuterCodeFences(String trimmed) {
        if (!trimmed.startsWith("```") || !trimmed.endsWith("```") || trimmed.length() < 6) {
            return trimmed;
        }
        String inner = trimmed.substring(3, trimmed.length() - 3);
        int newlineIdx = inner.indexOf('\n');
        if (newlineIdx >= 0) {
            String langLine = inner.substring(0, newlineIdx).trim();
            if (!langLine.contains(" ")) {
                return inner.substring(newlineIdx + 1);
            }
        }
        return inner;
    }

    private static String stripConversationalPreamble(String text) {
        String current = text;
        for (int i = 0; i < 2; i++) {
            Matcher m = PREAMBLE_PATTERN.matcher(current);
            if (m.find() && m.start() == 0) {
                current = current.substring(m.end());
            } else {
                break;
            }
        }
        return current;
    }

    private static String stripSpuriousWrappingQuotes(String trimmed) {
        if (trimmed.length() < 2) {
            return trimmed;
        }
        char first = trimmed.charAt(0);
        char last = trimmed.charAt(trimmed.length() - 1);
        if (first == '"' && last == '"') {
            String inner = trimmed.substring(1, trimmed.length() - 1);
            if (!inner.contains("\"")) {
                return inner;
            }
        } else if (first == '«' && last == '»') {
            String inner = trimmed.substring(1, trimmed.length() - 1);
            if (!inner.contains("«") && !inner.contains("»")) {
                return inner;
            }
        }
        return trimmed;
    }

    static boolean hasDegenerateRepetitionLoop(String candidate, String input) {
        List<String> outWords = extractLowerWords(candidate);
        if (outWords.size() < 9) {
            return false;
        }
        List<String> inWords = extractLowerWords(input);
        int maxN = Math.min(8, outWords.size() / 3);
        for (int n = 3; n <= maxN; n++) {
            for (int start = 0; start <= outWords.size() - 3 * n; start++) {
                if (matchesConsecutive(outWords, start, n, 3)) {
                    if (!containsConsecutiveRepeat(inWords, outWords, start, n, 3)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static List<String> extractLowerWords(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> words = new ArrayList<>();
        Matcher m = WORD_TOKEN_PATTERN.matcher(text);
        while (m.find()) {
            words.add(m.group().toLowerCase(Locale.ROOT));
        }
        return words;
    }

    private static boolean matchesConsecutive(List<String> words, int start, int n, int repeats) {
        for (int r = 1; r < repeats; r++) {
            int offset = start + r * n;
            for (int i = 0; i < n; i++) {
                if (!words.get(start + i).equals(words.get(offset + i))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean containsConsecutiveRepeat(List<String> haystack,
                                                     List<String> needleSource,
                                                     int needleStart,
                                                     int n,
                                                     int repeats) {
        if (haystack.size() < n * repeats) {
            return false;
        }
        for (int start = 0; start <= haystack.size() - n * repeats; start++) {
            boolean match = true;
            for (int r = 0; r < repeats && match; r++) {
                int offset = start + r * n;
                for (int i = 0; i < n; i++) {
                    if (!haystack.get(offset + i).equals(needleSource.get(needleStart + i))) {
                        match = false;
                        break;
                    }
                }
            }
            if (match) {
                return true;
            }
        }
        return false;
    }

    static String restoreProtectedTokenCasing(String candidate, List<String> protectedTokens) {
        if (candidate == null || candidate.isEmpty()
                || protectedTokens == null || protectedTokens.isEmpty()) {
            return candidate;
        }
        String current = candidate;
        for (String token : protectedTokens) {
            if (token == null || token.length() < 2) {
                continue;
            }
            Pattern p = Pattern.compile(
                    "(?iu)(?<![\\p{L}\\p{N}_])" + Pattern.quote(token) + "(?![\\p{L}\\p{N}_])");
            Matcher m = p.matcher(current);
            if (m.find()) {
                current = m.replaceAll(Matcher.quoteReplacement(token));
            }
        }
        return current;
    }

    static String applyCursorContinuationAlignment(String text,
                                                   String rawCleaned,
                                                   DictationContext ctx,
                                                   List<String> protectedTokens) {
        if (text == null || text.isEmpty() || ctx == null) {
            return text != null ? text : "";
        }
        String before = ctx.getTextBeforeCursor();
        if (before == null || before.isEmpty()) {
            return text;
        }
        // A trailing newline begins a new line/paragraph, not mid-sentence continuation.
        if (before.endsWith("\n") || before.endsWith("\r")) {
            return text;
        }
        String trimmedBefore = before.trim();
        if (trimmedBefore.isEmpty()) {
            return text;
        }
        char lastBefore = trimmedBefore.charAt(trimmedBefore.length() - 1);
        if (isSentenceBoundaryChar(lastBefore)) {
            return text;
        }

        char firstChar = text.charAt(0);
        if (!Character.isUpperCase(firstChar)) {
            return text;
        }

        String firstWord = extractLeadingWord(text);
        if (firstWord.isEmpty()) {
            return text;
        }
        // Keep English pronoun "I" and its contractions capitalized.
        if (firstWord.equals("I") || firstWord.startsWith("I'") || firstWord.startsWith("I’")) {
            return text;
        }
        // Keep acronyms, camelCase/PascalCase, and protected technical tokens intact.
        if (isAllCapsAcronym(firstWord) || isCamelOrPascalCase(firstWord)) {
            return text;
        }
        if (protectedTokens != null) {
            for (String prot : protectedTokens) {
                if (prot.equalsIgnoreCase(firstWord)) {
                    return text;
                }
            }
        }
        // If the raw transcript's first word was all-caps, keep it intact.
        String rawFirstWord = extractLeadingWord(rawCleaned != null ? rawCleaned : "");
        if (isAllCapsAcronym(rawFirstWord)) {
            return text;
        }

        return Character.toLowerCase(firstChar) + text.substring(1);
    }

    private static boolean isSentenceBoundaryChar(char c) {
        return c == '.' || c == '!' || c == '?' || c == ':' || c == ';'
                || c == '\n' || c == '¿' || c == '¡' || c == '-' || c == '•';
    }

    private static String extractLeadingWord(String text) {
        int end = 0;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (Character.isLetterOrDigit(c) || c == '\'' || c == '’' || c == '_' || c == '-') {
                end++;
            } else {
                break;
            }
        }
        return text.substring(0, end);
    }
}
