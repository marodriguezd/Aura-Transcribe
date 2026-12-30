package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V6 IME (DV-6.8 · K1 +
 * DV-3 · T3 + DV-4 · M3), as revised by V6R (Miguel's dictation-
 * panel rework from real use of 1.3.2) and by the approved
 * visual reference (2026-12-24: the status row's glass header
 * bar and the record tile's exact squircle), in the [RepoSource]
 * pattern of the sibling visual contract tests: V6 is skin,
 * hierarchy and the state panel's presentation — §11.5 behaviour
 * is the P5 one's — so what no JVM seam can exercise (no test
 * drives the service) is pinned against the sources: one glass
 * material for bar, card and keys; every key, tap target and
 * repeat cadence still wired as before. V6R's revisions are
 * pinned where they landed: the panel is the word and the
 * waveform alone (the grammar's slots retired on this surface —
 * the check was the record tap itself, verified against the
 * service before removal), the cancel sits at the status row's
 * leading edge, and the window behind is never blurred — wave 5
 * retired the policy that once routed it (pinned in
 * [VisualFoundationContractTest]), so neither the service nor
 * this composition reaches for the mechanism. Wave 5's own
 * seats are pinned where they landed below: the AI Fix switch
 * is the kit's, the waveform sits in its acoustic well at
 * §2.6's fixed geometry, and the record tile is the acoustic
 * chamber — the gradient at rest and the error red while
 * recording retired with it. The owner anchor of the 1.3.1 hotfix is pinned by
 * [ImeComposeOwnerAnchorTest], which stands unmodified — this
 * file only adds that V6/V6R never touch the plumbing: the
 * frame, the host and the service's hand-off are not in its diff.
 */
class ImeVisualContractTest {

    private fun keyboardSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/ime/ImeKeyboard.kt"
    )

    @Test
    fun theBarIsOneSheetOfTheHouseSurface() {
        val source = keyboardSource()
        // The root paints through the kit's glass, not the flat
        // scheme surface the P5 root used.
        assertTrue(source.contains("tier = AuraSurfaceTier.MonolithFloating"))
        // The dark fill is the seat's own (§3.19; Neon re-audit
        // nº 2, decision 2a): the sheet steps down to the canvas
        // ink so the acoustic chamber's bezel reads against it,
        // while the light scheme keeps the tier's floating fill.
        // The token is pinned at its value in the tokens source,
        // the way VisualFoundationContractTest pins
        // CaptionOverlayBg.
        assertTrue(source.contains("containerColor = if (LocalAuraDarkTheme.current) {"))
        assertTrue(source.contains("AuraDesignTokens.Monolith.ImeSheetFillDark"))
        assertTrue(source.contains("AuraDesignTokens.Monolith.FloatingFillLight"))
        val tokens = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "ui/theme/AuraDesignTokens.kt"
        )
        assertTrue(tokens.contains("val ImeSheetFillDark = Color(0xFF1A1B23)"))
        assertFalse(source.contains(".background(MaterialTheme.colorScheme.surface)"))
        // No stock Material3 Surface anywhere in the file: the
        // glass component is the only surface paint.
        val stockSurfaceCall = Regex("(?<![A-Za-z])Surface\\s*\\(")
        assertFalse(stockSurfaceCall.containsMatchIn(source))
    }

    @Test
    fun theStatusRowIsTheReferenceHeaderBar() {
        // The approved visual reference (2026-12-24): the status
        // row rides in its own glass sheet — the header bar of
        // the reference's IME previews — at the keys' quieter
        // strength and squircle, with the state word at the
        // leading edge over its ready dot. The reference's
        // model name and timer capsule are not painted: the
        // state (ImeUiState) carries neither, and adding them
        // is service state work, not paint.
        val source = keyboardSource()
        val row = source.substringAfter("private fun ImeStatusRow")
            .substringBefore("private fun ImeRegisterRow")
        assertTrue(row.contains("AuraSurface("))
        assertTrue(row.contains("shape = AuraSquircleSmall"))
        assertFalse(row.contains("GlassStrength"))
        assertTrue(row.contains("state.statusText"))
        // The record tile is the acoustic chamber since wave 5
        // (§3.19), at the size the surface has always measured.
        val surface = source.substringAfter("private fun ImeRecordSurface")
            .substringBefore("private fun ImeMicHalo")
        assertTrue(surface.contains("AuraAcousticChamber("))
        assertTrue(surface.contains(".size(84.dp)"))
    }

    @Test
    fun theKeyboardCompositionNeverAppliesWindowBlur() {
        // Blur is a window property, not a paint property — and
        // since wave 5 no window of the app is blurred at all:
        // the policy that routed the IME window's blur retired
        // whole (pinned in VisualFoundationContractTest). The
        // composition itself never reached for a blur mechanism
        // or a window flag, and still does not.
        val source = keyboardSource()
        assertFalse(source.contains("GlassWindowBlur"))
        assertFalse(source.contains("BlurBehind"))
        assertFalse(source.contains("blurBehind"))
    }

    @Test
    fun thePartialCardWearsTheSameSurface() {
        val source = keyboardSource()
        val card = source.substringAfter("private fun ImePartialCard")
            .substringBefore("private fun ImeRecordSurface")
        assertTrue(card.contains("AuraSurface("))
        // The flat card paint it replaces is gone from the file.
        assertFalse(source.contains("surfaceContainerHigh"))
        assertFalse(source.contains("outlineVariant"))
    }

    @Test
    fun theKeysAreSquirclePiecesOfTheSameSurface() {
        val source = keyboardSource()
        val keyGlass = source.substringAfter("private fun ImeKeyGlass")
            .substringBefore("private fun ImeKey(")
        assertTrue(keyGlass.contains("AuraSurface("))
        assertTrue(keyGlass.contains("shape = AuraSquircleSmall"))
        assertFalse(keyGlass.contains("GlassStrength"))
        assertTrue(keyGlass.contains(".height(48.dp)"))
        // The flat key paint of the View-era drawables is gone:
        // no tonal container, no 12 dp rounded rect.
        assertFalse(source.contains("surfaceContainerHighest"))
        assertFalse(source.contains("RoundedCornerShape"))
        assertFalse(source.contains("ImeKeySurface"))
        // Both key kinds render through the one glass piece.
        assertEquals(
            2,
            Regex("ImeKeyGlass\\(modifier\\)").findAll(source).count(),
        )
    }

    @Test
    fun thePanelIsTheWordAndTheWaveformAlone() {
        val source = keyboardSource()
        // Composed on the panel rule, worded by the service's own
        // localised status line; the word's presentation still
        // comes from the grammar (register and accent) even though
        // the slotted panel is no longer composed here.
        assertTrue(source.contains("if (state.statePanelVisible)"))
        val panel = source.substringAfter("private fun ImeStatePanel")
            .substringBefore("private fun ImePartialCard")
        assertTrue(panel.contains("AuraStateGrammar.presentation(state.workState())"))
        assertTrue(panel.contains("Text(text = state.statusText"))
        // V6R: no slots, no actions in the panel. The check the
        // panel once carried is gone from the panel (it was the
        // record tap under another glyph — the parity audit is
        // in the piece report), and the cancel no longer lives
        // here. Since wave 5 a check does live in the file
        // again — at the record tile, as the recording state's
        // own glyph (§3.19), a different seat with a different
        // meaning; the pin is therefore the panel's, not the
        // file's.
        assertFalse(source.contains("AuraStatePanel("))
        assertFalse(panel.contains("IconButton"))
        assertFalse(panel.contains("R.drawable.ic_check"))
        assertFalse(source.contains("R.string.action_stop"))
        // The signal is the ported live waveform, gated on the
        // window exactly as the halo is: a hidden IME window runs
        // no frame loop.
        assertTrue(panel.contains("BubbleWaveform("))
        assertTrue(panel.contains("level = audioLevel"))
        assertTrue(panel.contains("active = windowVisible && state.recording"))
    }

    @Test
    fun theStatusRowCarriesTheCancelAtItsLeadingEdge() {
        val source = keyboardSource()
        val row = source.substringAfter("private fun ImeStatusRow")
            .substringBefore("private fun ImeStatePanel")
        // V6R: the cancel's seat is the row's leading edge — the
        // surface's own cancel callback and icon, gated on the
        // visibility rule the action has always followed.
        assertTrue(row.contains("if (state.cancelVisible)"))
        assertTrue(row.contains("IconButton(onClick = callbacks.onCancel)"))
        assertTrue(row.contains("R.drawable.ic_close"))
        assertTrue(row.contains("R.string.action_cancel"))
        // Leading means leading: the cancel is composed before
        // the AI Fix cluster it mirrors at the trailing edge.
        assertTrue(
            row.indexOf("callbacks.onCancel") <
                row.indexOf("R.string.ime_ai_fix_toggle")
        )
        // The PP toggle cluster is untouched: label, switch, and
        // the service's callback.
        assertTrue(row.contains("R.string.ime_ai_fix_toggle"))
        assertTrue(row.contains("onCheckedChange = callbacks.onPpToggle"))
        // The word yields to the panel while the surface works.
        assertTrue(row.contains("if (state.statePanelVisible)"))
        assertTrue(row.contains("Spacer(Modifier.weight(1f))"))
        // The cancel text button of the View era stays gone, and
        // the cancel's description is spelled exactly once in the
        // file — its status-row seat is its only seat.
        assertFalse(source.contains("TextButton"))
        assertEquals(
            1,
            Regex("action_cancel").findAll(source).count(),
        )
    }

    @Test
    fun theRecordButtonRulesAloneWithHouseColours() {
        val source = keyboardSource()
        val surface = source.substringAfter("private fun ImeRecordSurface")
            .substringBefore("private fun ImeMicHalo")
        // Wave 5 (§3.19): the tile is the acoustic chamber of
        // §2.3's record row — the mic in the mark green at rest,
        // the confirm check on the confirmed chamber while
        // recording — and the whole-surface tap is still the one
        // record callback: the second tap is the stop-and-process
        // the removed panel check used to spell out.
        assertTrue(surface.contains("AuraAcousticChamber("))
        assertTrue(surface.contains("AuraSquircleRecord"))
        assertTrue(surface.contains("confirmed = state.recording"))
        assertTrue(surface.contains("R.drawable.ic_check"))
        assertTrue(surface.contains("AuraBubbleTokens.ConfirmGlyph"))
        assertTrue(surface.contains("AuraBubbleTokens.BrandPrimary"))
        assertTrue(surface.contains("callbacks.onRecordTap()"))
        // The paints the chamber replaces are gone from the
        // surface: no scheme error, no scheme primary, no
        // gradient. (The level halo sits below this span, in
        // ImeMicHalo, and reads the mark token, not the scheme.)
        assertFalse(surface.contains("colorScheme.error"))
        assertFalse(surface.contains("colorScheme.primary"))
        assertFalse(surface.contains("PrimaryGradientBrush"))
        // The muted container tint of the View era is gone from
        // the whole keyboard file.
        assertFalse(source.contains("primaryContainer"))
    }

    @Test
    fun theRetiredGradientStaysRetired() {
        // Mountain's measured gradient (polish audit §1.1) was
        // pinned here while the record tile wore it; wave 5
        // (§3.19) moved the tile to the acoustic chamber and
        // retired the tokens with their last consumer — the
        // hero the provenance comment named had already left
        // them in wave 4. The pin is now an absence: the
        // gradient cannot drift back in unmeasured.
        val colors = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "ui/theme/Color.kt"
        )
        assertFalse(colors.contains("PrimaryGradientBrush"))
        assertFalse(colors.contains("PrimaryGradientStart"))
        assertFalse(colors.contains("PrimaryGradientEnd"))
    }

    @Test
    fun theWaveformFeedReachesThePanelFromTheServiceCallback() {
        // The level feed, pinned end to end (V6R item 3): the
        // engine's audio-level callback lands in the host flow,
        // the input view collects that flow, and the panel hands
        // the collected value to the waveform. (The drawing-side
        // half of the fix — the silent-height cap that gives a
        // full-width strip its dynamic range back — is pinned in
        // WaveformEnvelopeTest.)
        val service = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "RustInputMethodService.kt"
        )
        assertTrue(service.contains("imeHost?.audioLevel?.value = level"))
        val source = keyboardSource()
        assertTrue(source.contains("host.audioLevel.collectAsState()"))
        assertTrue(source.contains("audioLevel = level"))
    }

    @Test
    fun everyKeyAndTapTargetKeepsItsCallback() {
        // §11.5 parity, name for name: the key row's four keys in
        // order, the record surface's whole-area tap, the halo's
        // gating.
        val source = keyboardSource()
        val keys = listOf(
            "callbacks.onSwitchKeyboard",
            "callbacks.onSpace",
            "callbacks.onEnter",
            "callbacks.onBackspace",
        )
        var previous = -1
        for (key in keys) {
            val index = source.indexOf(key)
            assertTrue("missing or out of order: $key", index > previous)
            previous = index
        }
        assertTrue(source.contains("callbacks.onRecordTap()"))
        assertTrue(source.contains("ImeMicHalo(level = audioLevel, active = windowVisible && state.recording)"))
        assertTrue(source.contains(".size(84.dp)"))
        assertTrue(source.contains(".height(132.dp)"))
    }

    @Test
    fun theRepeatCadenceAndPressHandlingAreUntouched() {
        val source = keyboardSource()
        assertTrue(source.contains("private const val REPEAT_INITIAL_DELAY_MS = 400L"))
        assertTrue(source.contains("private const val REPEAT_INTERVAL_MS = 50L"))
        assertTrue(source.contains("private fun Modifier.repeatOnPress("))
        assertTrue(source.contains("initialDelayMs = REPEAT_INITIAL_DELAY_MS"))
        assertTrue(source.contains("intervalMs = REPEAT_INTERVAL_MS"))
    }

    @Test
    fun theAnchorPlumbingStandsOutsideThisPiece() {
        // The #190 fix is law: the host still returns the frame
        // around the bare view, and the service still returns the
        // frame. (ImeComposeOwnerAnchorTest pins the rest; these
        // two lines pin that V6's diff stayed in the composition.)
        val host = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "ui/ime/ImeComposeHost.kt"
        )
        assertTrue(host.contains("val inputView: View = ImeInputAnchorFrame(context, this, view)"))
        val service = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "RustInputMethodService.kt"
        )
        assertTrue(service.contains("return host.inputView"))
    }
}
