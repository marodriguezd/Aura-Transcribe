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
 * spike previews as they are) as re-seated on the Verdigrís
 * Acústico language by wave 4 (§3.2): the dictation hero with
 * its acoustic chamber, the Ruta B mini-bubble, the amber ring
 * and the destructive dialog register. The pins the design does
 * not touch — the bottom bar, the setup dividers — keep their
 * original wording; the runtime-testable presentation model has
 * its own suite (`HomeStatusPresentationTest`).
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
        // dictation hero — the call to dictate in the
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
        // are gone. The gradient the hero once shared with the
        // IME's rest surface is gone too since wave 5: the IME
        // tile — its last consumer — moved to the acoustic
        // chamber (§3.19), and the tokens retired with it (the
        // absence is pinned in ImeVisualContractTest).
        val colors = mainSource("ui/theme/Color.kt")
        assertFalse(colors.contains("HeroInteriorBrush"))
        assertFalse(colors.contains("PrimaryGradientBrush"))
    }

    @Test
    fun readyBandIsTheMonolithBandOfTheApprovedReference() {
        // The ready state is one monolith band (the approved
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
        assertTrue(band.contains("AuraSurface("))
        assertFalse(band.contains("MonolithFlow"))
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
        assertTrue(band.contains("AuraSurface("))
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
    fun amberCardIsTheFlowTertiaryStep() {
        // The failure card is the kit's flow tier over the
        // tertiary container — the decided amber at full step,
        // its signal undiluted — with both
        // problem cards (setup, pipeline) routed through it.
        // Since wave 4 it also wears its own hairline (§3.2):
        // the §2.2 amber gradient, passed to the surface as its
        // border override in place of the tier's neutral ring.
        val source = mainSource("ui/home/HomeScreen.kt")
        val card = source.substringAfter("private fun AmberCard")
            .substringBefore("private fun StatusBand")
        assertTrue(card.contains("AuraSurface("))
        assertTrue(card.contains("tier = AuraSurfaceTier.MonolithFlow"))
        assertTrue(card.contains("containerColor = MaterialTheme.colorScheme.tertiaryContainer"))
        assertTrue(card.contains("borderBrush = Brush.verticalGradient("))
        assertTrue(card.contains("AuraDesignTokens.Amber"))
        assertFalse(card.contains("GlassStrength"))
        assertTrue(source.contains("AmberCard(Modifier.padding(bottom = 16.dp))"))
    }

    @Test
    fun waveFourSeatsTheBadgeTheChamberAndTheMiniBubble() {
        // §3.2's wave-4 seats, pinned where the JVM cannot
        // render: the local badge on the status-pill surface in
        // the badge squircle with secondary content; the hero's
        // centre tile as the acoustic chamber at the design's
        // measures (116 dp seat, hero shapes, the mark at
        // 56 dp in the mark green); the bubble quick card's
        // mini-bubble chamber (40 dp, chip well, mark 18 dp);
        // the setup steps' numbers in the badge squircle; the
        // history chips in §3.2's literal pairs; and the failed
        // entry's line in the errorText pair, not the error role.
        val source = mainSource("ui/home/HomeScreen.kt")
        val header = source.substringAfter("private fun HomeHeader")
            .substringBefore("private fun DictationHero")
        assertTrue(header.contains("StatusPillSurfaceDark"))
        assertTrue(header.contains("StatusPillSurfaceLight"))
        assertTrue(header.contains("AuraSquircleBadge"))
        assertTrue(header.contains("MaterialTheme.colorScheme.secondary"))
        assertFalse(header.contains("RoundedCornerShape"))
        val hero = source.substringAfter("private fun DictationHero")
            .substringBefore("private fun StatusBand")
        assertTrue(hero.contains("AuraAcousticChamber("))
        assertTrue(hero.contains("Modifier.size(116.dp)"))
        assertTrue(hero.contains("outerShape = AuraSquircleHero"))
        assertTrue(hero.contains("wellShape = AuraSquircleHeroWell"))
        assertTrue(hero.contains("AuraDesignTokens.Acoustic.MarkAndWave"))
        assertTrue(hero.contains(".size(56.dp)"))
        val quick = source.substringAfter("private fun QuickCards")
            .substringBefore("private fun SetupRow")
        assertTrue(quick.contains("AuraAcousticChamber("))
        assertTrue(quick.contains("Modifier.size(40.dp)"))
        assertTrue(quick.contains("wellShape = AuraSquircleChipWell"))
        assertTrue(quick.contains(".size(18.dp)"))
        val setupRow = source.substringAfter("private fun SetupRow")
            .substringBefore("private fun PipelineCard")
        assertTrue(setupRow.contains("AuraSquircleBadge"))
        assertFalse(setupRow.contains("CircleShape"))
        val chip = source.substringAfter("private fun EntryGlyphChip")
            .substringBefore("private fun NotesRow")
        assertTrue(chip.contains("AuraDesignTokens.Affirmative.Container"))
        assertTrue(chip.contains("TertiaryContainerDark"))
        assertTrue(chip.contains("SecondaryContainerDark"))
        val card = source.substringAfter("private fun HistoryEntryCard")
            .substringBefore("private fun EntryGlyphChip")
        assertTrue(card.contains("ErrorTextDark"))
        assertTrue(card.contains("ErrorTextLight"))
    }

    @Test
    fun quickCardsShareOneHeight() {
        // §2.5 / §3.2 (re-audit R-13): the twin quick cards
        // share one height — the row sizes to the taller card
        // and both cards fill it. The audit measured an 88 px
        // step between them on device (287 vs 199 px).
        val source = mainSource("ui/home/HomeScreen.kt")
        val quick = source.substringAfter("private fun QuickCards")
            .substringBefore("private fun SetupRow")
        assertTrue(quick.contains(".height(IntrinsicSize.Min)"))
        assertEquals(
            2,
            Regex("Modifier\\.weight\\(1f\\)\\.fillMaxHeight\\(\\)").findAll(quick).count(),
        )
    }

    @Test
    fun historyEntriesAreMonolithCardsWithRealDurations() {
        // Entries render as monolith cards since the approved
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
        assertTrue(card.contains("AuraSurface("))
        assertFalse(card.contains("MonolithFlow"))
        assertTrue(source.contains("visible.groupBy { historyDayLabel(it.timestampMillis) }"))
        assertTrue(source.contains("HomeHistoryFormat.durationText(entry.durationMs)"))
        assertTrue(source.contains("HomeHistoryFormat.glyphFor(surface)"))
        // The glyph chip is the exact squircle, in the span.
        assertTrue(card.contains("AuraSquircleChip"))
    }

    @Test
    fun historySearchIsTheKitField() {
        // The search field Miguel named: since wave 3 it is the
        // kit's field (AuraTextField) — the recessed well of
        // §3.2 with its hairline ring — over the same query state
        // and hint. The flat filled field of the similarity pass
        // (2026-12-19) that this pin used to fix is superseded by
        // the closed design; no hand-rolled field colours and no
        // outlined field survive anywhere on the screen.
        val source = mainSource("ui/home/HomeScreen.kt")
        // The window spans the whole field construction around
        // the hint anchor.
        val field = source.substringBefore("R.string.home_history_search_hint")
            .takeLast(900) +
            source.substringAfter("R.string.home_history_search_hint").take(900)
        assertTrue(field.contains("AuraTextField("))
        assertFalse(field.contains("OutlinedTextField"))
        assertFalse(field.contains("TextFieldDefaults"))
        assertFalse(field.contains("focusedContainerColor"))
        assertFalse(source.contains("OutlinedTextField"))
        assertFalse(source.contains("TextFieldDefaults"))
    }

    @Test
    fun bottomBarIsTheFloatingMonolithWithTheSquircleIndicator() {
        // The bar floats on the kit's monolith — on the Lamé bar
        // squircle since wave 1 (the circular shape of SIM-3 is
        // superseded by the closed design) — and selects with the
        // kit's squircle
        // indicator; the stock NavigationBar and its items are
        // gone from the shell.
        val source = mainSource("ui/components/AuraBottomBar.kt")
        assertTrue(source.contains("AuraSurface("))
        assertTrue(source.contains("AuraSelectedIndicator(selected = isSelected)"))
        assertTrue(source.contains("AuraSquircleBar"))
        assertFalse(source.contains("NavigationBarItem"))
        val stockBarCall = Regex("(?<![A-Za-z])NavigationBar\\s*\\(")
        assertFalse(stockBarCall.containsMatchIn(source))
    }

    @Test
    fun bottomBarFollowsTheDesignGeometry() {
        // The bar's geometry on the closed design (§3.1): the
        // floating monolith on the Lamé bar squircle (32 dp span,
        // n = 3.8 — the circular AuraBarShape the similarity pass
        // measured against Mountain is superseded; §6 admits no
        // circular touchable), the selected block carrying the
        // 24 dp icon over the label inside it, in
        // onPrimaryContainer — the label no longer hangs below a
        // marker in the primary voice.
        val source = mainSource("ui/components/AuraBottomBar.kt")
        assertTrue(source.contains("tier = AuraSurfaceTier.MonolithFloating"))
        assertTrue(source.contains("shape = AuraSquircleBar"))
        assertFalse(source.contains("AuraGlass"))
        val shapes = mainSource("ui/theme/Shapes.kt")
        assertTrue(
            shapes.contains(
                "val AuraSquircleBar: AuraSquircleShape = AuraSquircleShape(32.dp, 3.8f)"
            )
        )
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
    fun bottomBarUnselectedRegisterIsTheDesignLiteral() {
        // The unselected destinations wear the design's own row
        // for the register (§2.1 barUnselectedContent): a sage
        // grey-green literal in both schemes — it falls between
        // onSurface and onSurfaceVariant and is neither token,
        // so the bar does not snap to the variant role. The row
        // supersedes the sampled #E2E1EC Miguel adopted on
        // 2026-12-19 from Mountain's bar; the bar still picks
        // its half through the theme's scheme flag.
        val colors = mainSource("ui/theme/Color.kt")
        assertTrue(colors.contains("BarUnselectedContentDark = Color(0xFFB8C8C1)"))
        assertTrue(colors.contains("BarUnselectedContentLight = Color(0xFF3D4E47)"))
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
    fun historyDeletesAskFirstThroughTheHouseDialog() {
        // Miguel's 2026-12-19 order, after the 1.3.4 device
        // pass cost the phone its test history: both history
        // deletes fired on the tap — the entry's trash and
        // the clear action deleted instantly, no confirmation
        // and no undo. The affordances now only raise the
        // confirmation state; the delete callbacks live behind
        // the dialog's confirm action alone, and dismissing
        // the dialog deletes nothing.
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
        // The dialog itself is the house's confirmation: the
        // kit's opaque AuraDialog since wave 3 (a Compose
        // AlertDialog before, its window frosted through the
        // kit's DIALOG route until wave 1 retired the frost),
        // the destructive verb as its confirm action — in the
        // destructive register since wave 4 (§3.2: the kit's
        // filled button on errorContainer/onErrorContainer) —
        // and Cancel as its dismiss.
        val dialog = source.substringAfter("private fun HistoryDeleteConfirmationDialog")
            .substringBefore("private fun SetupCard")
        assertTrue(dialog.contains("AuraDialog("))
        assertFalse(dialog.contains("AlertDialog("))
        assertFalse(dialog.contains("FrostedDialogWindow()"))
        assertTrue(dialog.contains("onDismissRequest = onDismiss"))
        assertTrue(dialog.contains("AuraDestructiveButton(onClick = onConfirm)"))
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
