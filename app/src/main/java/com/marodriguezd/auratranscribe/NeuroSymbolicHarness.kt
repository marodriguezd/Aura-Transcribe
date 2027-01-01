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

    /** The label both local prompt branches deliver the cursor tail
     *  under: the compact route has always appended it, and the
     *  template branch appends the same line when the body carries
     *  no ${text_before} slot of its own (E1, 2026-12-28). */
    private const val TEXT_BEFORE_LABEL: String = "\nText before cursor: "

    const val COMPACT_LOCAL_SYSTEM_PROMPT: String =
        "Clean the dictated transcript: fix punctuation, capitalization, grammar, " +
            "filler words, and spoken self-corrections. Turn quantities expressed " +
            "in words into digits when they are unambiguous. Keep the exact " +
            "language, meaning, negations, numbers already written as digits, " +
            "URLs, emails, and technical identifiers unchanged, and never replace " +
            "a word with a different word. Output ONLY the " +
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
        FALLBACK_ORDER,
        FALLBACK_DIRECTIVE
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

    /** The directive's bare identifier, the surface the postVerify
     *  leak check matches: a generation echoing the directive can
     *  surface it spaced ("/ no_think", the form measured on device),
     *  so the check keys on the identifier itself, with or without
     *  its slash. Derived from [NO_THINK_DIRECTIVE] so the two never
     *  drift. */
    private val NO_THINK_TOKEN: String = NO_THINK_DIRECTIVE.removePrefix("/")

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
                compactBase + TEXT_BEFORE_LABEL + cappedBefore
            }
            return LocalPrompt(withNoThinkDirective(system), safePrepared)
        }

        val injected = resolvedPrompt != null && resolvedPrompt.contains("\${output}")
        val renderedSystem = PromptTemplate.render(
            resolvedPrompt, safePrepared, localCtx
        )
        var cleanSystem = renderedSystem?.trim() ?: ""
        // E1: the cursor tail must reach the model on this branch
        // too. A body with its own ${text_before} slot already
        // carries the tail where its author placed it; a body
        // without one — every shipped preset today — would silently
        // drop it, so the compact route's tail line is appended to
        // the rendered system: same label, same capped tail, no
        // shipped body and no template-engine behaviour touched. The
        // slot check reads the source body, never the rendered text:
        // rendering substitutes a known slot away, so the rendered
        // system can no longer show whether the slot was there, and
        // checking it would deliver the tail twice to slotted
        // bodies. The tail is reading context only — verification
        // never sees it; every text is still verified against its
        // own preProcess, its own invariants.
        if (cleanSystem.isNotEmpty() && cappedBefore.isNotEmpty() &&
            (resolvedPrompt == null ||
                !resolvedPrompt.contains("\${text_before}"))
        ) {
            cleanSystem += TEXT_BEFORE_LABEL + cappedBefore
        }
        val userPrompt = if (injected) {
            INJECTED_USER_INSTRUCTION
        } else {
            safePrepared
        }
        return LocalPrompt(withNoThinkDirective(cleanSystem), userPrompt)
    }

    // Local context budgeting: token estimation and fit.
    //
    // The native engine refuses a prompt that comes within
    // ENGINE_CONTEXT_HEADROOM_TOKENS of the loaded context size, and the
    // JNI layer maps that refusal to null, which postVerify then reports
    // as an empty answer: without budgeting, a long dictation silently
    // loses its LLM refinement. These helpers let the caller raise the
    // effective context (up to the bridge ceiling); the dictation is
    // budget-capped and every storable prompt body is bound-capped
    // (see worstCaseAssembledPromptTokens), so the assembled prompt
    // always fits and no split path exists.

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
     *  is ≈2,048 characters, roughly two minutes of dictation. Below
     *  the threshold the order guard in {@link #postVerify} is the
     *  protection instead. */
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
     *  conservative alphabetic divisor otherwise. */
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
        val configured = LocalLlmRouter.clampContextSize(configuredContextSize)
        val needed = promptTokens + maxTokens + ENGINE_CONTEXT_HEADROOM_TOKENS
        if (needed <= configured) return configured
        val stepped = ((needed + 255) / 256) * 256
        return LocalLlmRouter.clampContextSize(Math.max(configured, stepped))
    }

    /** Largest assembled-prompt estimate that still fits the bridge
     *  context with the worst-case generation budget reserved:
     *  {@code LocalLlmRouter.MAX_CONTEXT_SIZE} (4,096) −
     *  {@link DeviceMemoryPolicy#MAX_ADAPTIVE_TOKENS} (512) −
     *  {@link #ENGINE_CONTEXT_HEADROOM_TOKENS} (8) = 3,576. A stored
     *  prompt body whose {@link #worstCaseAssembledPromptTokens} stays
     *  within this bound fits the context at the ceiling by
     *  construction, so {@link #promptFitsContext} always holds for it
     *  and the local stage never has to split a dictation. */
    const val MAX_WORST_CASE_PROMPT_TOKENS: Int =
        LocalLlmRouter.MAX_CONTEXT_SIZE - DeviceMemoryPolicy.MAX_ADAPTIVE_TOKENS -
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

        // The prompt's own control directive is never deliverable
        // text. buildLocalPrompt ends every local system prompt with
        // the directive — on the segmented route it lands right after
        // the previous window's tail, carried as reading context —
        // and a generation can open by echoing that tail: the context
        // sentence with its full stop softened to a comma, then the
        // directive itself, then the window's own refined text
        // (measured on device, 2027-01-01: the directive delivered at
        // the segmented seams of the Unamuno poem and of a long
        // segmented dictation). Every other guard is blind to that
        // shape: the segment-echo gate needs an unpunctuated
        // candidate, the order guard needs two input sentences, the
        // length band admits a sentence-sized echo, and the negation
        // pattern's underscore lookarounds never see the "no" inside
        // the token. Unlike an echo — the input's own words, a
        // quality call the stage makes outside this verifier — the
        // directive is prompt machinery the refinement INTRODUCES,
        // so the ban sits here, with the other introduction
        // invariants (dropped negations, corrupted numbers). A
        // dictation that itself carries the token keeps it: the
        // check is introduction, not presence. In voice-edit mode
        // the selected text is source material too.
        if (candidate.contains(NO_THINK_TOKEN)
                && !cleanedInput.contains(NO_THINK_TOKEN)
                && ctx?.selectedText?.contains(NO_THINK_TOKEN) != true) {
            return VerificationResult(fallback, Verdict.FALLBACK_DIRECTIVE)
        }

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

    /** Widest window the segmented echo retry asks the local model to
     *  refine at once: the scale of the short dictations that refine
     *  reliably (the ~110–160 character range), and the widest input
     *  [isUnpunctuatedEcho] can act on — a text no wider than one
     *  window cannot be segmented, so a retry would only repeat the
     *  same generation at the same scale. */
    const val ECHO_RETRY_SEGMENT_MAX_CHARS: Int = 160

    /** Sentence punctuation in the shipped languages' scripts:
     *  closing marks and commas, Latin and CJK forms. A text carrying
     *  any of these is already structured; colons and semicolons do
     *  not count (a clock time's colon is not sentence structure). */
    private const val SENTENCE_PUNCTUATION: String = ".!?…,、。！？，"

    /** Sentence-closing marks for the divider's boundary preference
     *  and the seam stitch: the closing subset of
     *  [SENTENCE_PUNCTUATION] — its commas are clause marks, not
     *  closes. */
    private const val SENTENCE_CLOSE_PUNCTUATION: String = ".!?…。！？"

    /** Clause marks for the divider's boundary preference: a weaker
     *  boundary than a sentence close, still a better cut than the
     *  bare word count. The em dash is the marked pause. */
    private const val CLAUSE_PUNCTUATION: String = ",;:，、—"

    /** Characters that can trail a punctuation mark without hiding
     *  it (closing quotes and brackets), skipped when a word's
     *  boundary strength or a delivered piece's closing mark is
     *  read. */
    private const val TRAILING_CLOSERS: String = "\"'»)]”’」"

    /**
     * The unpunctuated-echo detector: a quality gate of the local
     * stage, deliberately OUTSIDE [postVerify] — an echo is faithful
     * by definition, so the verifier accepts it, and the verifier's
     * semantics stay untouched. Fires only when all of these hold:
     *
     * 1. the candidate's word sequence is identical to the input's
     *    (the harness's word tokens, lowercased but with diacritics
     *    intact: a capitalisation-only copy still counts as the same
     *    words, while a candidate that restores accents or swaps a
     *    word has different words and is not an echo by this measure);
     * 2. the input is long enough to segment (wider than
     *    [ECHO_RETRY_SEGMENT_MAX_CHARS]) and carries no sentence
     *    punctuation at all — zero closing marks and zero commas, the
     *    calibration the clip1 battery pins: at 335 characters the
     *    measured echo had none, while any structured input (even one
     *    comma the deterministic stage placed) makes an identical-word
     *    answer plausibly the correct faithful output, so the
     *    detector stays silent rather than downgrade a good
     *    refinement to the deterministic text;
     * 3. the candidate adds no sentence punctuation either.
     *
     * An already-punctuated input never fires: there the echo IS the
     * correct answer. Voice-edit mode never reaches the detector —
     * the local stage does not call it there.
     */
    @JvmStatic
    fun isUnpunctuatedEcho(input: String?, candidate: String?): Boolean {
        if (input == null || candidate == null) return false
        if (input.length <= ECHO_RETRY_SEGMENT_MAX_CHARS) return false
        if (containsSentencePunctuation(input)) return false
        if (containsSentencePunctuation(candidate)) return false
        val inputWords = extractLowerWords(input)
        if (inputWords.isEmpty()) return false
        return inputWords == extractLowerWords(candidate)
    }

    /**
     * The per-window form of the echo gate, for the segmented
     * refinement route: the detector's three conditions WITHOUT its
     * length floor. A refinement window is at most
     * [ECHO_RETRY_SEGMENT_MAX_CHARS] wide, so the whole-text detector
     * can never fire on one — a window that comes back as an
     * unpunctuated copy of itself is structurally invisible to it
     * (measured on device, 2026-12-27: a retry window returning
     * exactly its input's size, taken as refined). This gate is what
     * the segmented route consults per window, with the detector's
     * own calibration: an already-punctuated window never fires (there
     * the identical answer is plausibly the faithful one), and a
     * candidate that adds sentence punctuation never fires (that IS
     * the refinement). Like the detector it is a quality gate outside
     * [postVerify]: the verifier accepts an echo because an echo is
     * faithful; this gate only decides that the window's refinement
     * did not happen, so the window contributes its deterministic
     * text instead.
     */
    @JvmStatic
    fun isUnpunctuatedSegmentEcho(segmentInput: String?, candidate: String?): Boolean {
        if (segmentInput == null || candidate == null) return false
        if (containsSentencePunctuation(segmentInput)) return false
        if (containsSentencePunctuation(candidate)) return false
        val inputWords = extractLowerWords(segmentInput)
        if (inputWords.isEmpty()) return false
        return inputWords == extractLowerWords(candidate)
    }

    /** Shortest closing run of the previous segment whose re-emission
     *  at a candidate's head [isReadingContextEcho] calls an echo of
     *  the reading context. Calibrated on the measured shapes
     *  (device, 2027-01-01): the partial intra-sentence echo ran five
     *  words («coche teníamos las piernas cansadas», behind one
     *  regenerated lead word); shorter overlaps — a conjunction and a
     *  noun, a stock closing phrase — are the ordinary texture of a
     *  seam and stay below the gate. */
    const val READING_CONTEXT_ECHO_MIN_WORDS: Int = 5

    /**
     * The reading-context echo gate, sibling of
     * [isUnpunctuatedSegmentEcho]: whether a segmented candidate
     * opens by re-emitting the closing words of the previous segment
     * — the text the route itself handed the prompt as reading
     * context — instead of its own window's text. Measured on device
     * (2027-01-01, draft 1.5.0, D2): the segmented file route
     * delivered whole sentences twice at the seams, the echoed close
     * softened to a comma ahead of the window's own refined text,
     * and once a five-word tail fragment behind a regenerated lead
     * word («Al llegar al coche teníamos las piernas cansadas, El
     * coche teníamos las piernas cansadas y esa hambre buena de las
     * excursiones…»). The directive-carrying form of the same
     * generation floors in [postVerify] (FALLBACK_DIRECTIVE, Pieza
     * A); the token-free punctuated form is invisible to every
     * standing guard — the segment echo gate needs an unpunctuated
     * candidate, the order guard tolerates an extra head sentence,
     * the length band admits a sentence-sized echo — and per-window
     * verification never sees the context, by design: the verdict
     * judges a window against its own text alone. Like its sibling
     * this is a quality gate OUTSIDE [postVerify], consulted by the
     * routes with the previous segment's deterministic text — the
     * exact string the route put in the prompt: it does not pass or
     * floor the window on the neighbour's invariants; it decides the
     * window's refinement did not happen, so the window contributes
     * its deterministic text and no word of the dictation is lost or
     * repeated. Rejection, not trimming, for Pieza A's reason: a
     * trimmed echo would launder the duplication into a silent
     * delivery, and the floor is always available and always
     * faithful.
     *
     * The match is on folded words ([extractFoldedWords]: the
     * harness's lowercased tokens with diacritics stripped — the
     * comparison basis of [preservesSentenceOrder]'s bags, because
     * the ASR side often lacks the accents the refinement restores):
     * the candidate must open — at its first word, or behind a
     * single regenerated lead word, as the measured partial echo
     * does — with a run of at least [READING_CONTEXT_ECHO_MIN_WORDS]
     * words equal to the previous segment's CLOSING run of the same
     * length. One exclusion keeps the gate faithful: when the
     * window's own input opens with those same words, the dictation
     * itself repeats across the seam and the candidate's head is its
     * own text, not an echo — a genuine repetition is delivered,
     * never floored.
     */
    @JvmStatic
    fun isReadingContextEcho(
        previousSegmentText: String?,
        segmentInput: String?,
        candidate: String?
    ): Boolean {
        if (previousSegmentText == null || candidate == null) return false
        val previousWords = extractFoldedWords(previousSegmentText)
        if (previousWords.size < READING_CONTEXT_ECHO_MIN_WORDS) return false
        val candidateWords = extractFoldedWords(candidate)
        if (candidateWords.size < READING_CONTEXT_ECHO_MIN_WORDS) return false
        val inputWords = extractFoldedWords(segmentInput)
        for (offset in 0..1) {
            var run = Math.min(
                candidateWords.size - offset, previousWords.size
            )
            while (run >= READING_CONTEXT_ECHO_MIN_WORDS) {
                if (matchesClosingRun(candidateWords, offset, previousWords, run)
                    && !opensWithSameWords(candidateWords, inputWords, offset + run)
                ) {
                    return true
                }
                run--
            }
        }
        return false
    }

    /** Whether [candidateWords], read from [offset], reproduces the
     *  closing [run] words of [previousWords] exactly. */
    private fun matchesClosingRun(
        candidateWords: List<String>,
        offset: Int,
        previousWords: List<String>,
        run: Int
    ): Boolean {
        val previousStart = previousWords.size - run
        for (k in 0 until run) {
            if (candidateWords[offset + k] != previousWords[previousStart + k]) {
                return false
            }
        }
        return true
    }

    /** Whether the first [count] words of [candidateWords] and
     *  [inputWords] are the same words — the candidate's head is its
     *  own window's head. */
    private fun opensWithSameWords(
        candidateWords: List<String>,
        inputWords: List<String>,
        count: Int
    ): Boolean {
        if (inputWords.size < count || candidateWords.size < count) return false
        for (k in 0 until count) {
            if (candidateWords[k] != inputWords[k]) return false
        }
        return true
    }

    /** The harness's word tokens ([extractLowerWords]) with
     *  diacritics stripped, the folded comparison basis of
     *  [isReadingContextEcho]: the previous segment's text is the
     *  deterministic side, which may lack an accent the model's echo
     *  restores (or carry one the echo drops), and neither may count
     *  as a different word — the same ruling [wordBag] states for the
     *  order guard. */
    private fun extractFoldedWords(text: String?): List<String> {
        val words = extractLowerWords(text)
        if (words.isEmpty()) return words
        val marks = Pattern.compile("\\p{M}+")
        val folded = ArrayList<String>(words.size)
        for (word in words) {
            folded.add(
                marks.matcher(
                    Normalizer.normalize(word, Normalizer.Form.NFD)
                ).replaceAll("")
            )
        }
        return folded
    }

    private fun containsSentencePunctuation(text: String): Boolean {
        for (c in text) {
            if (SENTENCE_PUNCTUATION.indexOf(c) >= 0) return true
        }
        return false
    }

    /**
     * The shared segment divider — the echo retry's windows and the
     * segmented route's starting point: [text] cut at word
     * boundaries into segments of at most
     * [ECHO_RETRY_SEGMENT_MAX_CHARS] characters, words joined by
     * single spaces. Within a window the cut prefers a natural
     * boundary over the bare word count, in this order: the last
     * sentence end (see [SENTENCE_CLOSE_PUNCTUATION]) that still
     * leaves a segment of at least half the window; failing that,
     * the last clause mark ([CLAUSE_PUNCTUATION]) that does; failing
     * that, the word cut the count alone gives. A text with no
     * qualifying boundary — the unpunctuated verse of the clip1
     * battery — segments exactly as the count alone has always cut
     * it. A single word wider than the window forms its own segment
     * (it cannot be cut). Joining the segments with single spaces
     * reproduces a whitespace-normalised text exactly: the cuts move
     * where the word stream is divided, never what it says.
     */
    @JvmStatic
    fun splitIntoRetrySegments(text: String?): List<String> {
        if (text == null || text.isEmpty()) return Collections.emptyList()
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return Collections.emptyList()
        val segments = ArrayList<String>()
        var start = 0
        while (start < words.size) {
            // The greedy word fill, as the divider has always cut:
            // whole words up to the window; a word wider than the
            // window is consumed alone, over the limit, because it
            // cannot be cut at a word boundary.
            var end = start
            var length = 0
            while (end < words.size) {
                val wordLength = words[end].length + if (end > start) 1 else 0
                if (end > start &&
                    length + wordLength > ECHO_RETRY_SEGMENT_MAX_CHARS
                ) {
                    break
                }
                length += wordLength
                end++
                if (length > ECHO_RETRY_SEGMENT_MAX_CHARS) break
            }
            var cut = end
            if (end < words.size) {
                // Not the last window: roll the cut back to the
                // window's best natural boundary, when it has one.
                val boundary = boundaryCut(words, start, end)
                if (boundary > start) cut = boundary
            }
            segments.add(words.subList(start, cut).joinToString(" "))
            start = cut
        }
        return segments
    }

    /** Where a filled window [start, end) should actually be cut:
     *  one past the last word carrying a sentence end whose prefix —
     *  the segment that cut would leave — is at least half the
     *  window; one past the last word carrying a clause mark with
     *  the same property when no sentence end qualifies; or [end]
     *  itself (the bare word cut) when neither does. */
    private fun boundaryCut(words: List<String>, start: Int, end: Int): Int {
        val halfWindow = ECHO_RETRY_SEGMENT_MAX_CHARS / 2
        var prefix = 0
        var lastSentenceEnd = -1
        var lastClause = -1
        for (k in start until end) {
            prefix += words[k].length + if (k > start) 1 else 0
            if (prefix < halfWindow) continue
            when (wordBoundaryStrength(words[k])) {
                2 -> lastSentenceEnd = k
                1 -> lastClause = k
            }
        }
        return when {
            lastSentenceEnd >= 0 -> lastSentenceEnd + 1
            lastClause >= 0 -> lastClause + 1
            else -> end
        }
    }

    /** A word's boundary strength: 2 when its last meaningful
     *  character is a sentence close, 1 when it is a clause mark, 0
     *  otherwise. Trailing closing quotes and brackets are skipped:
     *  they trail the mark, they do not hide it. */
    private fun wordBoundaryStrength(word: String): Int {
        var end = word.length
        while (end > 0 && TRAILING_CLOSERS.indexOf(word[end - 1]) >= 0) end--
        if (end == 0) return 0
        val last = word[end - 1]
        return when {
            SENTENCE_CLOSE_PUNCTUATION.indexOf(last) >= 0 -> 2
            CLAUSE_PUNCTUATION.indexOf(last) >= 0 -> 1
            else -> 0
        }
    }

    /**
     * The segmented refinement route's windows: [splitIntoRetrySegments]
     * as the initial divider, plus the one bounded addition that route
     * needs. A spaceless span wider than the window — a CJK dictation
     * has no word boundaries to cut at, so the word divider returns it
     * whole — is cut by characters at the window limit, preferring a
     * cut right after a clause punctuation mark
     * ([SENTENCE_PUNCTUATION], the detector's set) when one falls in
     * the window's last third. Without the cut, an over-budget CJK
     * dictation would form a single window the size of the whole text
     * and the segmented route could not run on it at all: the
     * always-refine rule would fail in one of the six shipped
     * languages.
     *
     * The retry keeps the word-only divider on purpose: its battery
     * pins the oversized-single-word behaviour (one word, one
     * segment), and a sub-budget text never needs this cut.
     */
    @JvmStatic
    fun splitIntoRefinementSegments(text: String?): List<String> {
        val segments = ArrayList<String>()
        for (segment in splitIntoRetrySegments(text)) {
            if (segment.length <= ECHO_RETRY_SEGMENT_MAX_CHARS) {
                segments.add(segment)
            } else {
                // By construction of the word divider, an over-window
                // segment is a single spaceless word.
                segments.addAll(cutSpacelessSpan(segment))
            }
        }
        return segments
    }

    /** Cuts one spaceless span into window-sized pieces by characters:
     *  each cut lands at the window limit, or right after the last
     *  clause punctuation mark in the window's last third when one is
     *  there, so a cut prefers a clause boundary over mid-character
     *  flow. The pieces tile the span exactly. */
    private fun cutSpacelessSpan(span: String): List<String> {
        val pieces = ArrayList<String>()
        var rest = span
        while (rest.length > ECHO_RETRY_SEGMENT_MAX_CHARS) {
            val windowEnd = ECHO_RETRY_SEGMENT_MAX_CHARS
            var cut = windowEnd
            var i = windowEnd - 1
            val lastThirdStart = windowEnd - ECHO_RETRY_SEGMENT_MAX_CHARS / 3
            while (i >= lastThirdStart) {
                if (SENTENCE_PUNCTUATION.indexOf(rest[i]) >= 0) {
                    cut = i + 1
                    break
                }
                i--
            }
            pieces.add(rest.substring(0, cut))
            rest = rest.substring(cut)
        }
        if (rest.isNotEmpty()) pieces.add(rest)
        return pieces
    }

    /**
     * The segmented join: [pieces] — each window's delivered text,
     * refined or floored — joined with single spaces, with the one
     * symbolic seam rule the deterministic layer owns. When the
     * previous piece, as delivered, ends with a sentence-closing
     * sign ([SENTENCE_CLOSE_PUNCTUATION], past any trailing closing
     * quotes or brackets) and the next piece begins with a lowercase
     * letter, that initial is capitalised — unless the word it
     * opens is a protected token, an all-caps acronym, a CamelCase
     * or PascalCase brand, or the pronoun «I» in any of its written
     * forms: the same guards [applyCursorContinuationAlignment]
     * applies in mirror image. Capitalisation is formatting, not a
     * lexical substitution (the pipeline contract), so the stitch
     * is legal over floored and refined pieces alike.
     *
     * The rule is the measured failure of the 27 Dec device pass:
     * clip2 delivered «…pobres. cantos míos…» — a close, then a
     * lowercase initial across the seam. The pass adds and removes
     * no punctuation, ever: where the previous piece carries no
     * delivered close — the Muy casual style, which writes without
     * closes — the rule simply never fires.
     */
    @JvmStatic
    fun joinRefinedSegments(pieces: List<String>): String {
        val delivered = pieces.filter { it.isNotEmpty() }
        if (delivered.isEmpty()) return ""
        val joined = StringBuilder(delivered[0])
        for (i in 1 until delivered.size) {
            joined.append(' ')
            joined.append(stitchSeamInitial(delivered[i - 1], delivered[i]))
        }
        return joined.toString()
    }

    /** [next] with its initial capitalised when the seam rule fires
     *  after [previous]; [next] unchanged otherwise. */
    private fun stitchSeamInitial(previous: String, next: String): String {
        if (!endsWithSentenceClose(previous)) return next
        val first = next[0]
        if (!Character.isLowerCase(first)) return next
        val firstWord = extractLeadingWord(next)
        if (firstWord == "I" || firstWord.startsWith("I'") ||
            firstWord.startsWith("I’")
        ) {
            return next
        }
        // A single letter closed by a period is the second half of
        // a split abbreviation («p.» | «m.»), not a sentence start.
        if (firstWord.length == 1 &&
            next.length > 1 && next[1] == '.'
        ) {
            return next
        }
        if (isAllCapsAcronym(firstWord) || isCamelOrPascalCase(firstWord)) {
            return next
        }
        val protectedTokens =
            extractProtectedTokens(next, extractUrlsAndEmails(next))
        for (prot in protectedTokens) {
            if (prot.equals(firstWord, ignoreCase = true)) return next
        }
        // The leading-word walk stops at characters like «@», so an
        // email at the seam reads as its local part alone; compare
        // the whole first whitespace token too — that is the form
        // the protected set holds URLs and emails in.
        val firstToken =
            stripOuterTokenPunctuation(next.split(Regex("\\s+"))[0])
        if (firstToken != firstWord) {
            for (prot in protectedTokens) {
                if (prot.equals(firstToken, ignoreCase = true)) return next
            }
        }
        return Character.toUpperCase(first) + next.substring(1)
    }

    /** Whether [piece], as delivered, ends with a sentence-closing
     *  sign, past any trailing closing quotes or brackets. */
    private fun endsWithSentenceClose(piece: String): Boolean {
        var end = piece.length
        while (end > 0 && TRAILING_CLOSERS.indexOf(piece[end - 1]) >= 0) end--
        return end > 0 &&
            SENTENCE_CLOSE_PUNCTUATION.indexOf(piece[end - 1]) >= 0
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
     *  sentence boundaries after terminal punctuation. */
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
