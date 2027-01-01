package com.marodriguezd.auratranscribe

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The F2-P1 battery (2026-12-28): the refinement budget as a routing
 * trigger. Above the budget the local stage no longer delivers the
 * deterministic text unattempted — it refines window by window, each
 * window under its own postVerify, a per-window echo quality gate and
 * a per-window re-armed inference timer, under one total ceiling.
 * The maintainer's rule the piece implements: with the switch on, the
 * LLM is always attempted; the deterministic text is the floor per
 * window, never a silent skip of the whole dictation.
 */
class SegmentedRefinementTest {

    @After
    fun resetTestOverrides() {
        PostProcessor.resetSegmentedTotalTimeoutForTests()
    }

    // The per-window quality gate (harness level)

    @Test
    fun segmentGateFiresOnAWindowScaleEcho() {
        // One window of unpunctuated verse, echoed verbatim: the
        // whole-text detector stays silent below its length floor —
        // that blindness is exactly what the per-window gate exists
        // to close.
        val window = "cuanto sobre mi frente y solas nubes brillando un punto " +
            "al sol entre mis sueños desfilaron como aves peregrinas"
        assertTrue(
            window.length <= NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS
        )
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedEcho(window, window))
        assertTrue(NeuroSymbolicHarness.isUnpunctuatedSegmentEcho(window, window))
    }

    @Test
    fun segmentGateStaysSilentWhenTheWindowIsAlreadyPunctuated() {
        val window = "cuanto sobre mi frente, y solas nubes brillando"
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedSegmentEcho(window, window))
    }

    @Test
    fun segmentGateStaysSilentWhenTheCandidateAddsPunctuation() {
        val window = "cuanto sobre mi frente y solas nubes brillando"
        assertFalse(
            NeuroSymbolicHarness.isUnpunctuatedSegmentEcho(
                window, "Cuanto sobre mi frente, y solas nubes brillando."
            )
        )
    }

    @Test
    fun segmentGateStaysSilentWhenAWordDiffers() {
        val window = "cuanto sobre mi frente y solas nubes brillando"
        assertFalse(
            NeuroSymbolicHarness.isUnpunctuatedSegmentEcho(
                window, window.replace("nubes", "distinto")
            )
        )
    }

    @Test
    fun segmentGateStaysSilentOnNullAndEmpty() {
        val window = "cuanto sobre mi frente y solas nubes brillando"
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedSegmentEcho(null, window))
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedSegmentEcho(window, null))
        assertFalse(NeuroSymbolicHarness.isUnpunctuatedSegmentEcho(window, ""))
    }

    // The reading-context echo gate (harness level, D2)

    @Test
    fun readingContextGateFiresOnAFullSentenceEcho() {
        // The device's first seam, without the directive: the window
        // opens by re-emitting the previous segment's whole sentence,
        // its close softened to a comma, ahead of its own text.
        val previous = "Salimos de casa todavía de noche, con las mochilas " +
            "hechas desde la víspera y el termo de café bien cerrado en el " +
            "bolsillo lateral."
        val window = "La carretera estaba vacía y el viaje se nos hizo corto " +
            "entre la radio bajita y los planes que íbamos haciendo para la " +
            "vuelta."
        val candidate = "Salimos de casa todavía de noche, con las mochilas " +
            "hechas desde la víspera y el termo de café bien cerrado en el " +
            "bolsillo lateral, la carretera estaba vacía y el viaje se nos " +
            "hizo corto entre la radio bajita y los planes que íbamos " +
            "haciendo para la vuelta."
        assertTrue(
            NeuroSymbolicHarness.isReadingContextEcho(previous, window, candidate)
        )
    }

    @Test
    fun readingContextGateFiresOnAPartialEchoBehindARegeneratedLeadWord() {
        // The device's third seam, literal: the candidate opens with
        // one regenerated word («El» for the tail's «al») and then
        // the previous segment's closing five words, before its own
        // window's text continues.
        val previous = "La bajada la hicimos por la cara sur, que es más " +
            "tendida y pasa por el robledal viejo, un bosque enorme donde " +
            "la luz entra a manchas. Al llegar al coche teníamos las " +
            "piernas cansadas"
        val window = "y esa hambre buena de las excursiones, así que paramos " +
            "en el pueblo, compramos pan recién hecho, queso curado y unas " +
            "cerezas maduras."
        val candidate = "El coche teníamos las piernas cansadas y esa " +
            "hambre buena de las excursiones, así que paramos en el pueblo, " +
            "compramos pan recién hecho, queso curado y unas cerezas maduras."
        assertTrue(
            NeuroSymbolicHarness.isReadingContextEcho(previous, window, candidate)
        )
    }

    @Test
    fun readingContextGateFiresWhenTheCandidateIsOnlyTheEcho() {
        val previous = "Guardé la cuerda y las provisiones en el bolsillo " +
            "lateral de la mochila grande."
        val window = "La primera hora es la más fácil y el cuerpo va fresco."
        assertTrue(
            NeuroSymbolicHarness.isReadingContextEcho(
                previous, window,
                "Guardé la cuerda y las provisiones en el bolsillo lateral " +
                    "de la mochila grande."
            )
        )
    }

    @Test
    fun readingContextGateFiresAcrossAnAccentTheEchoRestores() {
        // The previous segment is the deterministic side and may lack
        // an accent the model's echo restores: the comparison folds
        // diacritics, as the order guard's bags do.
        val previous = "bajamos la cuesta despacio detras del camion rojo " +
            "de reparto"
        val window = "y seguimos hasta el molino viejo que está junto al río."
        val candidate = "Detrás del camión rojo de reparto, y seguimos " +
            "hasta el molino viejo que está junto al río."
        assertTrue(
            NeuroSymbolicHarness.isReadingContextEcho(previous, window, candidate)
        )
    }

    @Test
    fun readingContextGateStaysSilentOnAFaithfulRefinement() {
        val previous = "La bajada la hicimos por la cara sur. Al llegar al " +
            "coche teníamos las piernas cansadas"
        val window = "y esa hambre buena de las excursiones, así que paramos " +
            "en el pueblo, compramos pan recién hecho, queso curado y unas " +
            "cerezas maduras."
        assertFalse(
            NeuroSymbolicHarness.isReadingContextEcho(
                previous, window,
                "Y esa hambre buena de las excursiones, así que paramos en " +
                    "el pueblo, compramos pan recién hecho, queso curado y " +
                    "unas cerezas maduras."
            )
        )
    }

    @Test
    fun readingContextGateStaysSilentWhenTheDictationItselfRepeatsAcrossTheSeam() {
        // The exclusion: the user dictated the clause twice across
        // the cut, so the window's own input opens with the previous
        // segment's closing words and the candidate's head is its own
        // text — a genuine repetition is delivered, never floored.
        val previous = "La bajada la hicimos por la cara sur. Al llegar al " +
            "coche teníamos las piernas cansadas"
        val window = "El coche teníamos las piernas cansadas y esa hambre " +
            "buena de las excursiones."
        assertFalse(
            NeuroSymbolicHarness.isReadingContextEcho(previous, window, window)
        )
    }

    @Test
    fun readingContextGateStaysSilentBelowTheWordFloor() {
        // A four-word overlap is the ordinary texture of a seam, not
        // the measured echo: the gate's floor is five words.
        val previous = "Compramos las cestas de mimbre hechas a mano de " +
            "toda la vida"
        val window = "y después seguimos hasta el molino viejo que está " +
            "junto al río."
        val candidate = "De toda la vida, y después seguimos hasta el " +
            "molino viejo que está junto al río."
        assertFalse(
            NeuroSymbolicHarness.isReadingContextEcho(previous, window, candidate)
        )
    }

    @Test
    fun readingContextGateStaysSilentOnNullAndEmpty() {
        val previous = "Salimos de casa todavía de noche con las mochilas hechas."
        val window = "La carretera estaba vacía y el viaje se nos hizo corto."
        assertFalse(
            NeuroSymbolicHarness.isReadingContextEcho(null, window, window)
        )
        assertFalse(
            NeuroSymbolicHarness.isReadingContextEcho(previous, window, null)
        )
        assertFalse(
            NeuroSymbolicHarness.isReadingContextEcho(previous, window, "")
        )
        assertFalse(
            NeuroSymbolicHarness.isReadingContextEcho("muy corto", window, window)
        )
    }

    // The refinement splitter (harness level)

    @Test
    fun refinementSplitterCutsSpacelessCjkIntoWindows() {
        val text = "漢".repeat(1_100)
        val pieces = NeuroSymbolicHarness.splitIntoRefinementSegments(text)
        assertEquals(7, pieces.size)
        for (piece in pieces) {
            assertTrue(
                piece.length <= NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS
            )
        }
        // Character cuts tile the span exactly: nothing lost, nothing
        // invented — the route's space join is presentational only.
        assertEquals(text, pieces.joinToString(""))
    }

    @Test
    fun refinementSplitterPrefersTheCutAfterClausePunctuation() {
        val text = "漢".repeat(130) + "。" + "漢".repeat(200)
        val pieces = NeuroSymbolicHarness.splitIntoRefinementSegments(text)
        // The 。 sits in the window's last third, so the first cut
        // lands right after it instead of at the raw 160 limit.
        assertEquals(131, pieces[0].length)
        assertTrue(pieces[0].endsWith("。"))
        for (piece in pieces) {
            assertTrue(
                piece.length <= NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS
            )
        }
        assertEquals(text, pieces.joinToString(""))
    }

    @Test
    fun refinementSplitterMatchesTheRetrySplitterOnSpacedText() {
        assertEquals(
            NeuroSymbolicHarness.splitIntoRetrySegments(LONG_VERSE),
            NeuroSymbolicHarness.splitIntoRefinementSegments(LONG_VERSE)
        )
    }

    @Test
    fun refinementSplitterCutsAnOversizedWordByCharacters() {
        // The retry splitter's pinned behaviour (a single word wider
        // than the window is its own segment) is untouched; only the
        // refinement splitter cuts it, because a 200-char window
        // cannot be generated at the window scale the route promises.
        val word = "x".repeat(200)
        assertEquals(
            listOf(word),
            NeuroSymbolicHarness.splitIntoRetrySegments(word)
        )
        val pieces = NeuroSymbolicHarness.splitIntoRefinementSegments(word)
        assertEquals(listOf(160, 40), pieces.map { it.length })
        assertEquals(word, pieces.joinToString(""))
    }

    // The segmented route, end to end through the local stage

    @Test
    fun overBudgetDictationRefinesWindowByWindowAndFloorsTheCorruptedOne() {
        val dictation = longUnpunctuatedDictation(30)
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation))
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        assertTrue(windows.size > 1)
        val corrupted = windows.first { it.contains("numero 7") }

        val runner = ScriptedRunner { _, userPrompt ->
            if (userPrompt!!.contains("numero 7")) "zzz zzz"
            else refineWindow(userPrompt)
        }
        val outcome = runLocal(FakeLocalSettings(), runner, dictation)

        assertTrue(outcome.startsWith("ok:"))
        val delivered = outcome.removePrefix("ok:")
        assertEquals("the model loads once for the whole route",
            1, runner.loadCalls.get())
        assertEquals("one generation per window, none with the whole text",
            windows.size, runner.generateCalls.get())
        // A healthy window lands refined; the corrupted one lands as
        // its own deterministic text and its neighbours survive.
        assertTrue(delivered.contains(refineWindow(windows.first())))
        val corruptedFloor = NeuroSymbolicHarness.preProcess(
            corrupted, DictationContext.EMPTY, false
        ).deterministicFallbackText
        // F2-P3: the window before the corrupted one is delivered
        // refined and closes with a period, so the seam stitch
        // capitalises the floor's initial in the join — the floor
        // lands stitched, not raw.
        assertTrue(
            delivered.contains(
                corruptedFloor.replaceFirstChar { it.uppercaseChar() }
            )
        )
        assertFalse(delivered.contains(refineWindow(corrupted)))
        assertTrue("the delivery is a refinement, not the floor",
            delivered != dictation)
    }

    @Test
    fun overBudgetEchoWindowsDeliverTheDeterministicText() {
        val dictation = longUnpunctuatedDictation(30)
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        // A capitalisation-only answer per window: postVerify accepts
        // it (an echo is faithful), so only the per-window quality
        // gate can floor it — without the gate the delivery would
        // carry a capital at every window start.
        val runner = ScriptedRunner { _, userPrompt ->
            userPrompt!!.replaceFirstChar { it.uppercaseChar() }
        }
        val outcome = runLocal(FakeLocalSettings(), runner, dictation)

        assertEquals("every window was attempted (the old gate attempted none)",
            windows.size, runner.generateCalls.get())
        val floor = NeuroSymbolicHarness.preProcess(
            dictation, DictationContext.EMPTY, false
        ).deterministicFallbackText
        assertEquals("no window refined, so the floor is delivered whole",
            "ok:$floor", outcome)
    }

    @Test
    fun segmentedRouteRearmsTheInferenceTimerPerWindow() {
        val dictation = longUnpunctuatedDictation(22)
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation))
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        assertTrue(windows.size >= 6)
        // 250 ms per generation against a 1 s per-request budget:
        // under the old request-wide timer the route would be
        // cancelled during the fourth window and deliver the floor;
        // with the per-window re-arm every window gets its own budget
        // and the route completes refined.
        val runner = ScriptedRunner { _, userPrompt ->
            Thread.sleep(250)
            refineWindow(userPrompt!!)
        }
        val outcome = runLocal(
            FakeLocalSettings(), runner, dictation,
            localTimeoutMs = 1_000L, awaitSeconds = 20
        )

        assertTrue(outcome.startsWith("ok:"))
        val delivered = outcome.removePrefix("ok:")
        assertEquals(windows.size, runner.generateCalls.get())
        assertTrue(delivered.contains(refineWindow(windows.first())))
        assertTrue("the refinement landed, not the unpunctuated floor",
            delivered.contains('.'))
    }

    @Test
    fun windowTimeoutFloorsOnlyThatWindowAndTheRouteContinues() {
        val dictation = longUnpunctuatedDictation(30)
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation))
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        assertTrue(windows.size >= 3)
        // The second window's generation only returns when the
        // cooperative cancel wakes it — the native shape of a window
        // outliving its own re-armed budget. Under the old
        // request-wide cancel, the timer cancelled the whole request
        // here and every refined window was discarded for the whole
        // floor; now the timed-out window contributes its
        // deterministic text and the route refines the rest.
        val runner = CooperativeStallRunner(stallOnCall = 2)
        val outcome = runLocal(
            FakeLocalSettings(), runner, dictation,
            localTimeoutMs = 400L, awaitSeconds = 30
        )

        assertTrue(outcome.startsWith("ok:"))
        val delivered = outcome.removePrefix("ok:")
        assertEquals("every window was attempted",
            windows.size, runner.generateCalls.get())
        assertTrue(delivered.contains(refineWindow(windows.first())))
        val stalledFloor = NeuroSymbolicHarness.preProcess(
            windows[1], DictationContext.EMPTY, false
        ).deterministicFallbackText
        // F2-P3: the first window is delivered refined and closes
        // with a period, so the seam stitch capitalises the stalled
        // floor's initial in the join — it lands stitched, not raw.
        assertTrue("the timed-out window lands as its deterministic text",
            delivered.contains(
                stalledFloor.replaceFirstChar { it.uppercaseChar() }
            ))
        assertFalse("the timed-out window was not refined",
            delivered.contains(refineWindow(windows[1])))
        assertTrue("the route continued past the timed-out window",
            delivered.contains(refineWindow(windows[2])))
        val wholeFloor = NeuroSymbolicHarness.preProcess(
            dictation, DictationContext.EMPTY, false
        ).deterministicFallbackText
        assertTrue("the mix was delivered, not the cancellation fallback",
            delivered != wholeFloor)
    }

    @Test
    fun cjkOverBudgetDictationIsSegmentedAndAttempted() {
        val dictation = (0 until 40).joinToString("") { i ->
            "第${i}天他去山里采药路上遇到一位老朋友两人聊起多年不见的往事"
        }
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation))
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        assertTrue("a spaceless over-budget text must segment",
            windows.size > 1)
        for (window in windows) {
            assertTrue(
                window.length <= NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS
            )
        }
        val runner = ScriptedRunner { _, userPrompt -> userPrompt }
        val outcome = runLocal(FakeLocalSettings(), runner, dictation)

        assertEquals(windows.size, runner.generateCalls.get())
        val floor = NeuroSymbolicHarness.preProcess(
            dictation, DictationContext.EMPTY, false
        ).deterministicFallbackText
        assertEquals("echoed windows floor to the deterministic text",
            "ok:$floor", outcome)
    }

    @Test
    fun segmentedRouteKeepsTheStoredBodyBoundAsAnUpperBound() {
        // The plan's arithmetic, demonstrated rather than assumed:
        // worstCaseAssembledPromptTokens caps a stored body by the
        // WHOLE budget text standing in ${output}; on this route
        // each assembly carries one window (≤160 chars), so the
        // bound must stay an upper bound here too. The largest
        // storable plain body — 5,062 alphabetic characters, whose
        // worst case sits exactly at the bound, the same witness the
        // single-pass guard tests in PostProcessorTest pin — drives
        // an over-budget dictation through the segmented route: the
        // route completes refined (no error delivery, no guard skip),
        // and no prompt the engine receives estimates above the
        // bound.
        val body = "a".repeat(5062)
        assertTrue(NeuroSymbolicHarness.promptBodyFitsLocalContext(body))
        val settings = FakeLocalSettings(promptBody = body)
        val dictation = longUnpunctuatedDictation(30)
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation))
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)

        val runner = ScriptedRunner { _, userPrompt -> refineWindow(userPrompt!!) }
        val outcome = runLocal(settings, runner, dictation)

        assertTrue(outcome.startsWith("ok:"))
        val delivered = outcome.removePrefix("ok:")
        assertEquals("the model loads once for the whole route",
            1, runner.loadCalls.get())
        assertEquals("one generation per window, none with the whole text",
            windows.size, runner.generateCalls.get())
        assertTrue("the route refined, not the guard's deterministic skip",
            delivered.contains(refineWindow(windows.first())))
        for (i in 0 until runner.generateCalls.get()) {
            val tokens = NeuroSymbolicHarness.estimatePromptTokens(
                runner.systemPrompts[i], runner.userPrompts[i]
            )
            assertTrue(
                "window $i's assembled prompt stays within the stored-body bound",
                tokens <= NeuroSymbolicHarness.MAX_WORST_CASE_PROMPT_TOKENS
            )
        }
    }

    @Test
    fun overBudgetVoiceEditKeepsTheSinglePass() {
        // The voice-edit exemption is exact: an over-budget voice edit
        // still refines in ONE generation, as it did while the gate
        // stood — the segmented route is for dictation streams, and a
        // selection edit is not one.
        val base = "sube el volumen y repite la frase anterior dos veces y luego " +
            "baja el volumen y sigue dictando desde donde lo dejamos antes " +
            "de la pausa y avísame cuando termines de pasar el texto a limpio"
        val command = List(12) { base }.joinToString(" ")
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(command))
        val settings = FakeLocalSettings(voiceEditPromptText = "VOICE_EDIT Cmd=\${output}")
        val runner = ScriptedRunner { _, _ -> command }
        val ctx = DictationContext.of("com.example.app", "", "el texto elegido")
        val outcome = runLocal(settings, runner, command, ctx)

        assertEquals("ok:$command", outcome)
        assertEquals("a voice edit is never segmented",
            1, runner.generateCalls.get())
    }

    @Test
    fun segmentedRouteTotalCeilingDeliversTheMix() {
        val dictation = longUnpunctuatedDictation(30)
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        // 250 ms per generation against a 900 ms total ceiling: the
        // first windows refine, the ceiling then stops the attempts
        // and the remaining windows contribute their deterministic
        // text unattempted — the delivery is the mix, never empty,
        // never corrupt, never the plain floor either. The margins
        // are deliberately wide (a generation may overrun its sleep
        // twofold on a loaded runner and the ≥2-attempts assertion
        // still holds); the earlier 80 ms / 300 ms pairing left less
        // than one generation of jitter headroom and could blink.
        PostProcessor.setSegmentedTotalTimeoutForTests(900L)
        try {
            val runner = ScriptedRunner { _, userPrompt ->
                Thread.sleep(250)
                refineWindow(userPrompt!!)
            }
            val startNs = System.nanoTime()
            val outcome = runLocal(FakeLocalSettings(), runner, dictation)
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)

            assertTrue(outcome.startsWith("ok:"))
            val delivered = outcome.removePrefix("ok:")
            assertTrue("some windows were attempted",
                runner.generateCalls.get() >= 2)
            assertTrue("the ceiling stopped the attempts before the last window",
                runner.generateCalls.get() < windows.size)
            assertTrue("the request completed near the ceiling, not after " +
                    "every window's generation",
                elapsedMs < 900L + 1_500L)
            assertTrue(delivered.contains(refineWindow(windows.first())))
            val lastFloor = NeuroSymbolicHarness.preProcess(
                windows.last(), DictationContext.EMPTY, false
            ).deterministicFallbackText
            assertTrue("the unattempted tail lands as deterministic text",
                delivered.contains(lastFloor))
            val wholeFloor = NeuroSymbolicHarness.preProcess(
                dictation, DictationContext.EMPTY, false
            ).deterministicFallbackText
            assertTrue("a mix was delivered, not the whole floor",
                delivered != wholeFloor)
        } finally {
            PostProcessor.resetSegmentedTotalTimeoutForTests()
        }
    }

    // The shared reading context and the measured failures (F2-P3)

    @Test
    fun segmentedRouteCarriesThePreviousWindowAsReadingContext() {
        val dictation = longUnpunctuatedDictation(30)
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        val runner = ScriptedRunner { _, userPrompt -> refineWindow(userPrompt!!) }
        val outcome = runLocal(FakeLocalSettings(), runner, dictation)

        assertTrue(outcome.startsWith("ok:"))
        assertEquals(windows.size, runner.generateCalls.get())
        assertEquals(windows.size, runner.systemPrompts.size)
        // The first window is assembled with no reading context…
        assertFalse(runner.systemPrompts[0]!!.contains("Text before cursor"))
        assertEquals(windows[0], runner.userPrompts[0])
        // …and every later window's system prompt carries the
        // previous window's deterministic tail under that label,
        // while its user prompt stays exactly its own window: the
        // context is read-only, and the window is still verified
        // against its own text alone.
        for (i in 1 until windows.size) {
            assertTrue(
                "window $i carries window ${i - 1} as reading context",
                runner.systemPrompts[i]!!.contains(
                    "Text before cursor: " + windows[i - 1]
                )
            )
            assertEquals(windows[i], runner.userPrompts[i])
        }
    }

    @Test
    fun segmentedRouteCarriesTheContextUnderAPresetBody() {
        // The E1 route-level pin: this preset body carries no
        // ${text_before} slot — the shape of every shipped preset —
        // so without E1's append the reading context would never
        // reach these prompts at all.
        val dictation = longUnpunctuatedDictation(30)
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        val runner = ScriptedRunner { _, userPrompt -> refineWindow(userPrompt!!) }
        val outcome = runLocal(
            FakeLocalSettings(
                promptBody = "Corrige el texto dictado con cuidado y respeto."
            ),
            runner, dictation
        )

        assertTrue(outcome.startsWith("ok:"))
        assertEquals(windows.size, runner.generateCalls.get())
        assertFalse(runner.systemPrompts[0]!!.contains("Text before cursor"))
        for (i in 1 until windows.size) {
            assertTrue(
                "window $i carries window ${i - 1} as reading context",
                runner.systemPrompts[i]!!.contains(
                    "Text before cursor: " + windows[i - 1]
                )
            )
            assertEquals(windows[i], runner.userPrompts[i])
        }
    }

    @Test
    fun theThreeMeasuredFailuresLandAsTheStitchedFloor() {
        // The device pass's three window failures in one run: a
        // window that collapses (its answer postVerify rejects), a
        // window that echoes (accepted, then floored by the
        // per-window gate), and the seam the stitch exists for — the
        // first window closes with a period and the floored second
        // window starts lowercase, so the delivery carries the
        // capitalised stitch, never the raw failure.
        val dictation = longUnpunctuatedDictation(30)
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        assertTrue(windows.size > 3)
        val runner = ScriptedRunner { _, userPrompt ->
            when (userPrompt) {
                windows[1] -> "zzz zzz"
                windows[2] -> userPrompt
                else -> refineWindow(userPrompt!!)
            }
        }
        val outcome = runLocal(FakeLocalSettings(), runner, dictation)

        assertEquals(1, runner.loadCalls.get())
        assertEquals(windows.size, runner.generateCalls.get())
        fun floorOf(window: String): String = NeuroSymbolicHarness.preProcess(
            window, DictationContext.EMPTY, false
        ).deterministicFallbackText
        val expectedPieces = ArrayList<String>()
        expectedPieces.add(refineWindow(windows[0]))
        // Floored by rejection; stitched, because window 0 closed
        // with a period.
        expectedPieces.add(
            floorOf(windows[1]).replaceFirstChar { it.uppercaseChar() }
        )
        // Floored by the echo gate; its predecessor delivered no
        // close, so no stitch — the floor verbatim.
        expectedPieces.add(floorOf(windows[2]))
        for (i in 3 until windows.size) {
            expectedPieces.add(refineWindow(windows[i]))
        }
        assertEquals("ok:" + expectedPieces.joinToString(" "), outcome)
    }

    // D2 (device, 2027-01-01, draft 1.5.0): the segmented route
    // delivered text DUPLICATED at the seams. The generation opens by
    // re-emitting the tail of its own reading context — the previous
    // window's text the prompt carries — with the echoed sentence's
    // close softened to a comma, ahead of its own window's refined
    // text. Per-window verification never sees that context (each
    // window is verified standalone, by design), and no standing
    // guard can see the shape: the segment echo gate needs an
    // UNPUNCTUATED candidate, the order guard tolerates an extra head
    // sentence, and the length band admits a sentence-sized echo.
    // These two route tests are the reproduction: they drive the
    // literal device shapes through the local stage and pin that no
    // sentence is delivered twice, at any seam, the last included.

    @Test
    fun segmentedRouteNeverDeliversTheReadingContextTwice() {
        val sentences = listOf(
            "Salimos de casa todavía de noche con las mochilas hechas y el termo lleno.",
            "La carretera estaba vacía y el aire olía a pino húmedo tras la lluvia.",
            "Guardé la cuerda y las provisiones en el bolsillo lateral de la mochila.",
            "La primera hora es la más fácil y el cuerpo va fresco bajo las botas.",
            "Paramos junto a la fuente de piedra para beber y mirar el valle entero.",
            "El sendero subía entre robles viejos y zarzas cargadas de moras maduras.",
            "Al llegar al collado el viento soplaba fuerte y sujetamos bien las gorras.",
            "Desde arriba se veía el pueblo entero con sus tejados rojos y la torre.",
            "Bajamos por la ladera norte con cuidado porque las piedras resbalaban.",
            "Comimos a la sombra de un castaño grande el pan y el queso del pueblo.",
            "La vuelta se hizo larga y las piernas pesaban al caer la tarde dorada.",
            "Guardamos las botas junto a la puerta y pusimos la ropa a secar dentro.",
            "Antes de dormir repasamos el mapa y marcamos la ruta del día siguiente.",
            "El silencio de la casa de piedra trajo un sueño profundo y tranquilo.",
            "Al despertar el cielo estaba limpio y el aire quieto sobre los campos.",
            "Cruzamos el puente de madera cuando el río bajaba crecido por la sierra.",
            "La niebla cubría el puerto y apenas se veía el faro de la entrada.",
            "Dejamos las bicicletas apoyadas contra el muro de la ermita del camino.",
            "El perro del refugio nos siguió un trecho moviendo la cola entre piedras.",
            "Compramos pan recién hecho y cerezas en el mercado de la plaza mayor.",
            "La tormenta llegó al anochecer y tamborileaba fuerte sobre el tejado.",
            "Encendimos la lámpara de aceite porque la luz del refugio titilaba.",
            "El guarda del parque nos indicó el atajo que bordea el embalse quieto.",
            "Las águilas giraban muy alto sobre el cortado cuando el sol apretaba.",
            "Recogimos leña seca junto al arroyo para la estufa de la cabaña nueva.",
            "El tren de la vuelta pasaba temprano por la estación del valle bajo.",
            "Dormimos en literas estrechas con mantas gruesas de lana del refugio.",
            "La mochila pequeña guardaba el mapa y la brújula y algo de fruta seca.",
            "Al bajar al pueblo compramos sellos y postales en la tienda de siempre.",
            "El camino de vuelta olía a leña y a cena temprana entre las casas.",
            "Dejamos una nota en la puerta del refugio para los que vinieran detrás.",
            "Y al llegar a casa colgamos las mochilas tras la puerta de la cocina."
        )
        val dictation = sentences.joinToString(" ")
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation))
        val windows = NeuroSymbolicHarness.splitIntoRefinementSegments(dictation)
        assertTrue("the fixture must actually segment", windows.size >= 8)

        // Every window after the first opens by echoing the reading
        // context's last sentence — the device shape, without the
        // directive (the directive-carrying form is Pieza A's, and
        // already floors in postVerify): the echoed sentence's close
        // softened to a comma, then the window's own text refined.
        val runner = ScriptedRunner { systemPrompt, userPrompt ->
            val context = readingContextOf(systemPrompt)
                ?: return@ScriptedRunner userPrompt
            val echoed = context.substringAfterLast(". ").removeSuffix(".")
            echoed + ", " + userPrompt
        }
        val outcome = runLocal(FakeLocalSettings(), runner, dictation)

        assertTrue(outcome.startsWith("ok:"))
        val delivered = outcome.removePrefix("ok:")
        assertEquals("one generation per window",
            windows.size, runner.generateCalls.get())
        for (sentence in sentences) {
            assertEquals(
                "no sentence is delivered twice: $sentence",
                1, occurrences(delivered, sentence.removeSuffix("."))
            )
        }
        assertTrue("the tail lands complete, the last seam included",
            delivered.endsWith(sentences.last()))
    }

    @Test
    fun echoRetryNeverDeliversTheReadingContextTwice() {
        // The same contamination one route down: the single pass came
        // back an unpunctuated echo, so the echo retry segments the
        // text — and its second window opens by echoing the tail of
        // the reading context it was assembled with. The retry's
        // per-window acceptance had no echo gate at all.
        val dictation = listOf(
            "salimos de casa temprano con las mochilas hechas y el termo de café " +
                "bien cerrado para el camino largo del día",
            "la carretera estaba vacía y el aire olía a pino húmedo mientras el " +
                "sol salía despacio sobre los campos verdes",
            "paramos junto a la fuente de piedra para beber agua fresca y mirar " +
                "el valle entero cubierto de niebla baja",
            "el sendero subía entre robles viejos y zarzas cargadas de moras " +
                "maduras que manchaban los dedos al pasar",
            "al llegar al collado el viento soplaba fuerte y tuvimos que sujetar " +
                "las gorras con las manos frías",
            "desde arriba se veía el pueblo entero con sus tejados rojos y la " +
                "torre de la iglesia junto al río claro"
        ).joinToString(" ")
        assertFalse(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation))
        val cleaned = NeuroSymbolicHarness.preProcess(
            dictation, DictationContext.EMPTY, false
        ).cleanedText
        val windows = NeuroSymbolicHarness.splitIntoRetrySegments(cleaned)
        assertTrue("the fixture must actually segment", windows.size >= 3)
        // The span the contaminated window echoes: the first window's
        // closing nine words — its reading-context tail.
        val echoedSpan = windows[0].split(" ").takeLast(9).joinToString(" ")

        val calls = AtomicInteger(0)
        val runner = ScriptedRunner { systemPrompt, userPrompt ->
            when (calls.incrementAndGet()) {
                // The single pass echoes its prompt verbatim: the
                // unpunctuated echo that triggers the retry.
                1 -> userPrompt
                // The retry's second window echoes its context tail.
                3 -> {
                    val context = readingContextOf(systemPrompt)!!
                    val echo = context.split(" ").takeLast(9)
                        .joinToString(" ")
                        .replaceFirstChar { it.uppercaseChar() }
                    echo + ", " + refineWindow(userPrompt!!)
                }
                else -> refineWindow(userPrompt!!)
            }
        }
        val outcome = runLocal(FakeLocalSettings(), runner, dictation)

        assertTrue(outcome.startsWith("ok:"))
        val delivered = outcome.removePrefix("ok:")
        assertEquals("the single pass plus one generation per retry window",
            1 + windows.size, runner.generateCalls.get())
        assertEquals(
            "the context tail is delivered once, in its own window only",
            1, occurrences(delivered.lowercase(), echoedSpan.lowercase())
        )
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
        val loadCalls = AtomicInteger(0)
        val systemPrompts = CopyOnWriteArrayList<String?>()
        val userPrompts = CopyOnWriteArrayList<String?>()

        override fun isAvailable(): Boolean = true
        override fun loadModel(modelPath: String?, threads: Int, contextSize: Int): Boolean {
            loadCalls.incrementAndGet()
            return true
        }

        override fun generate(
            systemPrompt: String?,
            userPrompt: String?,
            maxTokens: Int
        ): String? {
            generateCalls.incrementAndGet()
            systemPrompts.add(systemPrompt)
            userPrompts.add(userPrompt)
            return behavior(systemPrompt, userPrompt)
        }

        override fun cancel() {}
    }

    /**
     * A runner whose [stallOnCall]-th generation blocks until the
     * cooperative cancel lands on the runner — the shape of the
     * native generation when the in-task timer aborts it: it returns
     * only once cancelled, and what it returns is unusable (null).
     * Every other generation refines its window at once, with the
     * same transformation [refineWindow] applies.
     */
    private class CooperativeStallRunner(
        private val stallOnCall: Int
    ) : PostProcessor.LocalLlmRunner {
        val generateCalls = AtomicInteger(0)
        val loadCalls = AtomicInteger(0)
        private val stallRelease = CountDownLatch(1)

        override fun isAvailable(): Boolean = true

        override fun loadModel(
            modelPath: String?,
            threads: Int,
            contextSize: Int
        ): Boolean {
            loadCalls.incrementAndGet()
            return true
        }

        override fun generate(
            systemPrompt: String?,
            userPrompt: String?,
            maxTokens: Int
        ): String? {
            val call = generateCalls.incrementAndGet()
            if (call == stallOnCall) {
                // Bounded so a route that never cancels cooperatively
                // fails on the delivered text instead of hanging the
                // suite; the request's watchdog resolves it first.
                stallRelease.await(20, TimeUnit.SECONDS)
                return null
            }
            return userPrompt!!.replaceFirstChar { it.uppercaseChar() } + "."
        }

        override fun cancel() {
            stallRelease.countDown()
        }
    }

    private fun runLocal(
        settings: FakeLocalSettings,
        runner: PostProcessor.LocalLlmRunner,
        text: String,
        ctx: DictationContext = DictationContext.EMPTY,
        localTimeoutMs: Long = 5_000L,
        awaitSeconds: Long = 10
    ): String {
        val done = CountDownLatch(1)
        val outcome = AtomicReference<String>()
        PostProcessor(settings, null, null, Any(), runner, localTimeoutMs)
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
        assertTrue(done.await(awaitSeconds, TimeUnit.SECONDS))
        return outcome.get()
    }

    /** A window refinement as the small model does it when it works:
     *  capitalise the opening and close the sentence. */
    private fun refineWindow(window: String): String =
        window.replaceFirstChar { it.uppercaseChar() } + "."

    /** The reading context a window's system prompt carries — the
     *  previous window's text under its label, ahead of the prompt's
     *  closing directive — or null when the prompt carries none (the
     *  first window). The extraction mirrors Pieza A's route runner
     *  in PostProcessorTest. */
    private fun readingContextOf(systemPrompt: String?): String? {
        if (systemPrompt == null) return null
        val label = "Text before cursor: "
        val start = systemPrompt.indexOf(label)
        if (start < 0) return null
        var tail = systemPrompt.substring(start + label.length)
        val directive = tail.lastIndexOf("\n/no_think")
        if (directive >= 0) tail = tail.substring(0, directive)
        return tail.trim().ifEmpty { null }
    }

    /** Non-overlapping occurrences of [needle] in [haystack]. */
    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val at = haystack.indexOf(needle, from)
            if (at < 0) return count
            count++
            from = at + needle.length
        }
    }

    /** [sentences] unpunctuated sentences of ~105 chars each: over
     *  the refinement budget from ~20 up, with no sentence punctuation
     *  anywhere, so the deterministic text and a refinement are always
     *  distinguishable and the echo gate is always in play. */
    private fun longUnpunctuatedDictation(sentences: Int): String =
        (0 until sentences).joinToString(" ") { i ->
            "la frase numero $i del dictado largo contiene palabras " +
                "suficientes para sumar volumen sin ningun signo"
        }

    companion object {
        private const val LONG_VERSE =
            "Cuanto sobre mi frente y solas nubes brillando un punto al sol entre mis " +
                "sueños desfilaron como aves peregrinas de su canto al compás llevando " +
                "el vuelo y al querer enjaularlas yo en palabras del olvido a los montes " +
                "se me fueron por cada uno de estos pobres cantos hijos del alma que con " +
                "ella os dejo cuantos en el primer bajido endeble"
    }
}
