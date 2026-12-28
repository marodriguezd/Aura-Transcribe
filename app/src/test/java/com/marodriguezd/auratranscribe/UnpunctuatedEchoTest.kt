package com.marodriguezd.auratranscribe

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The unpunctuated-echo battery (2026-12-27): the detector that sits
 * outside postVerify, the retry segmentation, and the local stage's
 * segmented retry end to end. The fixture is clip1, the 335-character
 * unpunctuated verse whose on-device refinement came back as an echo
 * of itself — verdict ACCEPTED, because an echo is faithful — on both
 * the GGUF route and the migrated LiteRT-LM build.
 */
class UnpunctuatedEchoTest {

    // The detector

    @Test
    fun detectorFiresOnClip1EchoedVerbatim() {
        assertTrue(NeuroSymbolicHarness.isUnpunctuatedEcho(CLIP1, CLIP1))
    }

    @Test
    fun detectorStaysSilentWhenTheInputIsAlreadyPunctuated() {
        // An echo of a punctuated input is the correct answer.
        assertFalse(
            NeuroSymbolicHarness.isUnpunctuatedEcho(CLIP1_PUNCTUATED, CLIP1_PUNCTUATED)
        )
    }

    @Test
    fun detectorStaysSilentWhenTheCandidateAddsPunctuation() {
        // The clip3 shape: same words, punctuation inserted — that IS
        // the refinement, however light.
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedEcho(CLIP1, CLIP1_PUNCTUATED))
    }

    @Test
    fun detectorStaysSilentBelowTheSegmentScale() {
        // Shorter than one retry window the retry cannot change the
        // generation's scale, and a capitalisation-only refinement of
        // a short text is legitimate — never downgrade it.
        val short = "necesito que me confirmes si vienes el domingo a comer a casa"
        assertTrue(short.length <= NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS)
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedEcho(short, short))
    }

    @Test
    fun detectorStaysSilentWhenAWordDiffers() {
        val substituted = CLIP1.replace("endeble", "distinto")
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedEcho(CLIP1, substituted))
    }

    @Test
    fun detectorStaysSilentOnNullAndEmpty() {
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedEcho(null, CLIP1))
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedEcho(CLIP1, null))
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedEcho(CLIP1, ""))
    }

    @Test
    fun detectorReadsCjkSentencePunctuation() {
        val zh = "明天早上我要去市场买菜".repeat(18)
        assertTrue(zh.length > NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS)
        assertTrue(NeuroSymbolicHarness.isUnpunctuatedEcho(zh, zh))
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedEcho(zh, zh + "。"))
    }

    // The segmentation

    @Test
    fun clip1SplitsIntoWindowsOfTheRetryScale() {
        val segments = NeuroSymbolicHarness.splitIntoRetrySegments(CLIP1)
        assertEquals(3, segments.size)
        for (segment in segments) {
            assertTrue(segment.length <= NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS)
        }
        // Word-boundary cuts only: the join is the text itself.
        assertEquals(CLIP1, segments.joinToString(" "))
    }

    @Test
    fun segmentationEdgeCases() {
        assertTrue(NeuroSymbolicHarness.splitIntoRetrySegments(null).isEmpty())
        assertTrue(NeuroSymbolicHarness.splitIntoRetrySegments("").isEmpty())
        assertEquals(
            listOf("hola mundo"),
            NeuroSymbolicHarness.splitIntoRetrySegments("hola mundo")
        )
        // A single word wider than the window is its own segment.
        val longWord = "x".repeat(200)
        assertEquals(
            listOf(longWord),
            NeuroSymbolicHarness.splitIntoRetrySegments(longWord)
        )
    }

    // Piece A: every compact prompt now carries the long example.

    @Test
    fun everyCompactPromptCarriesThreeExamples() {
        val labels = mapOf(
            "en" to "Input:",
            "es" to "Entrada:",
            "de" to "Eingabe:",
            "fr" to "Entrée :",
            "it" to "Ingresso:",
            "zh" to "输入："
        )
        for ((language, label) in labels) {
            val compact = LocalizedRefinementPrompts.compactPrompt(language)
            assertTrue("compact missing for $language", compact != null)
            assertTrue(
                "long example missing for $language",
                countOccurrences(compact!!, label) >= 3
            )
        }
        val es = LocalizedRefinementPrompts.compactPrompt("es")!!
        assertTrue(es.contains("hola mamá te llamo porque"))
        assertTrue(es.contains("Hola, mamá. Te llamo porque"))
    }

    // The segmented retry, end to end through the local stage

    @Test
    fun segmentedRetryRescuesASyntheticEcho() {
        val segments = NeuroSymbolicHarness.splitIntoRetrySegments(CLIP1)
        val runner = ScriptedRunner { _, userPrompt ->
            if (userPrompt == CLIP1) CLIP1 else refineWindow(userPrompt!!)
        }
        val outcome = runLocal(FakeLocalSettings(), runner, CLIP1)

        assertTrue(outcome.startsWith("ok:"))
        val delivered = outcome.removePrefix("ok:")
        assertEquals(1 + segments.size, runner.generateCalls.get())
        // The rescued text keeps clip1's exact words, now punctuated.
        assertEquals(wordsOf(CLIP1), wordsOf(delivered))
        assertTrue(delivered.contains('.'))
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedEcho(CLIP1, delivered))
    }

    @Test
    fun rejectedSegmentContributesItsDeterministicText() {
        val segments = NeuroSymbolicHarness.splitIntoRetrySegments(CLIP1)
        val calls = AtomicInteger(0)
        val runner = ScriptedRunner { _, userPrompt ->
            // Call 0 is the whole dictation (echo); call 2 is the
            // second window, answered with a text postVerify rejects.
            when (calls.getAndIncrement()) {
                0 -> CLIP1
                2 -> "zzz zzz"
                else -> refineWindow(userPrompt!!)
            }
        }
        val outcome = runLocal(FakeLocalSettings(), runner, CLIP1)

        assertTrue(outcome.startsWith("ok:"))
        val delivered = outcome.removePrefix("ok:")
        assertEquals(1 + segments.size, runner.generateCalls.get())
        // The rejected window lands as its deterministic text, its
        // neighbours land refined. F2-P3: the first window is
        // delivered refined and closes with a period, so the seam
        // stitch capitalises the rejected window's initial in the
        // join — it lands stitched, not raw.
        assertTrue(
            delivered.contains(
                segments[1].replaceFirstChar { it.uppercaseChar() }
            )
        )
        assertTrue(delivered.contains(refineWindow(segments[0])))
        assertTrue(delivered.contains(refineWindow(segments[2])))
    }

    @Test
    fun whenEveryWindowEchoesTheDeterministicTextIsDelivered() {
        val segments = NeuroSymbolicHarness.splitIntoRetrySegments(CLIP1)
        val runner = ScriptedRunner { _, userPrompt -> userPrompt }
        val outcome = runLocal(FakeLocalSettings(), runner, CLIP1)

        // The retry ran (one whole generation plus one per window)
        // and the floor held: the deterministic text, which for this
        // context-free dictation is the cleaned text itself.
        assertEquals(1 + segments.size, runner.generateCalls.get())
        assertEquals("ok:$CLIP1", outcome)
    }

    @Test
    fun voiceEditModeNeverRetries() {
        val command = "sube el volumen y repite la frase anterior dos veces y luego " +
            "baja el volumen y sigue dictando desde donde lo dejamos antes " +
            "de la pausa y avísame cuando termines de pasar el texto a limpio"
        assertTrue(command.length > NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS)
        val settings = FakeLocalSettings(voiceEditPromptText = "VOICE_EDIT Cmd=\${output}")
        val runner = ScriptedRunner { _, _ -> command }
        val ctx = DictationContext.of("com.example.app", "", "el texto elegido")
        val outcome = runLocal(settings, runner, command, ctx)

        assertEquals("ok:$command", outcome)
        assertEquals(1, runner.generateCalls.get())
    }

    // Fakes and helpers

    private class FakeLocalSettings(
        var promptBody: String = "factory default",
        var defaultBody: String = "factory default",
        var language: String? = "es",
        var voiceEditPromptText: String = ""
    ) : PostProcessor.PostProcessorSettings {
        override fun isPostProcessSwitchedOn(): Boolean = true
        override fun getEffectiveApiUrl(): String? = null
        override fun readApiKey(
            callbackExecutor: Executor?,
            callback: Consumer<ApiKeyRead>?
        ) {
        }

        override fun getModelName(): String? = "test-model"
        override fun getActivePromptBody(): String? = promptBody
        override fun isUsingDefaultBuiltInPromptForApp(appPackage: String?): Boolean =
            promptBody.trim() == defaultBody.trim()

        override fun isVoiceEditEnabled(): Boolean = true
        override fun getVoiceEditPrompt(): String? = voiceEditPromptText
        override val providerId: String? = SettingsManager.PROVIDER_LOCAL_LLM
        override fun getLocalModelPath(): String? = "/data/llm_models/qwen.gguf"
        override fun getDictationLanguage(): String? = language
    }

    private class ScriptedRunner(
        private val behavior: (String?, String?) -> String?
    ) : PostProcessor.LocalLlmRunner {
        val generateCalls = AtomicInteger(0)
        val userPrompts = CopyOnWriteArrayList<String?>()

        override fun isAvailable(): Boolean = true
        override fun loadModel(modelPath: String?, threads: Int, contextSize: Int): Boolean =
            true

        override fun generate(
            systemPrompt: String?,
            userPrompt: String?,
            maxTokens: Int
        ): String? {
            generateCalls.incrementAndGet()
            userPrompts.add(userPrompt)
            return behavior(systemPrompt, userPrompt)
        }

        override fun cancel() {}
    }

    private fun runLocal(
        settings: FakeLocalSettings,
        runner: ScriptedRunner,
        text: String,
        ctx: DictationContext = DictationContext.EMPTY
    ): String {
        val done = CountDownLatch(1)
        val outcome = AtomicReference<String>()
        PostProcessor(settings, null, null, Any(), runner, 5_000L)
            .process(text, ctx, object : PostProcessor.PostProcessCallback {
                override fun onSuccess(refinedText: String) {
                    outcome.set("ok:$refinedText")
                    done.countDown()
                }

                override fun onError(error: String) {
                    outcome.set("err:$error")
                    done.countDown()
                }
            })
        assertTrue(done.await(5, TimeUnit.SECONDS))
        return outcome.get()
    }

    /** A window refinement as the small model does it when it works:
     *  capitalise the opening and close the sentence. */
    private fun refineWindow(window: String): String =
        window.replaceFirstChar { it.uppercaseChar() } + "."

    private fun wordsOf(text: String): List<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(text.lowercase()).map { it.value }.toList()

    private fun countOccurrences(text: String, needle: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val idx = text.indexOf(needle, from)
            if (idx < 0) return count
            count++
            from = idx + needle.length
        }
    }

    companion object {
        private const val CLIP1 =
            "Cuanto sobre mi frente y solas nubes brillando un punto al sol entre mis " +
                "sueños desfilaron como aves peregrinas de su canto al compás llevando " +
                "el vuelo y al querer enjaularlas yo en palabras del olvido a los montes " +
                "se me fueron por cada uno de estos pobres cantos hijos del alma que con " +
                "ella os dejo cuantos en el primer bajido endeble"

        private const val CLIP1_PUNCTUATED =
            "Cuanto sobre mi frente y solas nubes brillando, un punto al sol, entre mis " +
                "sueños desfilaron como aves peregrinas, de su canto al compás llevando " +
                "el vuelo, y al querer enjaularlas yo en palabras del olvido, a los montes " +
                "se me fueron, por cada uno de estos pobres cantos, hijos del alma, que " +
                "con ella os dejo, cuantos en el primer bajido endeble."
    }
}
