package com.marodriguezd.auratranscribe

import java.text.Normalizer
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashSet
import java.util.Locale
import java.util.regex.Matcher
import java.util.regex.Pattern

object NeuroSymbolicHarness {
    const val LOCAL_TEXT_BEFORE_MAX_CHARS: Int = 160

    const val COMPACT_LOCAL_SYSTEM_PROMPT: String =
        "Clean the dictated transcript: fix punctuation, capitalization, grammar, " +
            "filler words, and spoken self-corrections. Turn quantities expressed " +
            "in words into digits when they are unambiguous. Keep the exact " +
            "language, meaning, negations, numbers already written as digits, " +
            "URLs, emails, and technical identifiers unchanged. Output ONLY the " +
            "cleaned text with no preamble, quotes, or explanation."

    private val STUTTER_PATTERN: Pattern = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_])([\\p{L}]{2,})(?:[ \\t]+\\1)+(?![\\p{L}\\p{N}_])"
    )

    private val NUMBER_TOKEN_PATTERN: Pattern = Pattern.compile(
        "(?<![\\p{L}_])\\d+(?:[.,:/-]\\d+)*%?(?![\\p{L}_])"
    )

    private val URL_PATTERN: Pattern = Pattern.compile(
        "(?i)(?:https?://|www\\.)[^\\s<>\"'()]+"
    )

    private val EMAIL_PATTERN: Pattern = Pattern.compile(
        "(?<![\\p{L}\\p{N}._%+-])[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}(?![\\p{L}\\p{N}._%+-])"
    )

    private val NEGATION_PATTERN: Pattern = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_])(?:" +
            "no|nunca|jamás|jamas|tampoco|ningún|ningun|ninguno|ninguna|sin|" +
            "not|never|neither|nor|without|" +
            "(?:do|does|did|is|are|was|were|has|have|had|wo|ca|sha|would|could|should|must|might|need|ai)n['’]t" +
            ")(?![\\p{L}\\p{N}_])"
    )

    private val CLI_FLAG_PATTERN: Pattern = Pattern.compile(
        "^--[A-Za-z0-9][A-Za-z0-9_-]*$"
    )

    private val VERSION_TAG_PATTERN: Pattern = Pattern.compile(
        "^v\\d+(?:\\.\\d+)+$"
    )

    private val KEBAB_CASE_PATTERN: Pattern = Pattern.compile(
        "^[A-Za-z0-9]+-[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$"
    )

    private val WORD_TOKEN_PATTERN: Pattern = Pattern.compile(
        "[\\p{L}\\p{N}]+"
    )

    private val PREAMBLE_PATTERN: Pattern = Pattern.compile(
        "(?iu)^\\s*(?:" +
            "here(?:'s|’s| is) the (?:corrected|cleaned|refined|edited|revised|updated|final) (?:text|transcript|output|version)|" +
            "(?:corrected|cleaned|refined|edited|revised|final) (?:text|transcript|output|version)|" +
            "output|result|answer|response|" +
            "aquí tienes el texto (?:corregido|limpio|editado|revisado|final)|" +
            "aqui tienes el texto (?:corregido|limpio|editado|revisado|final)|" +
            "texto (?:corregido|limpio|editado|revisado|final)|" +
            "resultado|salida|respuesta" +
            ")(?:\\s*[:\\-–—]\\s*|\\s*\\r?\\n)\\s*"
    )

    enum class Verdict {
        ACCEPTED,
        FALLBACK_EMPTY,
        FALLBACK_LOOP,
        FALLBACK_LENGTH,
        FALLBACK_NUMBERS,
        FALLBACK_NEGATION,
        FALLBACK_URL_EMAIL,
        FALLBACK_ORDER
    }

    class InvariantSnapshot(
        numberSkeletons: Set<String>,
        protectedTokens: List<String>,
        urlOrEmailTokens: Set<String>,
        negationCount: Int,
        originallyQuoted: Boolean,
        originallyFenced: Boolean
    ) {
        @JvmField
        val numberSkeletons: Set<String> =
            Collections.unmodifiableSet(LinkedHashSet(numberSkeletons))

        @JvmField
        val protectedTokens: List<String> =
            Collections.unmodifiableList(ArrayList(protectedTokens))

        @JvmField
        val urlOrEmailTokens: Set<String> =
            Collections.unmodifiableSet(LinkedHashSet(urlOrEmailTokens))

        @JvmField
        val negationCount: Int = negationCount

        @JvmField
        val originallyQuoted: Boolean = originallyQuoted

        @JvmField
        val originallyFenced: Boolean = originallyFenced

        override fun toString(): String {
            return "InvariantSnapshot{" +
                "numbers=" + numberSkeletons.size +
                ", protectedTokens=" + protectedTokens.size +
                ", urlOrEmail=" + urlOrEmailTokens.size +
                ", negationCount=" + negationCount +
                ", originallyQuoted=" + originallyQuoted +
                ", originallyFenced=" + originallyFenced +
                '}'
        }
    }

    class PreResult(
        rawText: String,
        cleanedText: String,
        deterministicFallbackText: String,
        invariants: InvariantSnapshot
    ) {
        @JvmField
        val rawText: String = rawText

        @JvmField
        val cleanedText: String = cleanedText

        @JvmField
        val deterministicFallbackText: String = deterministicFallbackText

        @JvmField
        val invariants: InvariantSnapshot = invariants

        override fun toString(): String {
            return "PreResult{rawLen=" + rawText.length +
                ", cleanedLen=" + cleanedText.length +
                ", fallbackLen=" + deterministicFallbackText.length +
                ", invariants=" + invariants + '}'
        }
    }

    class LocalPrompt(systemPrompt: String?, userPrompt: String?) {
        @JvmField
        val systemPrompt: String = systemPrompt ?: ""

        @JvmField
        val userPrompt: String = userPrompt ?: ""

        override fun toString(): String {
            return "LocalPrompt{systemLen=" + systemPrompt.length +
                ", userLen=" + userPrompt.length + '}'
        }
    }

    class VerificationResult(finalText: String?, verdict: Verdict?) {
        private val finalText: String = finalText ?: ""
        private val verdict: Verdict = verdict ?: Verdict.ACCEPTED

        fun finalText(): String {
            return finalText
        }

        fun verdict(): Verdict {
            return verdict
        }

        override fun toString(): String {
            return "VerificationResult{verdict=" + verdict +
                ", finalTextLen=" + finalText.length + '}'
        }
    }

    /** Directive the local engines (Qwen3 family, SmolLM3) honour to
     *  skip their reasoning pass. Without it they generate a
     *  {@code <think>} block that the output sanitizer then discards —
     *  latency paid for tokens nobody reads. {@link #buildLocalPrompt}
     *  appends it to every system prompt bound for the local engine,
     *  and only there: it is added at local-prompt assembly time, never
     *  baked into a prompt body, so cloud requests never see it. */
    const val NO_THINK_DIRECTIVE: String = "/no_think"

    /** The user message of an injected prompt: when the body carries
     *  {@code ${output}} the transcript rides inside the rendered
     *  system prompt and this fixed instruction is the whole user
     *  message {@link #buildLocalPrompt} sends. */
    const val INJECTED_USER_INSTRUCTION: String =
        "Apply the instructions to the transcript above."

    private fun withNoThinkDirective(systemPrompt: String?): String {
        val safe = systemPrompt ?: ""
        if (safe.contains(NO_THINK_DIRECTIVE)) return safe
        return if (safe.isEmpty()) NO_THINK_DIRECTIVE else safe + "\n" + NO_THINK_DIRECTIVE
    }

    @JvmStatic
    fun preProcess(
        rawTranscript: String?,
        ctx: DictationContext?,
        isVoiceEditMode: Boolean
    ): PreResult {
        val safeRaw = rawTranscript ?: ""
        val normalized = normalizeWhitespace(safeRaw)
        val cleaned = collapseAdjacentStutters(normalized)

        val numberSkeletons = extractNumberSkeletons(cleaned)
        val urlOrEmailTokens = extractUrlsAndEmails(cleaned)
        val protectedTokens = extractProtectedTokens(cleaned, urlOrEmailTokens)
        val negationCount = countNegations(cleaned)
        val originallyQuoted = isWrappedInQuotes(cleaned)
        val originallyFenced = cleaned.contains("```")

        val invariants = InvariantSnapshot(
            numberSkeletons,
            protectedTokens,
            urlOrEmailTokens,
            negationCount,
            originallyQuoted,
            originallyFenced
        )

        val fallback = if (isVoiceEditMode) {
            cleaned
        } else {
            applyCursorContinuationAlignment(cleaned, cleaned, ctx, invariants.protectedTokens)
        }

        return PreResult(safeRaw, cleaned, fallback, invariants)
    }

    @JvmStatic
    fun buildLocalPrompt(
        resolvedPrompt: String?,
        isDefaultBuiltInPrompt: Boolean,
        preparedText: String?,
        ctx: DictationContext?,
        isVoiceEditMode: Boolean
    ): LocalPrompt {
        return buildLocalPrompt(
            resolvedPrompt, isDefaultBuiltInPrompt,
            preparedText, ctx, isVoiceEditMode, null
        )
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
    @JvmStatic
    fun buildLocalPrompt(
        resolvedPrompt: String?,
        isDefaultBuiltInPrompt: Boolean,
        preparedText: String?,
        ctx: DictationContext?,
        isVoiceEditMode: Boolean,
        dictationLanguage: String?
    ): LocalPrompt {
        val safePrepared = preparedText ?: ""
        val safeCtx = ctx ?: DictationContext.EMPTY
        val cappedBefore = capTail(safeCtx.textBeforeCursor, LOCAL_TEXT_BEFORE_MAX_CHARS)
        val localCtx = DictationContext.of(
            safeCtx.appPackage, cappedBefore, safeCtx.selectedText
        )

        if (isDefaultBuiltInPrompt && !isVoiceEditMode) {
            val localized = LocalizedRefinementPrompts.compactPrompt(dictationLanguage)
            val compactBase = localized ?: COMPACT_LOCAL_SYSTEM_PROMPT
            val system = if (cappedBefore.isEmpty()) {
                compactBase
            } else {
                compactBase + "\nText before cursor: " + cappedBefore
            }
            return LocalPrompt(withNoThinkDirective(system), safePrepared)
        }

        val injected = resolvedPrompt != null && resolvedPrompt.contains("\${output}")
        val renderedSystem = PromptTemplate.render(
            resolvedPrompt, safePrepared, localCtx
        )
        val cleanSystem = renderedSystem?.trim() ?: ""
        val userPrompt = if (injected) {
            INJECTED_USER_INSTRUCTION
        } else {
            safePrepared
        }
        return LocalPrompt(withNoThinkDirective(cleanSystem), userPrompt)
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
    const val ESTIMATED_CHARS_PER_TOKEN: Double = 2.0

    /** Chars-per-token divisor for CJK text: the shipped models'
     *  tokenizers emit roughly one token per CJK character, so the
     *  alphabetic divisor would under-count a Chinese prompt by up to
     *  half and could declare a fit the engine then refuses. */
    const val ESTIMATED_CHARS_PER_TOKEN_CJK: Double = 1.0

    /** Fixed allowance for the chat-template special tokens the engine
     *  wraps around the system and user messages. */
    const val CHAT_TEMPLATE_OVERHEAD_TOKENS: Int = 16

    /** Headroom the native engine itself demands: it errors out when
     *  prompt tokens + 8 exceed the loaded context size. */
    const val ENGINE_CONTEXT_HEADROOM_TOKENS: Int = 8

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
    const val LLM_REFINEMENT_MAX_INPUT_TOKENS: Int =
        2 * DeviceMemoryPolicy.MAX_ADAPTIVE_TOKENS

    /** Whether a cleaned dictation is beyond the conservative-refinement
     *  budget: longer than {@link #LLM_REFINEMENT_MAX_INPUT_TOKENS}
     *  estimated tokens. Token-based (not char-based) so CJK dictation,
     *  estimated at one token per character, is measured on the same
     *  scale the generation budget uses. */
    @JvmStatic
    fun exceedsLlmRefinementBudget(cleanedText: String?): Boolean {
        return estimateTokens(cleanedText) > LLM_REFINEMENT_MAX_INPUT_TOKENS
    }

    @JvmStatic
    fun estimateTokens(text: String?): Int {
        if (text == null || text.isEmpty()) return 0
        return Math.ceil(text.length / charsPerToken(text)).toInt()
    }

    /** The chars-per-token divisor that applies to {@code text}: the
     *  CJK divisor when the text is predominantly CJK characters, the
     *  conservative alphabetic divisor otherwise. Callers converting a
     *  token budget back into a character budget for a known text use
     *  this too, so both directions agree on the same text. */
    @JvmStatic
    fun charsPerToken(text: String?): Double {
        return if (isPredominantlyCjk(text)) {
            ESTIMATED_CHARS_PER_TOKEN_CJK
        } else {
            ESTIMATED_CHARS_PER_TOKEN
        }
    }

    private fun isPredominantlyCjk(text: String?): Boolean {
        if (text == null || text.isEmpty()) return false
        var total = 0
        var cjk = 0
        var i = 0
        while (i < text.length) {
            val codePoint = Character.codePointAt(text, i)
            total++
            if (isCjk(codePoint)) cjk++
            i += Character.charCount(codePoint)
        }
        return cjk * 2 > total
    }

    private fun isCjk(codePoint: Int): Boolean {
        return (codePoint >= 0x2E80 && codePoint <= 0x303F) ||
            (codePoint >= 0x3040 && codePoint <= 0x30FF) ||
            (codePoint >= 0x3400 && codePoint <= 0x4DBF) ||
            (codePoint >= 0x4E00 && codePoint <= 0x9FFF) ||
            (codePoint >= 0xAC00 && codePoint <= 0xD7AF) ||
            (codePoint >= 0xF900 && codePoint <= 0xFAFF) ||
            (codePoint >= 0xFF00 && codePoint <= 0xFF60)
    }

    @JvmStatic
    fun estimatePromptTokens(systemPrompt: String?, userPrompt: String?): Int {
        return estimateTokens(systemPrompt) + estimateTokens(userPrompt) +
            CHAT_TEMPLATE_OVERHEAD_TOKENS
    }

    @JvmStatic
    fun promptFitsContext(promptTokens: Int, maxTokens: Int, contextSize: Int): Boolean {
        return promptTokens + maxTokens + ENGINE_CONTEXT_HEADROOM_TOKENS <= contextSize
    }

    /**
     * The context size a request should load with: the configured size
     * when the prompt already fits, otherwise the smallest 256-token step
     * that fits, clamped to the bridge range (512–4096). Stepping keeps
     * repeated long dictations on one loaded context size instead of
     * reloading the model for every slightly different length.
     */
    @JvmStatic
    fun contextSizeForFit(configuredContextSize: Int, promptTokens: Int, maxTokens: Int): Int {
        val configured = LocalLlmBridge.clampContextSize(configuredContextSize)
        val needed = promptTokens + maxTokens + ENGINE_CONTEXT_HEADROOM_TOKENS
        if (needed <= configured) return configured
        val stepped = ((needed + 255) / 256) * 256
        return LocalLlmBridge.clampContextSize(Math.max(configured, stepped))
    }

    /** Largest assembled-prompt estimate that still fits the bridge
     *  context with the worst-case generation budget reserved:
     *  {@code LocalLlmBridge.MAX_CONTEXT_SIZE} (4,096) −
     *  {@link DeviceMemoryPolicy#MAX_ADAPTIVE_TOKENS} (512) −
     *  {@link #ENGINE_CONTEXT_HEADROOM_TOKENS} (8) = 3,576. A stored
     *  prompt body whose {@link #worstCaseAssembledPromptTokens} stays
     *  within this bound fits the context at the ceiling by
     *  construction, so {@link #promptFitsContext} always holds for it
     *  and the local stage never has to split a dictation. */
    const val MAX_WORST_CASE_PROMPT_TOKENS: Int =
        LocalLlmBridge.MAX_CONTEXT_SIZE - DeviceMemoryPolicy.MAX_ADAPTIVE_TOKENS -
            ENGINE_CONTEXT_HEADROOM_TOKENS

    /** The placeholders {@link PromptTemplate} substitutes, counted
     *  with the same pattern its render uses: every occurrence is
     *  replaced, so a body repeating {@code ${output}} multiplies the
     *  dictation it carries. */
    private val PROMPT_PLACEHOLDER: Regex =
        Regex("\\$\\{(output|app_package|text_before|selected_text)\\}")

    /** Length of the suffix {@link #withNoThinkDirective} appends to
     *  a system prompt that does not carry the directive yet:
     *  {@code "\n" + "/no_think"}. */
    private const val NO_THINK_SUFFIX_LENGTH: Int = 10

    /**
     * Upper bound on {@link #estimatePromptTokens} for the prompt the
     * local stage assembles from a stored user {@code promptBody},
     * over every dictation within the refinement budget and every
     * context within the {@link DictationContext} caps. This is the
     * bound the write paths enforce: the refinement budget caps the
     * dictation, but nothing else capped the body, and the fit
     * decision measures the assembled prompt — so an unbounded body
     * (a long custom profile, a restored backup) could overflow the
     * bridge ceiling with a short dictation.
     *
     * The arithmetic, per placeholder occurrence in the body:
     * {@code ${output}} is replaced by the prepared dictation, whose
     * estimate is at most {@link #LLM_REFINEMENT_MAX_INPUT_TOKENS} —
     * at most twice that many UTF-16 units (alphabetic divisor) and
     * at most that many CJK characters (CJK divisor);
     * {@code ${app_package}}, {@code ${text_before}} and
     * {@code ${selected_text}} are replaced by context fields capped
     * at 128, {@link #LOCAL_TEXT_BEFORE_MAX_CHARS} (the assembly
     * cap, tighter than the context's own 400) and 500 units. The
     * rendered system estimate is then bounded by the estimator's two
     * cases: the halved length, or — for a predominantly CJK render,
     * whose length is its CJK count plus a smaller non-CJK code-point
     * count plus at most one extra UTF-16 unit per such code point —
     * just under three times the CJK count. The user message adds
     * the fixed injected instruction when the body injects the
     * transcript, the whole dictation budget when it does not.
     */
    @JvmStatic
    fun worstCaseAssembledPromptTokens(promptBody: String?): Int {
        val body = promptBody ?: ""
        var outputCount = 0L
        var appPackageCount = 0L
        var textBeforeCount = 0L
        var selectedCount = 0L
        var skeletonLength = body.length.toLong()
        for (match in PROMPT_PLACEHOLDER.findAll(body)) {
            when (match.groupValues[1]) {
                "output" -> outputCount++
                "app_package" -> appPackageCount++
                "text_before" -> textBeforeCount++
                else -> selectedCount++
            }
            skeletonLength -= match.value.length
        }
        var skeletonCjk = 0L
        for (i in body.indices) {
            if (isCjk(body[i].code)) skeletonCjk++
        }
        val contextUnits = DictationContext.MAX_APP_PACKAGE_LENGTH * appPackageCount +
            LOCAL_TEXT_BEFORE_MAX_CHARS * textBeforeCount +
            DictationContext.MAX_SELECTED_TEXT_LENGTH * selectedCount
        val maxRenderedLength = skeletonLength +
            2L * LLM_REFINEMENT_MAX_INPUT_TOKENS * outputCount +
            contextUnits + NO_THINK_SUFFIX_LENGTH
        val maxRenderedCjk = skeletonCjk +
            LLM_REFINEMENT_MAX_INPUT_TOKENS * outputCount + contextUnits
        val systemBound = maxOf(
            (maxRenderedLength + 1) / 2,
            minOf(maxRenderedLength, 3 * maxRenderedCjk - 2)
        )
        val userBound = if (outputCount > 0) {
            estimateTokens(INJECTED_USER_INSTRUCTION).toLong()
        } else {
            LLM_REFINEMENT_MAX_INPUT_TOKENS.toLong()
        }
        val worst = systemBound + userBound + CHAT_TEMPLATE_OVERHEAD_TOKENS
        return if (worst >= Int.MAX_VALUE) Int.MAX_VALUE else worst.toInt()
    }

    /** Whether a stored user prompt body can ever overflow the
     *  local context: its {@link #worstCaseAssembledPromptTokens}
     *  stays within {@link #MAX_WORST_CASE_PROMPT_TOKENS}. Enforced
     *  when a body is stored ({@code PromptProfiles.write}, backup
     *  import validation) and re-checked on the local path for
     *  bodies stored before the bound existed, so an over-bound body
     *  never reaches prompt assembly. */
    @JvmStatic
    fun promptBodyFitsLocalContext(promptBody: String?): Boolean {
        return worstCaseAssembledPromptTokens(promptBody) <= MAX_WORST_CASE_PROMPT_TOKENS
    }

    /** One piece of a split transcript. {@code separatorBefore} is the
     *  separator that preceded this piece in the original text ("", " "
     *  or "\n"), so concatenating separator + text over all chunks
     *  reproduces the input exactly. */
    class TextChunk(text: String?, separatorBefore: String?) {
        @JvmField
        val text: String = text ?: ""

        @JvmField
        val separatorBefore: String = separatorBefore ?: ""
    }

    /**
     * Splits {@code text} into chunks of at most {@code maxChunkChars}
     * characters, preferring paragraph boundaries, then sentence
     * boundaries, then word boundaries; a single word longer than the
     * budget is hard-split. The input is expected to be whitespace
     * normalized (single spaces, single "\n" between paragraphs), as
     * {@link #preProcess} produces.
     */
    @JvmStatic
    fun splitIntoChunks(text: String?, maxChunkChars: Int): List<TextChunk> {
        val chunks = ArrayList<TextChunk>()
        if (text == null || text.isEmpty()) return chunks
        val budget = Math.max(1, maxChunkChars)
        if (text.length <= budget) {
            chunks.add(TextChunk(text, ""))
            return chunks
        }
        val units = ArrayList<Array<String>>()
        val paragraphs = text.split("\n")
        for (i in paragraphs.indices) {
            if (paragraphs[i].isEmpty()) continue
            addParagraphUnits(units, paragraphs[i], if (i == 0) "" else "\n", budget)
        }
        var current: StringBuilder? = null
        var currentSeparator = ""
        for (unit in units) {
            val cur = current
            if (cur == null) {
                current = StringBuilder(unit[1])
                currentSeparator = unit[0]
                continue
            }
            if (cur.length + unit[0].length + unit[1].length <= budget) {
                cur.append(unit[0]).append(unit[1])
            } else {
                chunks.add(TextChunk(cur.toString(), currentSeparator))
                current = StringBuilder(unit[1])
                currentSeparator = unit[0]
            }
        }
        if (current != null) chunks.add(TextChunk(current.toString(), currentSeparator))
        if (chunks.isNotEmpty()) {
            val first = chunks[0]
            chunks[0] = TextChunk(first.text, "")
        }
        return chunks
    }

    private fun addParagraphUnits(
        units: MutableList<Array<String>>, paragraph: String,
        separatorBefore: String, budget: Int
    ) {
        if (paragraph.length <= budget) {
            units.add(arrayOf(separatorBefore, paragraph))
            return
        }
        val sentences = paragraph.split(Regex("(?<=[.!?…])\\s+"))
        var first = true
        for (sentence in sentences) {
            if (sentence.isEmpty()) continue
            addSentenceUnits(units, sentence, if (first) separatorBefore else " ", budget)
            first = false
        }
    }

    private fun addSentenceUnits(
        units: MutableList<Array<String>>, sentence: String,
        separatorBefore: String, budget: Int
    ) {
        var pendingSeparator = separatorBefore
        val group = StringBuilder()
        for (word in sentence.split(" ")) {
            if (word.isEmpty()) continue
            if (word.length > budget) {
                if (group.length > 0) {
                    units.add(arrayOf(pendingSeparator, group.toString()))
                    group.setLength(0)
                    pendingSeparator = " "
                }
                var k = 0
                while (k < word.length) {
                    val piece = word.substring(k, Math.min(word.length, k + budget))
                    units.add(arrayOf(if (k == 0) pendingSeparator else "", piece))
                    k += budget
                }
                pendingSeparator = " "
                continue
            }
            if (group.length == 0) {
                group.append(word)
            } else if (group.length + 1 + word.length <= budget) {
                group.append(' ').append(word)
            } else {
                units.add(arrayOf(pendingSeparator, group.toString()))
                pendingSeparator = " "
                group.setLength(0)
                group.append(word)
            }
        }
        if (group.length > 0) units.add(arrayOf(pendingSeparator, group.toString()))
    }

    @JvmStatic
    fun postVerify(
        llmOutput: String?,
        pre: PreResult?,
        ctx: DictationContext?,
        isVoiceEditMode: Boolean
    ): VerificationResult {
        val fallback = pre?.deterministicFallbackText ?: ""
        val inv = pre?.invariants
            ?: InvariantSnapshot(
                Collections.emptySet(), Collections.emptyList(),
                Collections.emptySet(), 0, false, false
            )
        val cleanedInput = pre?.cleanedText ?: ""

        if (llmOutput == null) return VerificationResult(fallback, Verdict.FALLBACK_EMPTY)

        var candidate = ReasoningOutput.stripThinkBlocks(llmOutput).trim()
        if (!inv.originallyFenced) candidate = stripOuterCodeFences(candidate).trim()
        candidate = stripConversationalPreamble(candidate).trim()
        if (!inv.originallyQuoted) candidate = stripSpuriousWrappingQuotes(candidate).trim()
        if (candidate.isEmpty()) return VerificationResult(fallback, Verdict.FALLBACK_EMPTY)

        if (hasDegenerateRepetitionLoop(candidate, cleanedInput)) {
            return VerificationResult(fallback, Verdict.FALLBACK_LOOP)
        }

        if (!isVoiceEditMode) {
            val inLen = cleanedInput.length
            if (inLen >= 20) {
                val maxLen = Math.max((inLen * 1.45).toInt() + 24, inLen + 40)
                val minLen = (inLen * 0.45).toInt()
                if (candidate.length > maxLen || candidate.length < minLen) {
                    return VerificationResult(fallback, Verdict.FALLBACK_LENGTH)
                }
            }

            if (inv.numberSkeletons.isNotEmpty()) {
                val outNumbers = extractNumberSkeletons(candidate)
                if (!outNumbers.containsAll(inv.numberSkeletons)) {
                    return VerificationResult(fallback, Verdict.FALLBACK_NUMBERS)
                }
            }

            if (inv.negationCount > 0 && countNegations(candidate) == 0) {
                return VerificationResult(fallback, Verdict.FALLBACK_NEGATION)
            }

            if (inv.urlOrEmailTokens.isNotEmpty()) {
                val lowerOut = candidate.lowercase(Locale.ROOT)
                for (token in inv.urlOrEmailTokens) {
                    if (!lowerOut.contains(token.lowercase(Locale.ROOT))) {
                        return VerificationResult(fallback, Verdict.FALLBACK_URL_EMAIL)
                    }
                }
            }

            if (!preservesSentenceOrder(cleanedInput, candidate)) {
                return VerificationResult(fallback, Verdict.FALLBACK_ORDER)
            }

            candidate = restoreProtectedTokenCasing(candidate, inv.protectedTokens)!!

            candidate = applyCursorContinuationAlignment(
                candidate, cleanedInput, ctx, inv.protectedTokens
            )
        }

        return VerificationResult(candidate, Verdict.ACCEPTED)
    }

    /** Minimum bag-of-words Dice similarity for an output sentence to
     *  count as the same sentence as an input sentence in the order
     *  guard. Low enough that legitimate cleanup (fillers dropped,
     *  punctuation and capitalisation fixed, number words turned into
     *  digits, a dictionary correction) stays well above it; a moved
     *  sentence keeps its words, so it matches at ≈1.0 wherever it
     *  landed — similarity is never what acquits a permutation. */
    const val ORDER_MATCH_MIN_SIMILARITY: Double = 0.5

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
    @JvmStatic
    fun preservesSentenceOrder(input: String?, output: String?): Boolean {
        val inSentences = splitSentences(input)
        val outSentences = splitSentences(output)
        if (inSentences.size < 2 || outSentences.size < 2) return true

        val inBags = ArrayList<Map<String, Int>>(inSentences.size)
        for (sentence in inSentences) inBags.add(wordBag(sentence))
        val outBags = ArrayList<Map<String, Int>>(outSentences.size)
        for (sentence in outSentences) outBags.add(wordBag(sentence))

        val consumed = BooleanArray(outSentences.size)
        var searchFrom = 0
        for (i in inSentences.indices) {
            var bestPos = -1
            var bestSim = 0.0
            for (j in searchFrom until outSentences.size) {
                val sim = bagSimilarity(inBags[i], outBags[j])
                if (sim > bestSim) {
                    bestSim = sim
                    bestPos = j
                }
            }
            if (bestPos >= 0 && bestSim >= ORDER_MATCH_MIN_SIMILARITY) {
                if (!consumed[bestPos]) {
                    consumed[bestPos] = true
                    searchFrom = bestPos + 1
                }
                // A match against an already-consumed output sentence is
                // a merge of this input sentence into that one: allowed,
                // and the frontier does not move.
                continue
            }
            for (j in 0 until searchFrom) {
                if (!consumed[j] &&
                    bagSimilarity(inBags[i], outBags[j]) >= ORDER_MATCH_MIN_SIMILARITY
                ) {
                    return false
                }
            }
        }
        return true
    }

    /** Sentences of a whitespace-normalized text: paragraphs first, then
     *  the same sentence boundary {@link #splitIntoChunks} prefers. */
    private fun splitSentences(text: String?): List<String> {
        val sentences = ArrayList<String>()
        if (text == null || text.isEmpty()) return sentences
        for (paragraph in text.split("\n")) {
            for (sentence in paragraph.split(Regex("(?<=[.!?…])\\s+"))) {
                val trimmed = sentence.trim()
                if (trimmed.isNotEmpty()) sentences.add(trimmed)
            }
        }
        return sentences
    }

    /** Multiset of a sentence's words, lowercased and stripped of
     *  diacritics: the ASR side often lacks the accents the refinement
     *  restores (and vice versa), and case is exactly what cleanup is
     *  allowed to change — neither may count as a different word. */
    private fun wordBag(sentence: String): Map<String, Int> {
        val bag = HashMap<String, Int>()
        val m = WORD_TOKEN_PATTERN.matcher(sentence)
        while (m.find()) {
            val word = Pattern.compile("\\p{M}+").matcher(
                Normalizer.normalize(
                    m.group().lowercase(Locale.ROOT), Normalizer.Form.NFD
                )
            ).replaceAll("")
            if (word.isNotEmpty()) bag.merge(word, 1, Integer::sum)
        }
        return bag
    }

    /** Dice coefficient over two word multisets: 1.0 for identical bags,
     *  0.0 for disjoint ones. */
    private fun bagSimilarity(a: Map<String, Int>, b: Map<String, Int>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var sizeA = 0
        for (count in a.values) sizeA += count
        var sizeB = 0
        for (count in b.values) sizeB += count
        var intersection = 0
        for (entry in a.entries) {
            val other = b[entry.key]
            if (other != null) intersection += Math.min(entry.value, other)
        }
        return (2.0 * intersection) / (sizeA + sizeB)
    }

    @JvmStatic
    fun normalizeWhitespace(input: String?): String {
        if (input == null || input.isEmpty()) return ""
        val unified = input.replace("\r\n", "\n").replace('\r', '\n')
        val lines = unified.split("\n")
        val out = StringBuilder(unified.length)
        var consecutiveBlanks = 0
        for (i in lines.indices) {
            val line = Pattern.compile("[ \\t\u00A0]+").matcher(lines[i])
                .replaceAll(" ").trim()
            if (line.isEmpty()) {
                if (out.length > 0 && consecutiveBlanks == 0) {
                    out.append('\n')
                    consecutiveBlanks++
                }
            } else {
                if (out.length > 0) out.append('\n')
                out.append(line)
                consecutiveBlanks = 0
            }
        }
        return out.toString().trim()
    }

    @JvmStatic
    fun collapseAdjacentStutters(input: String?): String {
        if (input == null || input.isEmpty()) return ""
        return STUTTER_PATTERN.matcher(input).replaceAll("$1")
    }

    @JvmStatic
    fun extractNumberSkeletons(text: String?): Set<String> {
        if (text == null || text.isEmpty()) return Collections.emptySet()
        val skeletons = LinkedHashSet<String>()
        val matcher = NUMBER_TOKEN_PATTERN.matcher(text)
        while (matcher.find()) {
            val digits = Pattern.compile("[^0-9]").matcher(matcher.group()).replaceAll("")
            if (digits.isNotEmpty()) skeletons.add(digits)
        }
        return skeletons
    }

    @JvmStatic
    fun extractUrlsAndEmails(text: String?): Set<String> {
        if (text == null || text.isEmpty()) return Collections.emptySet()
        val tokens = LinkedHashSet<String>()
        val urlMatcher = URL_PATTERN.matcher(text)
        while (urlMatcher.find()) {
            val cleaned = trimTrailingUrlPunctuation(urlMatcher.group())
            if (cleaned.isNotEmpty()) tokens.add(cleaned)
        }
        val emailMatcher = EMAIL_PATTERN.matcher(text)
        while (emailMatcher.find()) tokens.add(emailMatcher.group())
        return tokens
    }

    private fun trimTrailingUrlPunctuation(raw: String): String {
        var end = raw.length
        while (end > 0 && ".,;:!?)]}".indexOf(raw[end - 1]) >= 0) end--
        return raw.substring(0, end)
    }

    @JvmStatic
    fun extractProtectedTokens(text: String?, urlOrEmailTokens: Set<String>): List<String> {
        if (text == null || text.isEmpty()) return Collections.emptyList()
        val result = LinkedHashSet(urlOrEmailTokens)
        val parts = text.split(Regex("\\s+"))
        for (rawPart in parts) {
            val token = stripOuterTokenPunctuation(rawPart)
            if (token.length < 2) continue
            if (isProtectedTechnicalToken(token)) result.add(token)
        }
        return ArrayList(result)
    }

    private fun stripOuterTokenPunctuation(raw: String): String {
        var start = 0
        var end = raw.length
        while (start < end) {
            val c = raw[start]

            if (c == '-' && start + 1 < end && raw[start + 1] == '-') break
            if (c == '/' && start + 1 < end && Character.isLetterOrDigit(raw[start + 1])) break
            if (isOuterPunctuation(c)) {
                start++
            } else {
                break
            }
        }
        while (end > start && isOuterPunctuation(raw[end - 1])) end--
        return raw.substring(start, end)
    }

    private fun isOuterPunctuation(c: Char): Boolean {
        return ".,;:!?()[]{}\"'«»`".indexOf(c) >= 0
    }

    private fun isProtectedTechnicalToken(token: String): Boolean {
        return CLI_FLAG_PATTERN.matcher(token).matches() ||
            VERSION_TAG_PATTERN.matcher(token).matches() ||
            (token.contains("_") && containsLetter(token)) ||
            ((token.contains("/") || token.contains("\\")) && containsLetter(token)) ||
            (KEBAB_CASE_PATTERN.matcher(token).matches() && containsLetter(token)) ||
            isCamelOrPascalCase(token) ||
            isAllCapsAcronym(token)
    }

    private fun containsLetter(s: String): Boolean {
        for (i in s.indices) if (Character.isLetter(s[i])) return true
        return false
    }

    private fun isCamelOrPascalCase(token: String): Boolean {
        var hasLower = false
        var hasInternalUpper = false
        for (i in token.indices) {
            val c = token[i]
            if (Character.isLowerCase(c)) {
                hasLower = true
            } else if (Character.isUpperCase(c) && i > 0) {
                hasInternalUpper = true
            }
        }
        return hasLower && hasInternalUpper
    }

    private fun isAllCapsAcronym(token: String): Boolean {
        if (token.length < 2) return false
        var letters = 0
        for (i in token.indices) {
            val c = token[i]
            if (Character.isLetter(c)) {
                if (!Character.isUpperCase(c)) return false
                letters++
            } else if (!Character.isDigit(c)) {
                return false
            }
        }
        return letters >= 2
    }

    @JvmStatic
    fun countNegations(text: String?): Int {
        if (text == null || text.isEmpty()) return 0
        var count = 0
        val matcher = NEGATION_PATTERN.matcher(text)
        while (matcher.find()) count++
        return count
    }

    private fun isWrappedInQuotes(trimmed: String): Boolean {
        if (trimmed.length < 2) return false
        val first = trimmed[0]
        val last = trimmed[trimmed.length - 1]
        return (first == '"' && last == '"') || (first == '\'' && last == '\'') ||
            (first == '«' && last == '»')
    }

    private fun capTail(text: String?, maxChars: Int): String {
        if (text == null) return ""
        return if (text.length <= maxChars) text else text.substring(text.length - maxChars)
    }

    private fun stripOuterCodeFences(trimmed: String): String {
        if (!trimmed.startsWith("```") || !trimmed.endsWith("```") || trimmed.length < 6) {
            return trimmed
        }
        val inner = trimmed.substring(3, trimmed.length - 3)
        val newlineIdx = inner.indexOf('\n')
        if (newlineIdx >= 0) {
            val langLine = inner.substring(0, newlineIdx).trim()
            if (!langLine.contains(" ")) return inner.substring(newlineIdx + 1)
        }
        return inner
    }

    private fun stripConversationalPreamble(text: String): String {
        var current = text
        for (i in 0 until 2) {
            val m = PREAMBLE_PATTERN.matcher(current)
            if (m.find() && m.start() == 0) {
                current = current.substring(m.end())
            } else {
                break
            }
        }
        return current
    }

    private fun stripSpuriousWrappingQuotes(trimmed: String): String {
        if (trimmed.length < 2) return trimmed
        val first = trimmed[0]
        val last = trimmed[trimmed.length - 1]
        val inner = trimmed.substring(1, trimmed.length - 1)
        if (first == '"' && last == '"' && !inner.contains('"')) return inner
        if (first == '«' && last == '»' && !inner.contains('«') && !inner.contains('»')) return inner
        return trimmed
    }

    @JvmStatic
    fun hasDegenerateRepetitionLoop(candidate: String?, input: String?): Boolean {
        val outWords = extractLowerWords(candidate)
        if (outWords.size < 9) return false
        val inWords = extractLowerWords(input)
        val maxN = Math.min(8, outWords.size / 3)
        for (n in 3..maxN) {
            for (start in 0..outWords.size - 3 * n) {
                if (!matchesConsecutive(outWords, start, n, 3)) continue
                if (!containsConsecutiveRepeat(inWords, outWords, start, n, 3)) return true
            }
        }
        return false
    }

    private fun extractLowerWords(text: String?): List<String> {
        if (text == null || text.isEmpty()) return Collections.emptyList()
        val words = ArrayList<String>()
        val m = WORD_TOKEN_PATTERN.matcher(text)
        while (m.find()) words.add(m.group().lowercase(Locale.ROOT))
        return words
    }

    private fun matchesConsecutive(
        words: List<String>, start: Int, n: Int, repeats: Int
    ): Boolean {
        for (r in 1 until repeats) {
            for (i in 0 until n) {
                if (words[start + i] != words[start + r * n + i]) return false
            }
        }
        return true
    }

    private fun containsConsecutiveRepeat(
        haystack: List<String>,
        needleSource: List<String>,
        needleStart: Int,
        n: Int,
        repeats: Int
    ): Boolean {
        if (haystack.size < n * repeats) return false
        for (start in 0..haystack.size - n * repeats) {
            var match = true
            for (r in 0 until repeats) {
                if (!match) break
                val offset = start + r * n
                for (i in 0 until n) {
                    if (haystack[offset + i] != needleSource[needleStart + i]) {
                        match = false
                        break
                    }
                }
            }
            if (match) return true
        }
        return false
    }

    @JvmStatic
    fun restoreProtectedTokenCasing(
        candidate: String?, protectedTokens: List<String?>?
    ): String? {
        if (candidate == null || candidate.isEmpty() ||
            protectedTokens == null || protectedTokens.isEmpty()
        ) {
            return candidate
        }
        var current: String = candidate
        for (token in protectedTokens) {
            val tok = token ?: continue
            if (tok.length < 2) continue
            val p = Pattern.compile(
                "(?iu)(?<![\\p{L}\\p{N}_])" + Pattern.quote(tok) + "(?![\\p{L}\\p{N}_])"
            )
            val m = p.matcher(current)
            if (m.find()) current = m.replaceAll(Matcher.quoteReplacement(tok))
        }
        return current
    }

    @JvmStatic
    fun applyCursorContinuationAlignment(
        text: String?,
        rawCleaned: String?,
        ctx: DictationContext?,
        protectedTokens: List<String>?
    ): String {
        if (text == null || text.isEmpty() || ctx == null) return text ?: ""
        val before = ctx.textBeforeCursor
        if (before == null || before.isEmpty()) return text

        if (before.endsWith("\n") || before.endsWith("\r")) return text
        val trimmedBefore = before.trim()
        if (trimmedBefore.isEmpty()) return text
        val lastBefore = trimmedBefore[trimmedBefore.length - 1]
        if (isSentenceBoundaryChar(lastBefore)) return text

        val firstChar = text[0]
        if (!Character.isUpperCase(firstChar)) return text

        val firstWord = extractLeadingWord(text)
        if (firstWord.isEmpty()) return text

        if (firstWord == "I" || firstWord.startsWith("I'") || firstWord.startsWith("I’")) {
            return text
        }

        if (isAllCapsAcronym(firstWord) || isCamelOrPascalCase(firstWord)) return text
        if (protectedTokens != null) {
            for (prot in protectedTokens) {
                if (prot.equals(firstWord, ignoreCase = true)) return text
            }
        }

        val rawFirstWord = extractLeadingWord(rawCleaned ?: "")
        if (isAllCapsAcronym(rawFirstWord)) return text

        return Character.toLowerCase(firstChar) + text.substring(1)
    }

    private fun isSentenceBoundaryChar(c: Char): Boolean {
        return ".!?:;\n¿¡-•".indexOf(c) >= 0
    }

    private fun extractLeadingWord(text: String): String {
        var end = 0
        while (end < text.length) {
            val c = text[end]
            if (!Character.isLetterOrDigit(c) && c != '\'' && c != '’' && c != '_' && c != '-') break
            end++
        }
        return text.substring(0, end)
    }
}
