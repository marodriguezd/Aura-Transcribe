package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the Dictionary screen's visual contract,
 * in the [RepoSource] pattern of `HomeVisualContractTest`: the
 * properties no JVM seam can exercise are pinned against the
 * sources. The current contract is redesign A (2026-12-21, the
 * maintainer's choice over the rendered prototypes): the
 * dictionary first — the pending candidate as the screen's one
 * filled card, the two families under one header grammar, the
 * words as rows, auto-learn as a compact row at the foot, and
 * no lead paragraph. The pins that survive from the visual
 * phase keep their wording where the property survives. The
 * runtime-testable card reading has its own suite
 * (`DictionaryWordPresentationTest`).
 */
class DictionaryVisualContractTest {

    private fun screenSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/dictionary/DictionaryScreen.kt"
    )

    @Test
fun theScreenBreathesOnTheSharedRhythmWithoutTheLeadWall() {
        // The shared AuraSpacing rhythm survives redesign A:
        // both sections still open at the Xxl chapter break and
        // the empty states keep their Huge breath. What A cut
        // is the text itself: the five-line lead paragraph and
        // the auto-learn treatise no longer stand between the
        // headline and the content (audit D0) — the screen
        // opens with the dictionary, and auto-learn is one
        // line at the foot.
        val source = screenSource()
        assertTrue(
            source.contains(
                "import com.marodriguezd.auratranscribe.ui.theme.AuraSpacing"
            )
        )
        assertTrue(Regex("AuraSpacing\\.Xxl").findAll(source).count() == 3)
        assertTrue(source.contains("top = AuraSpacing.Huge, bottom = AuraSpacing.L"))
        assertFalse(source.contains("R.string.cw_subtitle"))
        assertFalse(source.contains("R.string.cw_auto_learn_desc"))
        assertFalse(source.contains("R.string.cw_terms_subtitle"))
        assertTrue(source.contains("R.string.cw_auto_learn_line"))
        assertTrue(source.contains("R.string.cw_candidate_card_line"))
        assertFalse(source.contains("top = 24.dp"))
        assertFalse(source.contains("top = 48.dp"))
        val spacing = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/ui/theme/Spacing.kt"
        )
        assertTrue(spacing.contains("val M: Dp = 12.dp"))
        assertTrue(spacing.contains("val Xxl: Dp = 32.dp"))
        assertTrue(spacing.contains("val Huge: Dp = 48.dp"))
    }

    @Test
    fun theHeadlineUsesTheT3ScreenRegister() {
        val source = screenSource()
        assertTrue(source.contains("AuraT3Type.ScreenHeadline"))
        assertTrue(source.contains("R.string.nav_dictionary"))
    }

    @Test
fun termsAreQuietChipsWithTheHouseGlyph() {
        // The terms family: the kit's monolith on the quiet step that
        // reads, squircle-shaped, carrying the Aura mark.
        // Redesign A (2026-12-21) supersedes the D1 tonal
        // register for this screen: the primaryContainer fill
        // belongs to the candidate card alone, so the chip
        // paints its content in the plain on-surface tone over
        // surfaceContainer. The outline stopped being a
        // capsule in the visual correction pass (2026-12-19):
        // the chip is a clickable, and clickables wear the
        // house squircle.
        val source = screenSource()
        val chip = source.substringAfter("private fun TermChip")
            .substringBefore("private fun CorrectionRow")
        assertTrue(chip.contains("AuraSurface("))
        assertTrue(chip.contains("containerColor = MaterialTheme.colorScheme.surfaceContainer"))
        assertFalse(chip.contains("primaryContainer"))
        assertTrue(chip.contains("shape = AuraSquircleChip"))
        assertFalse(chip.contains("CircleShape"))
        assertTrue(chip.contains("R.drawable.ic_aura_mark"))
        assertTrue(chip.contains("Icons.Filled.Close"))
        assertFalse(chip.contains("MonolithFlow"))
    }

    @Test
fun correctionsAreRowsWithTheArrowClosedByTheHairline() {
        // The corrections family (redesign A): rows, not cards
        // — the pair shape still comes from the JVM-tested
        // presentation model, with the arrow between the two
        // forms, and the kit's block hairline closes each row.
        val source = screenSource()
        val row = source.substringAfter("private fun CorrectionRow")
            .substringBefore("private fun EntryEditDialog")
        assertFalse(row.contains("AuraGlassSurface("))
        assertTrue(row.contains("DictionaryWordPresentation.cardFor(line)"))
        assertTrue(row.contains("Icons.AutoMirrored.Filled.ArrowForward"))
        assertTrue(row.contains("DictionaryWordCard.Pair"))
        assertTrue(row.contains("DictionaryWordCard.Single"))
        assertTrue(row.contains("AuraBlockDivider()"))
    }

    @Test
    fun correctionsSearchIsTheFlatFilledField() {
        // The corrections search wears the flat register like
        // Home's: a filled field on the card step, no outline
        // and no indicator. The dialogs' fields are modal
        // furniture and keep their outline — the screen still
        // names OutlinedTextField for them.
        val source = screenSource()
        // The window spans the whole field construction: in
        // the call's argument order the placeholder (the hint)
        // precedes the colors block, so the container step
        // and the transparent indicators sit past the anchor.
        val field = source.substringBefore("R.string.cw_search_hint")
            .takeLast(900) +
            source.substringAfter("R.string.cw_search_hint").take(900)
        assertTrue(field.contains("TextField("))
        assertFalse(field.contains("OutlinedTextField"))
        assertTrue(
            field.contains(
                "focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,"
            )
        )
        assertFalse(field.contains("surfaceContainerLow"))
        assertTrue(field.contains("Color.Transparent"))
        // The outline is Home's field's 16 dp rounded corner,
        // not the 50% capsule (the visual correction pass,
        // 2026-12-19): the two sibling search fields are the
        // same furniture.
        assertTrue(field.contains("RoundedCornerShape(16.dp)"))
        assertFalse(field.contains("RoundedCornerShape(50)"))
        assertTrue(source.contains("OutlinedTextField"))
    }

    @Test
fun candidatesAreFilledCardsAheadOfTheFamilies() {
        // Redesign A: the learned candidates lead the screen —
        // each one a filled primaryContainer card (the screen's
        // one spent register) rendered before the terms family
        // opens, with its accept and discard actions on the
        // card. The hairline count of the whole screen is the
        // correction rows' one call site.
        val source = screenSource()
        assertTrue(source.contains("private fun CandidateCard"))
        val card = source.substringAfter("private fun CandidateCard")
            .substringBefore("private fun TermsFlow")
        assertTrue(card.contains("containerColor = MaterialTheme.colorScheme.primaryContainer"))
        assertTrue(card.contains("R.string.cw_candidates_title"))
        assertTrue(card.contains("R.string.cw_candidate_card_line"))
        val candidatesAt = source.indexOf("itemsIndexed(state.candidates")
        val termsAt = source.indexOf("R.string.cw_terms_title")
        assertTrue(candidatesAt in 0 until termsAt)
        assertEquals(
            1,
            Regex("AuraBlockDivider\\(").findAll(source).count(),
        )
    }

    @Test
    fun eachFamilyHasItsOwnHeaderAndAddAction() {
        // Two named sections; the terms add opens the term
        // editor, the corrections add opens the word editor, each
        // under its family's own spoken label.
        val source = screenSource()
        assertTrue(source.contains("R.string.cw_terms_title"))
        assertTrue(source.contains("R.string.cw_corrections_title"))
        assertTrue(source.contains("R.string.cw_terms_add"))
        assertTrue(source.contains("R.string.cw_add_word"))
        assertTrue(source.contains("DictionaryDialog.TermEdit(null)"))
        assertTrue(source.contains("DictionaryDialog.WordEdit(null)"))
    }

    @Test
    fun allFourDialogsStillBackTheFamilies() {
        // Behaviour parity: add/edit/delete for both stores runs
        // through the same four dialogs as before the re-skin.
        val source = screenSource()
        assertTrue(source.contains("is DictionaryDialog.WordEdit ->"))
        assertTrue(source.contains("is DictionaryDialog.WordDelete ->"))
        assertTrue(source.contains("is DictionaryDialog.TermEdit ->"))
        assertTrue(source.contains("is DictionaryDialog.TermDelete ->"))
        assertTrue(source.contains("onSaveWord(current.existing, typed)"))
        assertTrue(source.contains("onSaveTerm(current.existing, typed)"))
        assertTrue(source.contains("onDeleteWord(current.word)"))
        assertTrue(source.contains("onDeleteTerm(current.term)"))
    }

    @Test
    fun theSearchStillFiltersTheWordsOnly() {
        val source = screenSource()
        assertTrue(source.contains("filterWords(state.words, query)"))
        assertTrue(source.contains("R.string.cw_search_hint"))
    }

    @Test
    fun theOldRowGrammarIsGone() {
        // No stock Material surface anywhere in the screen (the
        // kit's glass is the only surface), no divider rows, no
        // round header add button.
        val source = screenSource()
        val stockSurfaceCall = Regex("(?<![A-Za-z])Surface\\s*\\(")
        assertFalse(stockSurfaceCall.containsMatchIn(source))
        assertFalse(source.contains("HorizontalDivider"))
        assertFalse(source.contains("FilledIconButton"))
        assertFalse(source.contains("EntryRow"))
    }
}
