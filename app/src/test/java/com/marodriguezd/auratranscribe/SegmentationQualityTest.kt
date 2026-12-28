package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The F2-P3 battery (2026-12-28): segmentation quality. The shared
 * divider's natural-boundary cuts, the symbolic seam stitch in the
 * segmented join, and the cursor tail's delivery on the template
 * prompt branch (E1). The fixtures pin behaviour the device pass of
 * 27 Dec measured: a seam delivered as «…pobres. cantos míos…» —
 * a sentence close followed by a lowercase initial across the join.
 */
class SegmentationQualityTest {

    // The divider: natural boundaries

    @Test
    fun dividerCutsAtTheSentenceEndInsteadOfMidSentence() {
        val first = sentenceOf(110)
        val second = sentenceOf(110)
        // The bare word count would cut 158 characters in, mid-way
        // through the second sentence; the boundary preference cuts
        // exactly at the first sentence's close.
        assertEquals(
            listOf(first, second),
            NeuroSymbolicHarness.splitIntoRetrySegments("$first $second")
        )
    }

    @Test
    fun dividerFallsBackToTheClauseWhenNoSentenceEndQualifies() {
        // The only sentence end inside the first window sits at 74
        // characters — below half the window — so it does not
        // qualify; the cut falls back to the last clause mark that
        // does, after «trimestre,», instead of the count's dangling
        // «trimestre, con».
        val segments = NeuroSymbolicHarness.splitIntoRetrySegments(PROSE)
        assertEquals(2, segments.size)
        assertTrue(segments[0].endsWith("trimestre,"))
        assertTrue(segments[1].startsWith("con fechas concretas"))
        assertEquals(PROSE, segments.joinToString(" "))
        for (segment in segments) {
            assertTrue(
                segment.length <=
                    NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS
            )
        }
    }

    @Test
    fun dividerIgnoresASentenceEndBelowHalfTheWindow() {
        // A 39-character sentence followed by unpunctuated verse:
        // its close sits below half the window, so no boundary
        // qualifies and the cut stays where the word count puts it —
        // well past the early close.
        val text = "El perro ladra muy fuerte en el patio. " +
            "cuanto sobre mi frente y solas nubes brillando un punto al sol " +
            "entre mis sueños desfilaron como aves peregrinas de su canto " +
            "al compás llevando el vuelo y al querer enjaularlas yo en " +
            "palabras del olvido a los montes se me fueron"
        val segments = NeuroSymbolicHarness.splitIntoRetrySegments(text)
        assertTrue(segments.size >= 2)
        assertTrue(segments[0].length > 120)
        assertFalse(segments[0].endsWith("patio."))
        assertEquals(text, segments.joinToString(" "))
    }

    @Test
    fun dividerFallsBackToWordCutsOnUnpunctuatedVerse() {
        // Clip1 carries no boundary at all: the declared behaviour
        // is the count-only cut, byte for byte the one the divider
        // has always made on this text.
        val segments = NeuroSymbolicHarness.splitIntoRetrySegments(CLIP1)
        assertEquals(3, segments.size)
        assertTrue(segments[0].endsWith("y al"))
        assertTrue(segments[1].startsWith("querer enjaularlas"))
        assertEquals("primer bajido endeble", segments[2])
        assertEquals(CLIP1, segments.joinToString(" "))
    }

    @Test
    fun dividerReadsCjkSentenceEnds() {
        val phrase = "明".repeat(54) + "。"
        val text = "$phrase $phrase $phrase $phrase"
        // Each phrase is one spaceless word of 55 characters; two
        // fill a window to 111, and the cut lands after the second
        // phrase's 。 — the first phrase's close, at 55, is below
        // half the window and does not qualify on its own.
        assertEquals(
            listOf("$phrase $phrase", "$phrase $phrase"),
            NeuroSymbolicHarness.splitIntoRetrySegments(text)
        )
    }

    // The join: the seam stitch

    @Test
    fun seamCapitalisesTheInitialAfterADeliveredClose() {
        // The literal clip2 seam from the 27 Dec device pass.
        assertEquals(
            "por cada uno de estos pobres. Cantos míos hijos del alma",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf(
                    "por cada uno de estos pobres.",
                    "cantos míos hijos del alma"
                )
            )
        )
    }

    @Test
    fun seamStaysSilentWithoutADeliveredClose() {
        // No close on the previous piece: nothing is touched — the
        // pass never invents the punctuation that would license a
        // capital.
        assertEquals(
            "por cada uno de estos pobres cantos míos",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf("por cada uno de estos pobres", "cantos míos")
            )
        )
        // A comma is a clause mark, not a close.
        assertEquals(
            "llegó tarde, como siempre",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf("llegó tarde,", "como siempre")
            )
        )
    }

    @Test
    fun seamFiresAfterQuestionExclamationAndCjkCloses() {
        assertEquals(
            "¿Vienes mañana? Trae el pan",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf("¿Vienes mañana?", "trae el pan")
            )
        )
        assertEquals(
            "¡Qué bien! Lo celebramos",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf("¡Qué bien!", "lo celebramos")
            )
        )
        assertEquals(
            "明日は晴れる。 Salimos temprano",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf("明日は晴れる。", "salimos temprano")
            )
        )
    }

    @Test
    fun seamNeverTouchesAProtectedInitial() {
        // An email at the seam: capitalising it would corrupt the
        // address.
        assertEquals(
            "Lo dejé escrito en el correo. migueadali@gmail.com es la dirección",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf(
                    "Lo dejé escrito en el correo.",
                    "migueadali@gmail.com es la dirección"
                )
            )
        )
        // A kebab-case identifier.
        assertEquals(
            "Se llama como el repo. aura-transcribe es la app",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf("Se llama como el repo.", "aura-transcribe es la app")
            )
        )
    }

    @Test
    fun seamNeverTouchesABrandInitial() {
        assertEquals(
            "Lo anunció ayer. iPhone es el dispositivo",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf("Lo anunció ayer.", "iPhone es el dispositivo")
            )
        )
    }

    @Test
    fun seamNeverTouchesASplitAbbreviation() {
        // An abbreviation split across the seam: the second half
        // («m.») is a single letter closed by a period, not a
        // sentence start — capitalising it would corrupt «p. m.».
        assertEquals(
            "Salimos a las 5 p. m. tomamos el tren",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf("Salimos a las 5 p.", "m. tomamos el tren")
            )
        )
    }

    @Test
    fun seamNeverFiresInTheCasualStyle() {
        // Muy casual writes without closes: with no delivered close
        // anywhere, the join is the plain concatenation.
        assertEquals(
            "hola qué tal todo bien nos vemos mañana en el parque",
            NeuroSymbolicHarness.joinRefinedSegments(
                listOf(
                    "hola qué tal todo bien",
                    "nos vemos mañana en el parque"
                )
            )
        )
    }

    @Test
    fun joinSkipsEmptyPiecesAndHandlesDegenerateLists() {
        assertEquals("", NeuroSymbolicHarness.joinRefinedSegments(emptyList()))
        assertEquals(
            "solo esto",
            NeuroSymbolicHarness.joinRefinedSegments(listOf("solo esto"))
        )
        // An empty middle piece leaves no double space, and the
        // seam still reads across it.
        assertEquals(
            "uno. Dos",
            NeuroSymbolicHarness.joinRefinedSegments(listOf("uno.", "", "dos"))
        )
    }

    // The prompt assembly: the cursor tail on both branches (E1)

    @Test
    fun templateBranchDeliversTheTailWhenTheBodyHasNoSlot() {
        // A preset-style body: it carries ${output} but no
        // ${text_before} — the shape of every shipped preset. Before
        // E1 the tail silently never reached this prompt.
        val prompt = NeuroSymbolicHarness.buildLocalPrompt(
            "Corrige el texto: \${output}", false, "hola mundo",
            DictationContext.of(null, "el usuario ya escribió esto", null),
            false
        )
        assertTrue(
            prompt.systemPrompt.contains(
                "Text before cursor: el usuario ya escribió esto"
            )
        )
        assertEquals(
            1, occurrences(prompt.systemPrompt, "el usuario ya escribió esto")
        )
        // The transcript still travels as the fixed instruction.
        assertEquals(
            NeuroSymbolicHarness.INJECTED_USER_INSTRUCTION, prompt.userPrompt
        )
    }

    @Test
    fun templateBranchWithASlotDeliversTheTailExactlyOnce() {
        // A body that places the tail itself: E1 must not append a
        // second copy under the label.
        val prompt = NeuroSymbolicHarness.buildLocalPrompt(
            "Contexto previo: \${text_before}\nTexto: \${output}",
            false, "hola mundo",
            DictationContext.of(null, "el usuario ya escribió esto", null),
            false
        )
        assertEquals(
            1, occurrences(prompt.systemPrompt, "el usuario ya escribió esto")
        )
        assertFalse(prompt.systemPrompt.contains("Text before cursor:"))
    }

    @Test
    fun templateBranchWithoutTailContextAppendsNothing() {
        val prompt = NeuroSymbolicHarness.buildLocalPrompt(
            "Corrige el texto: \${output}", false, "hola mundo",
            DictationContext.EMPTY, false
        )
        assertFalse(prompt.systemPrompt.contains("Text before cursor"))
    }

    @Test
    fun compactBranchDeliversTheTailUnderTheSameLabel() {
        // The route the tail has always travelled, pinned so the
        // two branches cannot drift apart in format.
        val prompt = NeuroSymbolicHarness.buildLocalPrompt(
            null, true, "hola mundo",
            DictationContext.of(null, "el usuario ya escribió esto", null),
            false
        )
        assertTrue(
            prompt.systemPrompt.contains(
                "Text before cursor: el usuario ya escribió esto"
            )
        )
        assertEquals("hola mundo", prompt.userPrompt)
    }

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

    /** A sentence of exactly [totalChars] characters: «palabra»
     *  repeated, closed by a final short word carrying the period. */
    private fun sentenceOf(totalChars: Int): String {
        val sb = StringBuilder()
        while (sb.length < totalChars - 8) sb.append("palabra ")
        val remaining = totalChars - sb.length
        sb.append("x".repeat(remaining - 1)).append('.')
        return sb.toString()
    }

    private companion object {
        /** The clip1 fixture, shared with [UnpunctuatedEchoTest]:
         *  335 characters of verse with no punctuation at all. */
        const val CLIP1: String =
            "Cuanto sobre mi frente y solas nubes brillando un punto al sol " +
                "entre mis sueños desfilaron como aves peregrinas de su canto " +
                "al compás llevando el vuelo y al querer enjaularlas yo en " +
                "palabras del olvido a los montes se me fueron por cada uno de " +
                "estos pobres cantos hijos del alma que con ella os dejo " +
                "cuantos en el primer bajido endeble"

        /** Punctuated prose with known boundaries: a sentence end
         *  below half the window (74), then a comma clause mark that
         *  qualifies (153). */
        const val PROSE: String =
            "El comité aprobó el presupuesto anual sin ninguna objeción " +
                "de los socios. La directora presentó después el calendario " +
                "de obras para el próximo trimestre, con fechas concretas y " +
                "responsables asignados a cada fase del proyecto. Todos " +
                "aceptaron el plan."
    }
}
