package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The approved Spanish style table (Miguel, 2026-12-28:
 * «Estilos de Aura en español — reglas y casos de prueba») pinned
 * as a battery. The 20 cases below are the table's own, verbatim —
 * input and expected output (the table's «dicho como pregunta /
 * exclamación» notes are prosody, not text, and the *(línea nueva)*
 * of M4 is the line break in its expected output). Around the data,
 * the assertions fix each rule where it lives: the opening-mark
 * behaviour of the four Spanish style clauses, the Casual ruling
 * that a long narrative statement counts as a document for the
 * final point, and the Very casual register example rewritten to
 * the table. A case that stops matching its rule fails here, not
 * in a user's dictation.
 */
class SpanishStyleTableTest {

    private data class Case(
        val id: String,
        val profileId: String,
        val input: String,
        val expected: String,
    )

    private val cases = listOf(
        // Formal: full pairs, every sentence closed, even the last.
        Case("F1", PromptProfiles.FORMAL_ID,
            "quiero ir el jueves",
            "Quiero ir el jueves."),
        Case("F2", PromptProfiles.FORMAL_ID,
            "puedes enviarme el informe hoy",
            "¿Puedes enviarme el informe hoy?"),
        Case("F3", PromptProfiles.FORMAL_ID,
            "qué buena noticia",
            "¡Qué buena noticia!"),
        Case("F4", PromptProfiles.FORMAL_ID,
            "la reunión se mueve al viernes además hay que avisar a contabilidad",
            "La reunión se mueve al viernes. Además, hay que avisar a Contabilidad."),
        Case("F5", PromptProfiles.FORMAL_ID,
            "estimado señor herrera le escribo por la factura de noviembre",
            "Estimado señor Herrera: le escribo por la factura de noviembre."),
        // Casual: light punctuation, no final point on a short
        // statement, full pairs, the point back on a long narrative.
        Case("C1", PromptProfiles.CASUAL_ID,
            "llego a las ocho y media",
            "Llego a las ocho y media"),
        Case("C2", PromptProfiles.CASUAL_ID,
            "vale nos vemos mañana en la puerta",
            "Vale, nos vemos mañana en la puerta"),
        Case("C3", PromptProfiles.CASUAL_ID,
            "puedes traerme el cargador",
            "¿Puedes traerme el cargador?"),
        Case("C4", PromptProfiles.CASUAL_ID,
            "primero fuimos al mercado luego cocinamos la pasta y al final " +
                "vimos una peli en el sofá",
            "Primero fuimos al mercado, luego cocinamos la pasta y al final " +
                "vimos una peli en el sofá."),
        Case("C5", PromptProfiles.CASUAL_ID,
            "qué bien que ya estés aquí",
            "¡Qué bien que ya estés aquí!"),
        // Muy casual: chat typing — no capitals, no final point
        // ever, no opening marks, names keep their spelling.
        Case("M1", PromptProfiles.VERY_CASUAL_ID,
            "tío ayer me quedé hasta las tres con el monster hunter",
            "tío ayer me quedé hasta las 3 con el Monster Hunter"),
        Case("M2", PromptProfiles.VERY_CASUAL_ID,
            "vienes mañana o qué",
            "vienes mañana o qué?"),
        Case("M3", PromptProfiles.VERY_CASUAL_ID,
            "no me lo puedo creer",
            "no me lo puedo creer!"),
        Case("M4", PromptProfiles.VERY_CASUAL_ID,
            "estoy en el súper compro leche y luego voy a por clara",
            "estoy en el súper compro leche\ny luego voy a por Clara"),
        Case("M5", PromptProfiles.VERY_CASUAL_ID,
            "pásame el pdf de sotec cuando puedas",
            "pásame el PDF de SOTEC cuando puedas"),
        // Excited!: enthusiasm in the punctuation, one exclamation
        // per sentence at most, calm statements keep their point.
        Case("E1", PromptProfiles.EXCITED_ID,
            "hemos conseguido la subvención",
            "¡Hemos conseguido la subvención!"),
        Case("E2", PromptProfiles.EXCITED_ID,
            "el informe está en la carpeta compartida",
            "El informe está en la carpeta compartida."),
        Case("E3", PromptProfiles.EXCITED_ID,
            "vienes a celebrarlo el viernes",
            "¿Vienes a celebrarlo el viernes?"),
        Case("E4", PromptProfiles.EXCITED_ID,
            "aprobé el examen y además con nota",
            "¡Aprobé el examen! ¡Y además con nota!"),
        Case("E5", PromptProfiles.EXCITED_ID,
            "es increíble",
            "¡Es increíble!"),
    )

    private fun case(id: String): Case = cases.first { it.id == id }

    private fun delta(profileId: String): String =
        LocalizedRefinementPrompts.styleDelta("es", profileId)!!

    // The battery itself: 20 cases, table order, five per style.

    @Test
    fun theBatteryCarriesTheTwentyCasesOfTheTableInOrder() {
        assertEquals(
            listOf(
                "F1", "F2", "F3", "F4", "F5",
                "C1", "C2", "C3", "C4", "C5",
                "M1", "M2", "M3", "M4", "M5",
                "E1", "E2", "E3", "E4", "E5",
            ),
            cases.map { it.id },
        )
        for (profileId in listOf(
            PromptProfiles.FORMAL_ID, PromptProfiles.CASUAL_ID,
            PromptProfiles.VERY_CASUAL_ID, PromptProfiles.EXCITED_ID,
        )) {
            assertEquals(5, cases.count { it.profileId == profileId })
        }
    }

    // The clauses state the table's opening-mark rules expressly.

    @Test
    fun formalClauseStatesTheFullOpeningPairs() {
        val delta = delta(PromptProfiles.FORMAL_ID)
        assertTrue(delta.contains("(¿…?)"))
        assertTrue(delta.contains("(¡…!)"))
        // Every sentence closed, the last and the short message too.
        assertTrue(delta.contains("incluida la última del dictado"))
    }

    @Test
    fun casualClauseStatesThePairsAndTheLongNarrativePoint() {
        val delta = delta(PromptProfiles.CASUAL_ID)
        assertTrue(delta.contains("(¿…? e ¡…!)"))
        assertTrue(
            delta.contains("sin punto final si todo el dictado es una afirmación de una o dos frases"))
        assertTrue(delta.contains("tres o más frases"))
        // Miguel's ruling on C4: a long narrative counts as a
        // document for the final point, even as a single sentence.
        assertTrue(delta.contains("un relato largo cuenta como documento"))
    }

    @Test
    fun veryCasualClauseSuppressesOpeningMarks() {
        val delta = delta(PromptProfiles.VERY_CASUAL_ID)
        assertTrue(delta.contains("sin signos de apertura"))
        assertTrue(delta.contains("la pregunta lleva solo el signo de cierre ?"))
        assertTrue(delta.contains("la exclamación solo el !"))
        // The clause practises what it states: no opening mark
        // appears anywhere in it.
        assertFalse(delta.contains('¿'))
        assertFalse(delta.contains('¡'))
        assertTrue(delta.contains("sin punto final"))
    }

    @Test
    fun excitedClauseStatesThePairsAndTheSingleExclamation() {
        val delta = delta(PromptProfiles.EXCITED_ID)
        assertTrue(delta.contains("(¡…!)"))
        assertTrue(delta.contains("(¿…?)"))
        assertTrue(delta.contains("nunca amontones exclamaciones"))
        assertTrue(delta.contains("nunca escribas palabras enteras en mayúsculas"))
    }

    @Test
    fun everySpanishClauseKeepsTheNeverWordingInvariant() {
        for (profileId in listOf(
            PromptProfiles.FORMAL_ID, PromptProfiles.CASUAL_ID,
            PromptProfiles.VERY_CASUAL_ID, PromptProfiles.EXCITED_ID,
        )) {
            assertTrue(
                "invariant closer missing for $profileId",
                delta(profileId).contains(
                    "Este estilo cambia solo las mayúsculas, los espacios " +
                        "y la puntuación, nunca la redacción."),
            )
        }
    }

    // The cases' expected outputs obey the rules mechanically.

    @Test
    fun formalCasesCloseEverySentence() {
        for (c in cases.filter { it.profileId == PromptProfiles.FORMAL_ID }) {
            assertTrue(
                "${c.id} must close its sentence",
                c.expected.last() in ".?!",
            )
        }
        assertTrue(case("F2").expected.startsWith("¿"))
        assertTrue(case("F2").expected.endsWith("?"))
        assertTrue(case("F3").expected.startsWith("¡"))
        assertTrue(case("F3").expected.endsWith("!"))
    }

    @Test
    fun casualCasesKeepThePointOffShortStatementsOnly() {
        assertFalse(case("C1").expected.endsWith("."))
        assertFalse(case("C2").expected.endsWith("."))
        assertTrue(case("C3").expected.startsWith("¿"))
        assertTrue(case("C3").expected.endsWith("?"))
        assertTrue(case("C5").expected.startsWith("¡"))
        assertTrue(case("C5").expected.endsWith("!"))
        // C4: the long narrative carries its final point.
        assertTrue(case("C4").expected.endsWith("."))
    }

    @Test
    fun veryCasualCasesTypeLikeAChat() {
        for (c in cases.filter { it.profileId == PromptProfiles.VERY_CASUAL_ID }) {
            assertFalse("${c.id} carries an opening mark", c.expected.contains('¿'))
            assertFalse("${c.id} carries an opening mark", c.expected.contains('¡'))
            assertFalse("${c.id} carries a period", c.expected.contains('.'))
            assertTrue(
                "${c.id} must start lowercase",
                c.expected.first().isLowerCase(),
            )
        }
        // Names and products keep their spelling (M1, M4, M5).
        assertTrue(case("M1").expected.contains("con el Monster Hunter"))
        assertTrue(case("M1").expected.contains("hasta las 3"))
        assertTrue(case("M4").expected.contains("\n"))
        assertTrue(case("M4").expected.contains("voy a por Clara"))
        assertTrue(case("M5").expected.contains("el PDF de SOTEC"))
    }

    @Test
    fun excitedCasesNeverStackExclamations() {
        for (c in cases) {
            assertFalse("${c.id} stacks exclamations", c.expected.contains("!!"))
        }
        for (id in listOf("E1", "E4", "E5")) {
            assertTrue(case(id).expected.startsWith("¡"))
            assertTrue(case(id).expected.endsWith("!"))
        }
        // E2 is the calm statement: it keeps its point.
        assertTrue(case("E2").expected.endsWith("."))
        assertTrue(case("E3").expected.startsWith("¿"))
        assertTrue(case("E3").expected.endsWith("?"))
    }

    // The Very casual register example, rewritten to the table:
    // same dictated input, output with the name's spelling kept,
    // no periods, split into chat lines at the pause.

    @Test
    fun veryCasualRegisterExampleMatchesTheTable() {
        val body = LocalizedRefinementPrompts.presetBody(
            "es", PromptProfiles.VERY_CASUAL_ID)!!
        val register = body.substring(body.indexOf("**Ejemplo del registro:**"))
        val output = register.substringAfter("Salida: «").substringBefore("»")
        assertEquals(
            "tío ayer me quedé hasta las 3 de la mañana con el " +
                "Monster Hunter y el bicho de hielo me reventó como 4 veces\n" +
                "o sea que ni con la armadura buena aguanto 2 golpes seguidos",
            output,
        )
        assertFalse(output.contains("monster hunter"))
        assertFalse(output.contains('.'))
    }
}
