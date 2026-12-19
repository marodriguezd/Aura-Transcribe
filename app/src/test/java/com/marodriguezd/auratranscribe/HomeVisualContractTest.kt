package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V1 (Inicio, DV-6.1 · I2
 * «Grabar primero»), in the [RepoSource] pattern of
 * `VisualFoundationContractTest`: the properties no JVM seam can
 * exercise — the hero's register, the status line's single-line
 * contract, the amber card's material, the history cards' flat
 * step, the bottom bar's kit — are pinned against the sources. The
 * runtime-testable presentation model has its own suite
 * (`HomeStatusPresentationTest`).
 */
class HomeVisualContractTest {

    private fun mainSource(relative: String): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/$relative"
    )

    @Test
    fun heroIsTheRecordRingWithTheReadyWord() {
        // The ring carries the Aura mark and runs the start flow;
        // the ready word is set in the T3 rest register — the same
        // status_ready string the bubble and the IME already speak.
        val source = mainSource("ui/home/HomeScreen.kt")
        assertTrue(source.contains("R.drawable.ic_aura_mark"))
        assertTrue(source.contains("AuraT3Type.StateWord"))
        assertTrue(source.contains("R.string.status_ready"))
        assertTrue(source.contains(".clickable(role = Role.Button, onClick = onStartDictating)"))
    }

    @Test
    fun heroIsMountainsRingWithTheGradientOnItsBand() {
        // The visual correction pass of 2026-12-19, superseding
        // the polish pass's filled disc: the solid gradient disc
        // still read as a sticker on dead canvas, so the hero
        // takes Mountain's focal treatment whole — the sampled
        // gradient on the ring's band, the interior the dark
        // radial fall sampled from Mountain's ring (#2A2F2F
        // centre → #1E1F27 rim), the mark at half the interior
        // in the gradient's light register over that dark, and
        // the kit's depth grammar (sheen, 1 dp dark-green edge,
        // foot shadow) carried over the new surface. The
        // anti-halo guard of the polish pin survives in its true
        // form: the radial is the interior itself, defined once
        // in Color.kt — no separate glow disc sits behind the
        // hero, and no white glyph or iso-luminant scheme pair
        // returns.
        val colors = mainSource("ui/theme/Color.kt")
        assertTrue(colors.contains("PrimaryGradientStart = Color(0xFFA3D58F)"))
        assertTrue(colors.contains("PrimaryGradientMid = Color(0xFF95D69D)"))
        assertTrue(colors.contains("PrimaryGradientEnd = Color(0xFF88D8AC)"))
        assertTrue(colors.contains("PrimaryGradientContent = Color(0xFF123802)"))
        assertTrue(colors.contains("HeroInteriorGlow = Color(0xFF2A2F2F)"))
        assertTrue(colors.contains("HeroInteriorShade = Color(0xFF1E1F27)"))
        assertTrue(colors.contains("Brush.radialGradient"))
        val glass = mainSource("ui/theme/Glass.kt")
        assertTrue(glass.contains("val HERO_DIAMETER: Dp = 232.dp"))
        assertTrue(glass.contains("val HERO_RING_WIDTH: Dp = 10.dp"))
        assertTrue(glass.contains("val HERO_MARK_SIZE: Dp = 104.dp"))
        val hero = mainSource("ui/home/HomeScreen.kt")
            .substringAfter("private fun HeroSection")
            .substringBefore("private fun SetupRow")
        assertTrue(hero.contains("HeroInteriorBrush"))
        assertTrue(hero.contains("PrimaryGradientBrush"))
        assertTrue(hero.contains("AuraPrimarySurface.HERO_DIAMETER"))
        assertTrue(hero.contains("AuraPrimarySurface.HERO_RING_WIDTH"))
        assertTrue(hero.contains("AuraPrimarySurface.HERO_MARK_SIZE"))
        assertTrue(hero.contains("tint = PrimaryGradientStart"))
        assertTrue(hero.contains("AuraGlass.HIGHLIGHT_ALPHA"))
        assertTrue(hero.contains("AuraGlass.HIGHLIGHT_FRACTION"))
        assertTrue(hero.contains("AuraPrimarySurface.FOOT_SHADOW_ALPHA"))
        assertTrue(hero.contains("BorderStroke("))
        assertTrue(hero.contains("AuraGlass.EdgeWidth"))
        // The filled-disc register is gone: no solid gradient
        // fill in the hero, no dark or white glyph over it, no
        // 132 dp disc, no glow disc behind, and no gradient
        // from the scheme's iso-luminant pair.
        assertFalse(hero.contains("Brush.horizontalGradient"))
        assertFalse(hero.contains("tint = PrimaryGradientContent"))
        assertFalse(hero.contains("132.dp"))
        assertFalse(hero.contains("208.dp"))
        assertFalse(hero.contains("tint = Color.White"))
        assertFalse(hero.contains("colorScheme.secondary"))
        assertFalse(hero.contains("colorScheme.primary"))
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
    fun statusLineIsSingleLineByContract() {
        // The slim line truncates with an ellipsis rather than
        // wrapping, however long a locale runs: maxLines = 1 sits
        // on the line's own Text.
        val source = mainSource("ui/home/HomeScreen.kt")
        val line = source.substringAfter("private fun StatusLine")
            .substringBefore("private fun HeroSection")
        assertTrue(line.contains("maxLines = 1"))
        assertTrue(line.contains("TextOverflow.Ellipsis"))
        assertTrue(line.contains("AuraGlassSurface("))
        // The line sits in flow: the flat register (the
        // similarity pass, 2026-12-19) — the model chip Miguel
        // named, its pill on the tonal step with no outline.
        assertTrue(line.contains("flat = true"))
    }

    @Test
    fun statusLineNamesTheActiveModelThroughThePresentationModel() {
        // The board's line heads the sentence with the active
        // model's catalogue name: the composition goes through
        // the pure lineText join over the state's modelName, so
        // an unknown name degrades to the sentence alone.
        val source = mainSource("ui/home/HomeScreen.kt")
        val line = source.substringAfter("private fun StatusLine")
            .substringBefore("private fun HeroSection")
        assertTrue(line.contains("HomeStatusPresentation.lineText("))
        assertTrue(line.contains("pipeline.modelName"))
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
            .substringBefore("private fun StatusLine")
        assertTrue(card.contains("AuraGlassSurface("))
        assertTrue(card.contains("flat = true"))
        assertTrue(card.contains("tint = MaterialTheme.colorScheme.tertiaryContainer"))
        assertFalse(card.contains("GlassStrength"))
        assertTrue(source.contains("AmberCard(Modifier.padding(bottom = 16.dp))"))
    }

    @Test
    fun historyEntriesAreFlatCardsWithRealDurations() {
        // Entries render as flat cards (the similarity pass,
        // 2026-12-19) whose duration comes from the stored
        // measurement via the pure formatter — never from
        // invented data.
        val source = mainSource("ui/home/HomeScreen.kt")
        assertTrue(source.contains("private fun HistoryEntryCard"))
        val card = source.substringAfter("private fun HistoryEntryCard")
            .substringBefore("private fun NotesCard")
        assertTrue(card.contains("AuraGlassSurface("))
        assertTrue(card.contains("flat = true"))
        assertTrue(source.contains("HomeHistoryFormat.durationText(entry.durationMs)"))
        assertTrue(source.contains("HomeHistoryFormat.glyphFor(surface)"))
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
        assertTrue(field.contains("surfaceContainerLow"))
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
        // squircle), and the bar asks the kit for Mountain's
        // uniform body — no sheen, a barely-present edge — through
        // the BAR_* alphas.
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
        assertTrue(glass.contains("const val BAR_HIGHLIGHT_ALPHA: Float = 0f"))
        assertTrue(glass.contains("const val BAR_EDGE_ALPHA: Float = 0.03f"))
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
    fun statsCounterAutoFitsOnOneLine() {
        // Miguel's option A (2026-12-19): the lifetime counter
        // is one line of displaySmall Syne beside the detail
        // column, and nothing protected it — with "0 words" it
        // already nearly touched the column on the A059, and a
        // real count would wrap or squeeze the column. The
        // counter now sits in the row's weighted slot (the
        // column is measured first, at its own width), is
        // measured at its base size and is shrunk by the pure
        // HomeStatsFit decision to the width the slot leaves
        // it; the line itself is single by construction.
        val source = mainSource("ui/home/HomeScreen.kt")
        val row = source.substringAfter("private fun StatsRow")
            .substringBefore("private fun PipelineCard")
        assertTrue(row.contains("stringResource(R.string.home_stats_words, words)"))
        assertTrue(row.contains("Modifier.weight(1f, fill = false)"))
        assertTrue(row.contains("rememberTextMeasurer()"))
        assertTrue(row.contains("HomeStatsFit.fontSizeSp("))
        assertTrue(row.contains("maxLines = 1"))
        assertTrue(row.contains("softWrap = false"))
        // The register and the detail column are untouched:
        // the same ExtraBold displaySmall, the same two lines.
        assertTrue(row.contains("MaterialTheme.typography.displaySmall"))
        assertTrue(row.contains("FontWeight.ExtraBold"))
        assertTrue(row.contains("R.string.home_stats_spoken_so_far"))
        assertTrue(row.contains("R.string.home_stats_detail"))
        // The floor is the pure object's pinned constant.
        val presentation = mainSource("ui/home/HomeStatusPresentation.kt")
        assertTrue(presentation.contains("object HomeStatsFit"))
        assertTrue(presentation.contains("const val MIN_FONT_SIZE_SP: Float = 18f"))
    }
}
