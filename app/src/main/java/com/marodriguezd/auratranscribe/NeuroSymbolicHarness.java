package com.marodriguezd.auratranscribe;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class NeuroSymbolicHarness {
    public static final int LOCAL_TEXT_BEFORE_MAX_CHARS = 160;

    static final String COMPACT_LOCAL_SYSTEM_PROMPT =
            "Clean the dictated transcript: fix punctuation, capitalization, grammar, "
                    + "filler words, and spoken self-corrections. Turn quantities expressed "
                    + "in words into digits when they are unambiguous. Keep the exact "
                    + "language, meaning, negations, numbers already written as digits, "
                    + "URLs, emails, and technical identifiers unchanged. Output ONLY the "
                    + "cleaned text with no preamble, quotes, or explanation.";

    private static final Pattern STUTTER_PATTERN = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}_])([\\p{L}]{2,})(?:[ \\t]+\\1)+(?![\\p{L}\\p{N}_])");

    private static final Pattern NUMBER_TOKEN_PATTERN = Pattern.compile(
            "(?<![\\p{L}_])\\d+(?:[.,:/-]\\d+)*%?(?![\\p{L}_])");

    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?i)(?:https?://|www\\.)[^\\s<>\"'()]+");

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "(?<![\\p{L}\\p{N}._%+-])[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}(?![\\p{L}\\p{N}._%+-])");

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
        FALLBACK_URL_EMAIL,
        FALLBACK_ORDER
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

        public String finalText() { return finalText; }
        public Verdict verdict() { return verdict; }

        @Override
        public String toString() {
            return "VerificationResult{verdict=" + verdict
                    + ", finalTextLen=" + finalText.length() + '}';
        }
    }

    /** Directive the local engines (Qwen3 family, SmolLM3) honour to
     *  skip their reasoning pass. Without it they generate a
     *  {@code <think>} block that the output sanitizer then discards —
     *  latency paid for tokens nobody reads. {@link #buildLocalPrompt}
     *  appends it to every system prompt bound for the local engine,
     *  and only there: it is added at local-prompt assembly time, never
     *  baked into a prompt body, so cloud requests never see it. */
    static final String NO_THINK_DIRECTIVE = "/no_think";

    private static String withNoThinkDirective(String systemPrompt) {
        String safe = systemPrompt != null ? systemPrompt : "";
        if (safe.contains(NO_THINK_DIRECTIVE)) return safe;
        return safe.isEmpty() ? NO_THINK_DIRECTIVE : safe + "\n" + NO_THINK_DIRECTIVE;
    }

    private NeuroSymbolicHarness() {}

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

    public static LocalPrompt buildLocalPrompt(String resolvedPrompt,
                                               boolean isDefaultBuiltInPrompt,
                                               String preparedText,
                                               DictationContext ctx,
                                               boolean isVoiceEditMode) {
        return buildLocalPrompt(resolvedPrompt, isDefaultBuiltInPrompt,
                preparedText, ctx, isVoiceEditMode, null);
    }

    /**
     * The same assembly with the dictation language known: on the
     * default built-in path the compact system prompt is the localised
     * one from {@link LocalizedRefinementPrompts} when the language is
     * one of the six shipped ones — the small local models follow a
     * compact prompt written in the language they are cleaning, with
     * worked examples in it, more reliably than the English one. An
     * unknown language (or {@code null}) keeps the shipped English
     * compact prompt verbatim. The non-default path is unchanged: the
     * caller already swapped an unmodified built-in preset body for its
     * localised variant before calling.
     */
    public static LocalPrompt buildLocalPrompt(String resolvedPrompt,
                                               boolean isDefaultBuiltInPrompt,
                                               String preparedText,
                                               DictationContext ctx,
                                               boolean isVoiceEditMode,
                                               String dictationLanguage) {
        String safePrepared = preparedText != null ? preparedText : "";
        DictationContext safeCtx = ctx != null ? ctx : DictationContext.EMPTY;
        String cappedBefore = capTail(safeCtx.getTextBeforeCursor(), LOCAL_TEXT_BEFORE_MAX_CHARS);
        DictationContext localCtx = DictationContext.of(
                safeCtx.getAppPackage(), cappedBefore, safeCtx.getSelectedText());

        if (isDefaultBuiltInPrompt && !isVoiceEditMode) {
            String localized = LocalizedRefinementPrompts.compactPrompt(dictationLanguage);
            String compactBase = localized != null ? localized : COMPACT_LOCAL_SYSTEM_PROMPT;
            String system = cappedBefore.isEmpty()
                    ? compactBase
                    : compactBase + "\nText before cursor: " + cappedBefore;
            return new LocalPrompt(withNoThinkDirective(system), safePrepared);
        }

        boolean injected = resolvedPrompt != null && resolvedPrompt.contains("${output}");
        String renderedSystem = PromptTemplate.render(
                resolvedPrompt, safePrepared, localCtx);
        String cleanSystem = renderedSystem != null ? renderedSystem.trim() : "";
        String userPrompt = injected
                ? "Apply the instructions to the transcript above."
                : safePrepared;
        return new LocalPrompt(withNoThinkDirective(cleanSystem), userPrompt);
    }

    // Local context budgeting: token estimation, fit and chunking.
    //
    // The native engine refuses a prompt that comes within
    // ENGINE_CONTEXT_HEADROOM_TOKENS of the loaded context size, and the
    // JNI layer maps that refusal to null, which postVerify then reports
    // as an empty answer: without budgeting, a long dictation silently
    // loses its LLM refinement. These helpers let the caller first raise
    // the effective context (up to the bridge ceiling) and otherwise
    // split the transcript into chunks that provably fit.

    /** Conservative chars-per-token divisor for alphabetic text: real
     *  tokenizers average better than this, so an estimate built on it
     *  never under-counts ordinary alphabetic dictation text. */
    static final double ESTIMATED_CHARS_PER_TOKEN = 2.0;

    /** Chars-per-token divisor for CJK text: the shipped models'
     *  tokenizers emit roughly one token per CJK character, so the
     *  alphabetic divisor would under-count a Chinese prompt by up to
     *  half and could declare a fit the engine then refuses. */
    static final double ESTIMATED_CHARS_PER_TOKEN_CJK = 1.0;

    /** Fixed allowance for the chat-template special tokens the engine
     *  wraps around the system and user messages. */
    static final int CHAT_TEMPLATE_OVERHEAD_TOKENS = 16;

    /** Headroom the native engine itself demands: it errors out when
     *  prompt tokens + 8 exceed the loaded context size. */
    static final int ENGINE_CONTEXT_HEADROOM_TOKENS = 8;

    /** Input size above which the local stage no longer asks the LLM to
     *  regenerate a dictation at all and delivers the deterministic text
     *  instead (conservative refinement for long dictations). The
     *  generation budget caps at {@link DeviceMemoryPolicy#MAX_ADAPTIVE_TOKENS}
     *  (512) output tokens, so at twice that many input tokens the model
     *  would have to compress the dictation by more than half merely to
     *  fit its own answer into the budget — the regime where the small
     *  on-device models drop and move whole sentences (observed in daily
     *  use, 2026-12-16). At the harness estimate of 2.0 chars/token this
     *  is ≈2,048 characters, roughly two minutes of dictation; the
     *  chunking boundary (≈4,600 characters, §1.5 of the study) sits far
     *  above it, so a dictation this long no longer reaches the chunk
     *  path either. Below the threshold the order guard in
     *  {@link #postVerify} is the protection instead. */
    public static final int LLM_REFINEMENT_MAX_INPUT_TOKENS =
            2 * DeviceMemoryPolicy.MAX_ADAPTIVE_TOKENS;

    /** Whether a cleaned dictation is beyond the conservative-refinement
     *  budget: longer than {@link #LLM_REFINEMENT_MAX_INPUT_TOKENS}
     *  estimated tokens. Token-based (not char-based) so CJK dictation,
     *  estimated at one token per character, is measured on the same
     *  scale the generation budget uses. */
    public static boolean exceedsLlmRefinementBudget(String cleanedText) {
        return estimateTokens(cleanedText) > LLM_REFINEMENT_MAX_INPUT_TOKENS;
    }

    public static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) return 0;
        return (int) Math.ceil(text.length() / charsPerToken(text));
    }

    /** The chars-per-token divisor that applies to {@code text}: the
     *  CJK divisor when the text is predominantly CJK characters, the
     *  conservative alphabetic divisor otherwise. Callers converting a
     *  token budget back into a character budget for a known text use
     *  this too, so both directions agree on the same text. */
    static double charsPerToken(String text) {
        return isPredominantlyCjk(text)
                ? ESTIMATED_CHARS_PER_TOKEN_CJK : ESTIMATED_CHARS_PER_TOKEN;
    }

    private static boolean isPredominantlyCjk(String text) {
        if (text == null || text.isEmpty()) return false;
        int total = 0;
        int cjk = 0;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            total++;
            if (isCjk(codePoint)) cjk++;
            i += Character.charCount(codePoint);
        }
        return cjk * 2 > total;
    }

    private static boolean isCjk(int codePoint) {
        return (codePoint >= 0x2E80 && codePoint <= 0x303F)
                || (codePoint >= 0x3040 && codePoint <= 0x30FF)
                || (codePoint >= 0x3400 && codePoint <= 0x4DBF)
                || (codePoint >= 0x4E00 && codePoint <= 0x9FFF)
                || (codePoint >= 0xAC00 && codePoint <= 0xD7AF)
                || (codePoint >= 0xF900 && codePoint <= 0xFAFF)
                || (codePoint >= 0xFF00 && codePoint <= 0xFF60);
    }

    public static int estimatePromptTokens(String systemPrompt, String userPrompt) {
        return estimateTokens(systemPrompt) + estimateTokens(userPrompt)
                + CHAT_TEMPLATE_OVERHEAD_TOKENS;
    }

    public static boolean promptFitsContext(int promptTokens, int maxTokens, int contextSize) {
        return promptTokens + maxTokens + ENGINE_CONTEXT_HEADROOM_TOKENS <= contextSize;
    }

    /**
     * The context size a request should load with: the configured size
     * when the prompt already fits, otherwise the smallest 256-token step
     * that fits, clamped to the bridge range (512–4096). Stepping keeps
     * repeated long dictations on one loaded context size instead of
     * reloading the model for every slightly different length.
     */
    public static int contextSizeForFit(int configuredContextSize, int promptTokens, int maxTokens) {
        int configured = LocalLlmBridge.clampContextSize(configuredContextSize);
        int needed = promptTokens + maxTokens + ENGINE_CONTEXT_HEADROOM_TOKENS;
        if (needed <= configured) return configured;
        int stepped = ((needed + 255) / 256) * 256;
        return LocalLlmBridge.clampContextSize(Math.max(configured, stepped));
    }

    /** One piece of a split transcript. {@code separatorBefore} is the
     *  separator that preceded this piece in the original text ("", " "
     *  or "\n"), so concatenating separator + text over all chunks
     *  reproduces the input exactly. */
    public static final class TextChunk {
        public final String text;
        public final String separatorBefore;

        public TextChunk(String text, String separatorBefore) {
            this.text = text != null ? text : "";
            this.separatorBefore = separatorBefore != null ? separatorBefore : "";
        }
    }

    /**
     * Splits {@code text} into chunks of at most {@code maxChunkChars}
     * characters, preferring paragraph boundaries, then sentence
     * boundaries, then word boundaries; a single word longer than the
     * budget is hard-split. The input is expected to be whitespace
     * normalized (single spaces, single "\n" between paragraphs), as
     * {@link #preProcess} produces.
     */
    public static List<TextChunk> splitIntoChunks(String text, int maxChunkChars) {
        List<TextChunk> chunks = new ArrayList<>();
        if (text == null || text.isEmpty()) return chunks;
        int budget = Math.max(1, maxChunkChars);
        if (text.length() <= budget) {
            chunks.add(new TextChunk(text, ""));
            return chunks;
        }
        List<String[]> units = new ArrayList<>();
        String[] paragraphs = text.split("\n", -1);
        for (int i = 0; i < paragraphs.length; i++) {
            if (paragraphs[i].isEmpty()) continue;
            addParagraphUnits(units, paragraphs[i], i == 0 ? "" : "\n", budget);
        }
        StringBuilder current = null;
        String currentSeparator = "";
        for (String[] unit : units) {
            if (current == null) {
                current = new StringBuilder(unit[1]);
                currentSeparator = unit[0];
                continue;
            }
            if (current.length() + unit[0].length() + unit[1].length() <= budget) {
                current.append(unit[0]).append(unit[1]);
            } else {
                chunks.add(new TextChunk(current.toString(), currentSeparator));
                current = new StringBuilder(unit[1]);
                currentSeparator = unit[0];
            }
        }
        if (current != null) chunks.add(new TextChunk(current.toString(), currentSeparator));
        if (!chunks.isEmpty()) {
            TextChunk first = chunks.get(0);
            chunks.set(0, new TextChunk(first.text, ""));
        }
        return chunks;
    }

    private static void addParagraphUnits(List<String[]> units, String paragraph,
                                          String separatorBefore, int budget) {
        if (paragraph.length() <= budget) {
            units.add(new String[]{separatorBefore, paragraph});
            return;
        }
        String[] sentences = paragraph.split("(?<=[.!?…])\\s+");
        boolean first = true;
        for (String sentence : sentences) {
            if (sentence.isEmpty()) continue;
            addSentenceUnits(units, sentence, first ? separatorBefore : " ", budget);
            first = false;
        }
    }

    private static void addSentenceUnits(List<String[]> units, String sentence,
                                         String separatorBefore, int budget) {
        String pendingSeparator = separatorBefore;
        StringBuilder group = new StringBuilder();
        for (String word : sentence.split(" ")) {
            if (word.isEmpty()) continue;
            if (word.length() > budget) {
                if (group.length() > 0) {
                    units.add(new String[]{pendingSeparator, group.toString()});
                    group.setLength(0);
                    pendingSeparator = " ";
                }
                for (int k = 0; k < word.length(); k += budget) {
                    String piece = word.substring(k, Math.min(word.length(), k + budget));
                    units.add(new String[]{k == 0 ? pendingSeparator : "", piece});
                }
                pendingSeparator = " ";
                continue;
            }
            if (group.length() == 0) {
                group.append(word);
            } else if (group.length() + 1 + word.length() <= budget) {
                group.append(' ').append(word);
            } else {
                units.add(new String[]{pendingSeparator, group.toString()});
                pendingSeparator = " ";
                group.setLength(0);
                group.append(word);
            }
        }
        if (group.length() > 0) units.add(new String[]{pendingSeparator, group.toString()});
    }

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

        if (llmOutput == null) return new VerificationResult(fallback, Verdict.FALLBACK_EMPTY);

        String candidate = ReasoningOutput.stripThinkBlocks(llmOutput).trim();
        if (!inv.originallyFenced) candidate = stripOuterCodeFences(candidate).trim();
        candidate = stripConversationalPreamble(candidate).trim();
        if (!inv.originallyQuoted) candidate = stripSpuriousWrappingQuotes(candidate).trim();
        if (candidate.isEmpty()) return new VerificationResult(fallback, Verdict.FALLBACK_EMPTY);

        if (hasDegenerateRepetitionLoop(candidate, cleanedInput)) {
            return new VerificationResult(fallback, Verdict.FALLBACK_LOOP);
        }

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

            if (!preservesSentenceOrder(cleanedInput, candidate)) {
                return new VerificationResult(fallback, Verdict.FALLBACK_ORDER);
            }

            candidate = restoreProtectedTokenCasing(candidate, inv.protectedTokens);

            candidate = applyCursorContinuationAlignment(
                    candidate, cleanedInput, ctx, inv.protectedTokens);
        }

        return new VerificationResult(candidate, Verdict.ACCEPTED);
    }

    /** Minimum bag-of-words Dice similarity for an output sentence to
     *  count as the same sentence as an input sentence in the order
     *  guard. Low enough that legitimate cleanup (fillers dropped,
     *  punctuation and capitalisation fixed, number words turned into
     *  digits, a dictionary correction) stays well above it; a moved
     *  sentence keeps its words, so it matches at ≈1.0 wherever it
     *  landed — similarity is never what acquits a permutation. */
    static final double ORDER_MATCH_MIN_SIMILARITY = 0.5;

    /**
     * The order guard: every input sentence must find its counterpart in
     * the output <em>in the same relative order</em>. The invariant
     * checks above are blind to sequence (numbers are compared as a set,
     * negations only counted), so a free regeneration that emits the
     * dictation's sentences permuted — the small local models' observed
     * failure on longer dictations — passed them all; this is the check
     * that catches it, and a rejection falls back to the deterministic
     * text like every other verdict.
     *
     * <p>Matching is sentence-by-sentence, monotonic: an input sentence
     * is matched to the most similar output sentence at or after the
     * previous match. A sentence with no forward match is looked for
     * behind the frontier: a strong match there that no earlier input
     * sentence consumed means the sentence emigrated backwards and the
     * output is rejected. Two tolerances keep legitimate cleanup from
     * tripping it: a backward match against an already-consumed output
     * sentence is read as the model merging two input sentences into
     * one (allowed), and an input sentence with no strong match anywhere
     * (dropped or rewritten beyond recognition) is not an order fault —
     * the length and invariant guards own that case. Texts with fewer
     * than two sentences on either side have nothing to permute.
     */
    static boolean preservesSentenceOrder(String input, String output) {
        List<String> inSentences = splitSentences(input);
        List<String> outSentences = splitSentences(output);
        if (inSentences.size() < 2 || outSentences.size() < 2) return true;

        List<Map<String, Integer>> inBags = new ArrayList<>(inSentences.size());
        for (String sentence : inSentences) inBags.add(wordBag(sentence));
        List<Map<String, Integer>> outBags = new ArrayList<>(outSentences.size());
        for (String sentence : outSentences) outBags.add(wordBag(sentence));

        boolean[] consumed = new boolean[outSentences.size()];
        int searchFrom = 0;
        for (int i = 0; i < inSentences.size(); i++) {
            int bestPos = -1;
            double bestSim = 0.0;
            for (int j = searchFrom; j < outSentences.size(); j++) {
                double sim = bagSimilarity(inBags.get(i), outBags.get(j));
                if (sim > bestSim) {
                    bestSim = sim;
                    bestPos = j;
                }
            }
            if (bestPos >= 0 && bestSim >= ORDER_MATCH_MIN_SIMILARITY) {
                if (!consumed[bestPos]) {
                    consumed[bestPos] = true;
                    searchFrom = bestPos + 1;
                }
                // A match against an already-consumed output sentence is
                // a merge of this input sentence into that one: allowed,
                // and the frontier does not move.
                continue;
            }
            for (int j = 0; j < searchFrom; j++) {
                if (!consumed[j]
                        && bagSimilarity(inBags.get(i), outBags.get(j))
                                >= ORDER_MATCH_MIN_SIMILARITY) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Sentences of a whitespace-normalized text: paragraphs first, then
     *  the same sentence boundary {@link #splitIntoChunks} prefers. */
    private static List<String> splitSentences(String text) {
        List<String> sentences = new ArrayList<>();
        if (text == null || text.isEmpty()) return sentences;
        for (String paragraph : text.split("\n", -1)) {
            for (String sentence : paragraph.split("(?<=[.!?…])\\s+")) {
                String trimmed = sentence.trim();
                if (!trimmed.isEmpty()) sentences.add(trimmed);
            }
        }
        return sentences;
    }

    /** Multiset of a sentence's words, lowercased and stripped of
     *  diacritics: the ASR side often lacks the accents the refinement
     *  restores (and vice versa), and case is exactly what cleanup is
     *  allowed to change — neither may count as a different word. */
    private static Map<String, Integer> wordBag(String sentence) {
        Map<String, Integer> bag = new HashMap<>();
        Matcher m = WORD_TOKEN_PATTERN.matcher(sentence);
        while (m.find()) {
            String word = Normalizer.normalize(
                    m.group().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                    .replaceAll("\\p{M}+", "");
            if (!word.isEmpty()) bag.merge(word, 1, Integer::sum);
        }
        return bag;
    }

    /** Dice coefficient over two word multisets: 1.0 for identical bags,
     *  0.0 for disjoint ones. */
    private static double bagSimilarity(Map<String, Integer> a, Map<String, Integer> b) {
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        int sizeA = 0;
        for (int count : a.values()) sizeA += count;
        int sizeB = 0;
        for (int count : b.values()) sizeB += count;
        int intersection = 0;
        for (Map.Entry<String, Integer> entry : a.entrySet()) {
            Integer other = b.get(entry.getKey());
            if (other != null) intersection += Math.min(entry.getValue(), other);
        }
        return (2.0 * intersection) / (sizeA + sizeB);
    }

    static String normalizeWhitespace(String input) {
        if (input == null || input.isEmpty()) return "";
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
                if (out.length() > 0) out.append('\n');
                out.append(line);
                consecutiveBlanks = 0;
            }
        }
        return out.toString().trim();
    }

    static String collapseAdjacentStutters(String input) {
        if (input == null || input.isEmpty()) return "";
        return STUTTER_PATTERN.matcher(input).replaceAll("$1");
    }

    static Set<String> extractNumberSkeletons(String text) {
        if (text == null || text.isEmpty()) return Collections.emptySet();
        Set<String> skeletons = new LinkedHashSet<>();
        Matcher matcher = NUMBER_TOKEN_PATTERN.matcher(text);
        while (matcher.find()) {
            String digits = matcher.group().replaceAll("[^0-9]", "");
            if (!digits.isEmpty()) skeletons.add(digits);
        }
        return skeletons;
    }

    static Set<String> extractUrlsAndEmails(String text) {
        if (text == null || text.isEmpty()) return Collections.emptySet();
        Set<String> tokens = new LinkedHashSet<>();
        Matcher urlMatcher = URL_PATTERN.matcher(text);
        while (urlMatcher.find()) {
            String cleaned = trimTrailingUrlPunctuation(urlMatcher.group());
            if (!cleaned.isEmpty()) tokens.add(cleaned);
        }
        Matcher emailMatcher = EMAIL_PATTERN.matcher(text);
        while (emailMatcher.find()) tokens.add(emailMatcher.group());
        return tokens;
    }

    private static String trimTrailingUrlPunctuation(String raw) {
        int end = raw.length();
        while (end > 0 && ".,;:!?)]}".indexOf(raw.charAt(end - 1)) >= 0) end--;
        return raw.substring(0, end);
    }

    static List<String> extractProtectedTokens(String text, Set<String> urlOrEmailTokens) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        LinkedHashSet<String> result = new LinkedHashSet<>(urlOrEmailTokens);
        String[] parts = text.split("\\s+");
        for (String rawPart : parts) {
            String token = stripOuterTokenPunctuation(rawPart);
            if (token.length() < 2) continue;
            if (isProtectedTechnicalToken(token)) result.add(token);
        }
        return new ArrayList<>(result);
    }

    private static String stripOuterTokenPunctuation(String raw) {
        int start = 0;
        int end = raw.length();
        while (start < end) {
            char c = raw.charAt(start);

            if (c == '-' && start + 1 < end && raw.charAt(start + 1) == '-') break;
            if (c == '/' && start + 1 < end && Character.isLetterOrDigit(raw.charAt(start + 1))) break;
            if (isOuterPunctuation(c)) {
                start++;
            } else {
                break;
            }
        }
        while (end > start && isOuterPunctuation(raw.charAt(end - 1))) end--;
        return raw.substring(start, end);
    }

    private static boolean isOuterPunctuation(char c) {
        return ".,;:!?()[]{}\"'«»`".indexOf(c) >= 0;
    }

    private static boolean isProtectedTechnicalToken(String token) {
        return CLI_FLAG_PATTERN.matcher(token).matches()
                || VERSION_TAG_PATTERN.matcher(token).matches()
                || (token.contains("_") && containsLetter(token))
                || ((token.contains("/") || token.contains("\\")) && containsLetter(token))
                || (KEBAB_CASE_PATTERN.matcher(token).matches() && containsLetter(token))
                || isCamelOrPascalCase(token)
                || isAllCapsAcronym(token);
    }

    private static boolean containsLetter(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) return true;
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
        if (token.length() < 2) return false;
        int letters = 0;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (Character.isLetter(c)) {
                if (!Character.isUpperCase(c)) return false;
                letters++;
            } else if (!Character.isDigit(c)) {
                return false;
            }
        }
        return letters >= 2;
    }

    static int countNegations(String text) {
        if (text == null || text.isEmpty()) return 0;
        int count = 0;
        Matcher matcher = NEGATION_PATTERN.matcher(text);
        while (matcher.find()) count++;
        return count;
    }

    private static boolean isWrappedInQuotes(String trimmed) {
        if (trimmed.length() < 2) return false;
        char first = trimmed.charAt(0), last = trimmed.charAt(trimmed.length() - 1);
        return (first == '"' && last == '"') || (first == '\'' && last == '\'') || (first == '«' && last == '»');
    }

    private static String capTail(String text, int maxChars) {
        if (text == null) return "";
        return text.length() <= maxChars ? text : text.substring(text.length() - maxChars);
    }

    private static String stripOuterCodeFences(String trimmed) {
        if (!trimmed.startsWith("```") || !trimmed.endsWith("```") || trimmed.length() < 6) return trimmed;
        String inner = trimmed.substring(3, trimmed.length() - 3);
        int newlineIdx = inner.indexOf('\n');
        if (newlineIdx >= 0) {
            String langLine = inner.substring(0, newlineIdx).trim();
            if (!langLine.contains(" ")) return inner.substring(newlineIdx + 1);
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
        if (trimmed.length() < 2) return trimmed;
        char first = trimmed.charAt(0), last = trimmed.charAt(trimmed.length() - 1);
        String inner = trimmed.substring(1, trimmed.length() - 1);
        if (first == '"' && last == '"' && !inner.contains("\"")) return inner;
        if (first == '«' && last == '»' && !inner.contains("«") && !inner.contains("»")) return inner;
        return trimmed;
    }

    static boolean hasDegenerateRepetitionLoop(String candidate, String input) {
        List<String> outWords = extractLowerWords(candidate);
        if (outWords.size() < 9) return false;
        List<String> inWords = extractLowerWords(input);
        int maxN = Math.min(8, outWords.size() / 3);
        for (int n = 3; n <= maxN; n++) {
            for (int start = 0; start <= outWords.size() - 3 * n; start++) {
                if (!matchesConsecutive(outWords, start, n, 3)) continue;
                if (!containsConsecutiveRepeat(inWords, outWords, start, n, 3)) return true;
            }
        }
        return false;
    }

    private static List<String> extractLowerWords(String text) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        List<String> words = new ArrayList<>();
        Matcher m = WORD_TOKEN_PATTERN.matcher(text);
        while (m.find()) words.add(m.group().toLowerCase(Locale.ROOT));
        return words;
    }

    private static boolean matchesConsecutive(List<String> words, int start, int n, int repeats) {
        for (int r = 1; r < repeats; r++)
            for (int i = 0; i < n; i++)
                if (!words.get(start + i).equals(words.get(start + r * n + i))) return false;
        return true;
    }

    private static boolean containsConsecutiveRepeat(List<String> haystack,
                                                     List<String> needleSource,
                                                     int needleStart,
                                                     int n,
                                                     int repeats) {
        if (haystack.size() < n * repeats) return false;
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
            if (match) return true;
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
            if (token == null || token.length() < 2) continue;
            Pattern p = Pattern.compile(
                    "(?iu)(?<![\\p{L}\\p{N}_])" + Pattern.quote(token) + "(?![\\p{L}\\p{N}_])");
            Matcher m = p.matcher(current);
            if (m.find()) current = m.replaceAll(Matcher.quoteReplacement(token));
        }
        return current;
    }

    static String applyCursorContinuationAlignment(String text,
                                                   String rawCleaned,
                                                   DictationContext ctx,
                                                   List<String> protectedTokens) {
        if (text == null || text.isEmpty() || ctx == null) return text != null ? text : "";
        String before = ctx.getTextBeforeCursor();
        if (before == null || before.isEmpty()) return text;

        if (before.endsWith("\n") || before.endsWith("\r")) return text;
        String trimmedBefore = before.trim();
        if (trimmedBefore.isEmpty()) return text;
        char lastBefore = trimmedBefore.charAt(trimmedBefore.length() - 1);
        if (isSentenceBoundaryChar(lastBefore)) return text;

        char firstChar = text.charAt(0);
        if (!Character.isUpperCase(firstChar)) return text;

        String firstWord = extractLeadingWord(text);
        if (firstWord.isEmpty()) return text;

        if (firstWord.equals("I") || firstWord.startsWith("I'") || firstWord.startsWith("I’")) return text;

        if (isAllCapsAcronym(firstWord) || isCamelOrPascalCase(firstWord)) return text;
        if (protectedTokens != null) {
            for (String prot : protectedTokens) {
                if (prot.equalsIgnoreCase(firstWord)) return text;
            }
        }

        String rawFirstWord = extractLeadingWord(rawCleaned != null ? rawCleaned : "");
        if (isAllCapsAcronym(rawFirstWord)) return text;

        return Character.toLowerCase(firstChar) + text.substring(1);
    }

    private static boolean isSentenceBoundaryChar(char c) {
        return ".!?:;\n¿¡-•".indexOf(c) >= 0;
    }

    private static String extractLeadingWord(String text) {
        int end = 0;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (!Character.isLetterOrDigit(c) && c != '\'' && c != '’' && c != '_' && c != '-') break;
            end++;
        }
        return text.substring(0, end);
    }
}
