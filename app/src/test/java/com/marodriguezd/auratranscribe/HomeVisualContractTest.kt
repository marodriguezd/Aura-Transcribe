package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for Home's visual contract, in the [RepoSource]
 * pattern of `VisualFoundationContractTest`: the properties no
 * JVM seam can exercise are pinned against the sources. The
 * current Home contract is the approved visual reference
 * (2026-12-24, the maintainer's approval of the AntiGravity
 * spike previews as they are), which supersedes redesign A
 * (2026-12-21) on the ready state: the glass dictation hero and
 * the glass model band replace the filled band and the
 * no-hero rule. The pins the reference does not touch — the
 * amber problem card, the bottom bar, the delete confirmations,
 * the setup dividers — keep their original wording; the
 * runtime-testable presentation model has its own suite
 * (`HomeStatusPresentationTest`).
 */
class HomeVisualContractTest {

    private fun mainSource(relative: String): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/$relative"
    )

    @Test
    fun homeOpensWithItsHeadlineAndTheDictationHero() {
        // The approved reference (2026-12-24) supersedes
        // redesign A's no-hero rule: the screen opens with its
        // name in the headline register over its tagline and
        // the local badge, and the ready state carries the
        // glass dictation hero — the call to dictate in the
        // headline face, both gestures (tap and long press)
        // taking the one door the activity hands in. The
        // DV-era doors and sentences stay out: no start-steps
        // list, no marketing subtitle, and the hero speaks in
        // the headline register, never the state word.
        val source = mainSource("ui/home/HomeScreen.kt")
        assertTrue(source.contains("R.string.home_headline"))
        assertTrue(source.contains("AuraT3Type.ScreenHeadline"))
        assertTrue(source.contains("R.string.home_tagline"))
        assertTrue(source.contains("R.string.home_local_badge"))
        assertTrue(source.contains("private fun DictationHero"))
        assertTrue(source.contains("R.string.home_dictate_cta"))
        assertTrue(source.contains("R.string.home_dictate_hint"))
        assertTrue(source.contains("combinedClickable("))
        assertTrue(source.contains("onDictateClick"))
        assertFalse(source.contains("onStartDictating"))
        assertFalse(source.contains("AuraT3Type.StateWord"))
        assertFalse(source.contains("R.string.welcome_subtitle"))
        assertFalse(source.contains("R.string.home_start_steps"))
        // The DV hero's theme geometry stays out of the theme:
        // the ring's measured constants and its interior brush
        // are gone, while the gradient itself stays — the IME
        // paints its rest surface with it.
        val glass = mainSource("ui/theme/Glass.kt")
        assertFalse(glass.contains("AuraPrimarySurface"))
        val colors = mainSource("ui/theme/Color.kt")
        assertFalse(colors.contains("HeroInteriorBrush"))
        assertTrue(colors.contains("PrimaryGradientStart = Color(0xFFA3D58F)"))
        assertTrue(colors.contains("PrimaryGradientBrush"))
    }

    @Test
    fun readyBandIsTheGlassBandOfTheApprovedReference() {
        // The ready state is one glass band (the approved
        // reference, 2026-12-24 — the filled secondary step of
        // redesign A is superseded): the model chip in its
        // squircle, the model's name with the ready dot over
        // the state sentence, and the lifetime stats as its
        // quiet third line. The band opens Models — the
        // destination the three-click audit found too far —
        // and the stats line keeps its own tap to Insights.
        val source = mainSource("ui/home/HomeScreen.kt")
        val band = source.substringAfter("private fun StatusBand")
            .substringBefore("private fun SetupRow")
        assertTrue(band.contains("AuraGlassSurface("))
        assertFalse(band.contains("flat = true"))
        assertTrue(band.contains("R.drawable.ic_model"))
        assertTrue(band.contains("AuraSquircleChip"))
        assertTrue(band.contains(".clickable(onClick = onModelsClick)"))
        assertTrue(band.contains("R.string.home_band_stats"))
        assertTrue(band.contains(".clickable(onClick = onStatsClick)"))
        assertTrue(band.contains("R.string.home_stats_open_insights"))
        assertTrue(band.contains("Icons.Filled.ChevronRight"))
        // The quick cards ride in the same window: the bubble
        // card with its switch, on the change flow the activity
        // hands in.
        assertTrue(band.contains("private fun QuickCards"))
        assertTrue(band.contains("R.string.home_bubble_card_title"))
        assertTrue(band.contains("Switch(checked = bubbleEnabled"))
    }

    @Test
    fun statusZoneIsDrivenByThePresentationModel() {
        // The zone's blocks come from HomeStatusPresentation (the
        // JVM-tested matrix), never from ad-hoc conditionals in
        // the composable.
        val source = mainSource("ui/home/HomeScreen.kt")
        assertTrue(source.contains("HomeStatusPresentation.blocks(setup, pipeline)"))
        assertTrue(source.contains("HomeStatusBlock.SETUP_CARD"))
        assertTrue(source.contains("HomeStatusBlock.PIPELINE_CARD"))
        assertTrue(source.contains("HomeStatusBlock.STATUS_LINE"))
    }

    @Test
    fun bandTitleIsSingleLineByContract() {
        // The band's title truncates with an ellipsis rather
        // than wrapping, however long a locale runs: the band
        // stays one band tall.
        val source = mainSource("ui/home/HomeScreen.kt")
        val band = source.substringAfter("private fun StatusBand")
            .substringBefore("private fun SetupRow")
        assertTrue(band.contains("maxLines = 1"))
        assertTrue(band.contains("TextOverflow.Ellipsis"))
        assertTrue(band.contains("AuraGlassSurface("))
    }

    @Test
    fun bandHeadsWithTheActiveModelName() {
        // The band's title is the active model's catalogue
        // name, with the state sentence under it; an unknown
        // name degrades the title to the sentence alone. The
        // name rides the pipeline state's modelName, resolved
        // off the UI thread by the activity.
        val source = mainSource("ui/home/HomeScreen.kt")
        val band = source.substringAfter("private fun StatusBand")
            .substringBefore("private fun SetupRow")
        assertTrue(band.contains("pipeline.modelName ?: stringResource(statusRes)"))
        assertTrue(band.contains("pipeline.modelName"))
        val presentation = mainSource("ui/home/HomeStatusPresentation.kt")
        assertTrue(presentation.contains("fun lineText(modelName: String?, statusSentence: String)"))
        assertTrue(presentation.contains("val modelName: String? = null"))
    }

    @Test
    fun amberCardIsTheFlatTertiaryStep() {
        // The failure card is the kit's flat register over the
        // tertiary container — the decided amber at full step,
        // its signal undiluted by the glass strength — with both
        // problem cards (setup, pipeline) routed through it.
        val source = mainSource("ui/home/HomeScreen.kt")
        val card = source.substringAfter("private fun AmberCard")
            .substringBefore("private fun StatusBand")
        assertTrue(card.contains("AuraGlassSurface("))
        assertTrue(card.contains("flat = true"))
        assertTrue(card.contains("tint = MaterialTheme.colorScheme.tertiaryContainer"))
        assertFalse(card.contains("GlassStrength"))
        assertTrue(source.contains("AmberCard(Modifier.padding(bottom = 16.dp))"))
    }

    @Test
    fun historyEntriesAreGlassCardsWithRealDurations() {
        // Entries render as glass cards since the approved
        // visual reference (2026-12-24) superseded the
        // similarity pass's flat step for this family; their
        // duration comes from the stored measurement via the
        // pure formatter — never from invented data — and the
        // day label heads each day group (the reference's HOY /
        // AYER) instead of riding every card's caption.
        val source = mainSource("ui/home/HomeScreen.kt")
        assertTrue(source.contains("private fun HistoryEntryCard"))
        val card = source.substringAfter("private fun HistoryEntryCard")
            .substringBefore("private fun NotesRow")
        assertTrue(card.contains("AuraGlassSurface("))
        assertFalse(card.contains("flat = true"))
        assertTrue(source.contains("visible.groupBy { historyDayLabel(it.timestampMillis) }"))
        assertTrue(source.contains("HomeHistoryFormat.durationText(entry.durationMs)"))
        assertTrue(source.contains("HomeHistoryFormat.glyphFor(surface)"))
        // The glyph chip is the exact squircle, in the span.
        assertTrue(card.contains("AuraSquircleChip"))
    }

    @Test
    fun historySearchIsTheFlatFilledField() {
        // The search field Miguel named: in flow it wears the
        // flat register — a filled field on the card step, no
        // outline and no indicator — over the same query state
        // and hint as the outlined field it replaces.
        val source = mainSource("ui/home/HomeScreen.kt")
        // The window spans the whole field construction: in
        // the call's argument order the placeholder (the hint)
        // precedes the colors block, so the container step
        // and the transparent indicators sit past the anchor.
        val field = source.substringBefore("R.string.home_history_search_hint")
            .takeLast(900) +
            source.substringAfter("R.string.home_history_search_hint").take(900)
        assertTrue(field.contains("TextField("))
        assertFalse(field.contains("OutlinedTextField"))
        assertTrue(
            field.contains(
                "focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,"
            )
        )
        assertFalse(field.contains("surfaceContainerLow"))
        assertTrue(field.contains("Color.Transparent"))
        assertFalse(source.contains("OutlinedTextField"))
    }

    @Test
    fun bottomBarIsTheFloatingGlassWithTheSquircleIndicator() {
        // The bar floats on the kit's glass — on its own circular
        // shape since SIM-3 — and selects with the kit's squircle
        // indicator; the stock NavigationBar and its items are
        // gone from the shell.
        val source = mainSource("ui/components/AuraBottomBar.kt")
        assertTrue(source.contains("AuraGlassSurface("))
        assertTrue(source.contains("AuraSelectedIndicator(selected = isSelected)"))
        assertTrue(source.contains("AuraBarShape"))
        assertFalse(source.contains("NavigationBarItem"))
        val stockBarCall = Regex("(?<![A-Za-z])NavigationBar\\s*\\(")
        assertFalse(stockBarCall.containsMatchIn(source))
    }

    @Test
    fun bottomBarFollowsMountainsGeometry() {
        // The 2026-12-19 alignment pass against Mountain's real
        // bar: the glass tints at surfaceContainerHigh (Mountain's
        // frosted #24282B), and the selected block carries the
        // 24 dp icon over the label inside it, in
        // onPrimaryContainer — the label no longer hangs below a
        // marker in the primary voice. The similarity pass
        // (SIM-3, same day) adds the measured corner and light:
        // the bar's shape is the circular AuraBarShape (Mountain's
        // corner fits a circle at ≈24 dp, not the house
        // squircle), and the bar asks the kit for its own light
        // through the BAR_* alphas — since the frosted-glass
        // reference (spike 2, 2026-12-25) that light is the
        // recipe's matte veil and gradient edge at the quiet end
        // of the reference's bands, re-pinned here from the
        // similarity pass's no-sheen / barely-present-edge values.
        val source = mainSource("ui/components/AuraBottomBar.kt")
        assertTrue(
            source.contains("tint = MaterialTheme.colorScheme.surfaceContainerHigh")
        )
        assertTrue(source.contains("shape = AuraBarShape"))
        assertTrue(source.contains("edgeAlpha = AuraGlass.BAR_EDGE_ALPHA"))
        assertTrue(source.contains("sheenAlpha = AuraGlass.BAR_HIGHLIGHT_ALPHA"))
        val shapes = mainSource("ui/theme/Shapes.kt")
        assertTrue(shapes.contains("val AuraBarShape: Shape = RoundedCornerShape(24.dp)"))
        val glass = mainSource("ui/theme/Glass.kt")
        assertTrue(glass.contains("const val BAR_HIGHLIGHT_ALPHA: Float = 0.09f"))
        assertTrue(glass.contains("const val BAR_EDGE_ALPHA: Float = 0.30f"))
        assertTrue(source.contains("Modifier.size(24.dp)"))
        val blockStart = source.indexOf("AuraSelectedIndicator(selected = isSelected)")
        assertTrue(blockStart >= 0)
        val iconAt = source.indexOf("Icon(", blockStart)
        val labelAt = source.indexOf("Text(", blockStart)
        assertTrue(iconAt > blockStart && labelAt > iconAt)
        assertTrue(
            source.contains("MaterialTheme.colorScheme.onPrimaryContainer")
        )
        assertFalse(source.contains("MaterialTheme.colorScheme.onPrimary)"))
    }

    @Test
    fun bottomBarUnselectedRegisterIsMountainsSampledLiteral() {
        // Miguel's 2026-12-19 decision closing the parked D11
        // delta of the alignment pass: the unselected
        // destinations adopt Mountain's sampled #E2E1EC as a
        // literal house value in the dark scheme — it falls
        // between onSurface and onSurfaceVariant and is neither
        // token, so the bar no longer snaps to the variant role.
        // The light half is the DV-5 L2 derivation (the same
        // midpoint over the light scheme's pair), not a second
        // sample, and the bar picks its half through the theme's
        // scheme flag.
        val colors = mainSource("ui/theme/Color.kt")
        assertTrue(colors.contains("BarUnselectedContentDark = Color(0xFFE2E1EC)"))
        assertTrue(colors.contains("BarUnselectedContentLight = Color(0xFF363D30)"))
        val theme = mainSource("ui/theme/Theme.kt")
        assertTrue(theme.contains("val LocalAuraDarkTheme"))
        assertTrue(theme.contains("LocalAuraDarkTheme provides darkTheme"))
        val bar = mainSource("ui/components/AuraBottomBar.kt")
        assertTrue(bar.contains("LocalAuraDarkTheme.current"))
        assertTrue(bar.contains("BarUnselectedContentDark"))
        assertTrue(bar.contains("BarUnselectedContentLight"))
        assertFalse(bar.contains("MaterialTheme.colorScheme.onSurfaceVariant"))
    }

    @Test
    fun historyDeletesAskFirstThroughTheFrostedDialog() {
        // Miguel's 2026-12-19 order, after the 1.3.4 device
        // pass cost the phone its test history: both history
        // deletes fired on the tap — the entry's trash and
        // the clear action deleted instantly, no confirmation
        // and no undo. The affordances now only raise the
        // confirmation state; the delete callbacks live behind
        // the frosted dialog's confirm action alone, and
        // dismissing the dialog deletes nothing.
        val source = mainSource("ui/home/HomeScreen.kt")
        assertTrue(
            source.contains(
                "var pendingDelete by remember { mutableStateOf<DictationHistory.Entry?>(null) }"
            )
        )
        assertTrue(
            source.contains("var clearConfirmationShown by remember { mutableStateOf(false) }")
        )
        // The trash raises the pending entry; it no longer
        // calls the delete callback itself.
        assertTrue(source.contains("onDelete = { pendingDelete = entry }"))
        assertFalse(source.contains("onDelete = { onDeleteEntry(entry) }"))
        // The clear action raises its confirmation the same
        // way instead of clearing.
        assertTrue(source.contains("AuraTextButton(onClick = { clearConfirmationShown = true })"))
        assertFalse(source.contains("AuraTextButton(onClick = onClearHistory)"))
        // Each delete callback is invoked exactly once in the
        // screen: inside its dialog's confirm action.
        assertTrue(Regex("onDeleteEntry\\(entry\\)").findAll(source).count() == 1)
        assertTrue(Regex("onClearHistory\\(\\)").findAll(source).count() == 1)
        val deleteDialog = source.substringAfter("pendingDelete?.let")
            .substringBefore("if (clearConfirmationShown)")
        assertTrue(deleteDialog.contains("R.string.home_history_delete_title"))
        assertTrue(deleteDialog.contains("R.string.home_history_delete_body"))
        assertTrue(deleteDialog.contains("R.string.home_history_delete"))
        assertTrue(deleteDialog.contains("onDeleteEntry(entry)"))
        // The single delete's way out only clears the state.
        assertTrue(deleteDialog.contains("onDismiss = { pendingDelete = null }"))
        val clearDialog = source.substringAfter("if (clearConfirmationShown)")
            .substringBefore("private fun HistoryDeleteConfirmationDialog")
        assertTrue(clearDialog.contains("R.string.home_history_clear_title"))
        assertTrue(clearDialog.contains("R.string.home_history_clear_body"))
        assertTrue(clearDialog.contains("R.string.home_history_clear"))
        assertTrue(clearDialog.contains("onClearHistory()"))
        // The clear's way out only clears the state too.
        assertTrue(clearDialog.contains("onDismiss = { clearConfirmationShown = false }"))
        // The dialog itself is the house's frosted
        // confirmation: a Compose AlertDialog handing its
        // window to the kit's DIALOG frost, the destructive
        // verb as its confirm action, Cancel as its dismiss.
        val dialog = source.substringAfter("private fun HistoryDeleteConfirmationDialog")
            .substringBefore("private fun SetupCard")
        assertTrue(dialog.contains("AlertDialog("))
        assertTrue(dialog.contains("FrostedDialogWindow()"))
        assertTrue(dialog.contains("onDismissRequest = onDismiss"))
        assertTrue(dialog.contains("AuraTextButton(onClick = onConfirm)"))
        assertTrue(dialog.contains("AuraTextButton(onClick = onDismiss)"))
        assertTrue(dialog.contains("android.R.string.cancel"))
    }

    @Test
    fun setupCardStepsAreSeparatedByTheKitsHairline() {
        // The refinement pass of 2026-12-19 (RF-1): the setup
        // card stacks three sibling step rows with nothing
        // between them; they take the kit's block hairline —
        // the Appearance pattern — between each pair, spanning
        // the card's content width like the original. The
        // card's title and subtitle head the block and take no
        // line above the first row.
        val source = mainSource("ui/home/HomeScreen.kt")
        val card = source.substringAfter("private fun SetupCard")
            .substringBefore("private fun AmberCard")
        assertEquals(
            2,
            Regex("AuraBlockDivider\\(").findAll(card).count(),
        )
        val modelAt = card.indexOf("R.string.setup_step_model")
        val firstLineAt = card.indexOf("AuraBlockDivider()")
        val overlayAt = card.indexOf("R.string.setup_step_overlay")
        val lastLineAt = card.lastIndexOf("AuraBlockDivider()")
        val accessibilityAt = card.indexOf("R.string.setup_step_accessibility")
        assertTrue(modelAt in 0 until firstLineAt)
        assertTrue(firstLineAt in 0 until overlayAt)
        assertTrue(overlayAt in 0 until lastLineAt)
        assertTrue(lastLineAt in 0 until accessibilityAt)
    }

    @Test
    fun statsLiveInTheBandNotInADisplayCounter() {
        // The audit's H2 (2026-12-21): the old stats row set the
        // lifetime count in displaySmall Syne and the numeral
        // clipped in the golden. Redesign A dissolves the row:
        // the count is the band's quiet stats line (words and
        // dictations, body register — the approved reference
        // keeps it as the band's third line), and the auto-fit
        // counter machinery — StatsRow, HomeStatsFit and its
        // floor — is gone with the row it served.
        val source = mainSource("ui/home/HomeScreen.kt")
        assertFalse(source.contains("private fun StatsRow"))
        assertFalse(source.contains("HomeStatsFit"))
        assertFalse(source.contains("R.string.home_stats_words"))
        val presentation = mainSource("ui/home/HomeStatusPresentation.kt")
        assertFalse(presentation.contains("HomeStatsFit"))
    }
}
