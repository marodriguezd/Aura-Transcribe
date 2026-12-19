package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V2 Diccionario (DV-6.2 ·
 * C1 «Dos familias claras»), in the [RepoSource] pattern of
 * `HomeVisualContractTest`: the properties no JVM seam can
 * exercise — the two families' distinct materials, the chip's
 * glyph, the card's arrow, each family's own add action, the
 * four dialogs behind them — are pinned against the sources.
 * The runtime-testable card reading has its own suite
 * (`DictionaryWordPresentationTest`).
 */
class DictionaryVisualContractTest {

    private fun screenSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/dictionary/DictionaryScreen.kt"
    )

    @Test
    fun theTextWallsBreatheOnTheSharedRhythm() {
        // The visual correction pass (2026-12-19): Dictionary is
        // the app's one true wall of text — lead, learning block
        // and two family sections stacked on bare canvas — and
        // its gaps all sat at one density. The screen now states
        // its air in the shared AuraSpacing steps: both sections
        // open at the Xxl chapter break, the lead closes at Xl,
        // the empty states keep their Huge breath, and the old
        // per-screen literals for those breaks are gone. The
        // scale itself carries Mountain's measured steps.
        val source = screenSource()
        assertTrue(
            source.contains(
                "import com.marodriguezd.auratranscribe.ui.theme.AuraSpacing"
            )
        )
        assertTrue(Regex("AuraSpacing\\.Xxl").findAll(source).count() == 2)
        assertTrue(source.contains("bottom = AuraSpacing.Xl"))
        assertTrue(source.contains("top = AuraSpacing.Huge, bottom = AuraSpacing.L"))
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
    fun termsAreGreenGlassChipsWithTheHouseGlyph() {
        // The terms family: kit glass tinted with the primary
        // container, squircle-shaped, carrying the Aura mark.
        // The chips keep the glass on purpose: their register
        // (glass vs tonal) is the maintainer's parked D1
        // question, expressly outside the similarity pass —
        // so the flat mode must NOT appear in the chip. The
        // outline stopped being a capsule in the visual
        // correction pass (2026-12-19): the chip is a
        // clickable, and clickables wear the house squircle.
        val source = screenSource()
        val chip = source.substringAfter("private fun TermChip")
            .substringBefore("private fun CorrectionCard")
        assertTrue(chip.contains("AuraGlassSurface("))
        assertTrue(chip.contains("tint = MaterialTheme.colorScheme.primaryContainer"))
        assertTrue(chip.contains("shape = AuraSquircleSmall"))
        assertFalse(chip.contains("CircleShape"))
        assertTrue(chip.contains("R.drawable.ic_aura_mark"))
        assertTrue(chip.contains("Icons.Filled.Close"))
        assertFalse(chip.contains("flat = true"))
    }

    @Test
    fun correctionsAreFlatCardsWithTheArrow() {
        // The corrections family: flat cards (the similarity
        // pass, 2026-12-19) whose pair shape comes from the
        // JVM-tested presentation model, with the arrow between
        // the two forms.
        val source = screenSource()
        val card = source.substringAfter("private fun CorrectionCard")
            .substringBefore("private fun EntryEditDialog")
        assertTrue(card.contains("AuraGlassSurface("))
        assertTrue(card.contains("flat = true"))
        assertTrue(card.contains("DictionaryWordPresentation.cardFor(line)"))
        assertTrue(card.contains("Icons.AutoMirrored.Filled.ArrowForward"))
        assertTrue(card.contains("DictionaryWordCard.Pair"))
        assertTrue(card.contains("DictionaryWordCard.Single"))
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
        assertTrue(field.contains("surfaceContainerLow"))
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
    fun candidateRowsAreSeparatedByTheKitsHairline() {
        // The refinement pass of 2026-12-19 (RF-1): the
        // learned candidates are sibling rows stacked directly
        // under their section header — a word with its accept
        // and discard actions, row after row with nothing
        // between them, one of the blocks the maintainer
        // named. Every candidate after the first now takes
        // the kit's block hairline above it (the Appearance
        // pattern), spanning the list's content width. The
        // families below take none: the corrections are
        // separate cards and the terms are chips, each already
        // its own container.
        val source = screenSource()
        val candidates = source
            .substringAfter("itemsIndexed(state.candidates")
            .substringBefore("DictionarySectionHeader(")
        assertTrue(candidates.contains("if (index > 0)"))
        assertTrue(candidates.contains("AuraBlockDivider()"))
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
