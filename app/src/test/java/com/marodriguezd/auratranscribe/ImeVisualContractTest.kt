package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V6 IME (DV-6.8 · K1 +
 * DV-3 · T3 + DV-4 · M3), in the [RepoSource] pattern of the
 * sibling visual contract tests: V6 is skin, hierarchy and the
 * state panel's presentation — §11.5 behaviour is the P5 one's —
 * so what no JVM seam can exercise (no test drives the service)
 * is pinned against the sources: one glass material for bar,
 * card and keys; the grown panel on the kit's grammar with the
 * surface's own callbacks in its fixed slots; every key, tap
 * target and repeat cadence still wired as before. The owner
 * anchor of the 1.3.1 hotfix is pinned by
 * [ImeComposeOwnerAnchorTest], which stands unmodified — this
 * file only adds that V6 never touches the plumbing: the frame,
 * the host and the service's hand-off are not in its diff.
 */
class ImeVisualContractTest {

    private fun keyboardSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/ime/ImeKeyboard.kt"
    )

    @Test
    fun theBarIsOneSheetOfTheHouseGlass() {
        val source = keyboardSource()
        // The root paints through the kit's glass, not the flat
        // scheme surface the P5 root used.
        assertTrue(source.contains("AuraGlassSurface(modifier = modifier.fillMaxWidth())"))
        assertFalse(source.contains(".background(MaterialTheme.colorScheme.surface)"))
        // No stock Material3 Surface anywhere in the file: the
        // glass component is the only surface paint.
        val stockSurfaceCall = Regex("(?<![A-Za-z])Surface\\s*\\(")
        assertFalse(stockSurfaceCall.containsMatchIn(source))
    }

    @Test
    fun theImeGlassIsTintedTranslucencyNeverBlur() {
        // The GlassBlurPolicy verdict for the IME window (the
        // framework's; blur-behind not guaranteed): the keyboard
        // never reaches for a blur mechanism or a window flag.
        val source = keyboardSource()
        assertFalse(source.contains("GlassWindowBlur"))
        assertFalse(source.contains("BlurBehind"))
        assertFalse(source.contains("blurBehind"))
    }

    @Test
    fun thePartialCardWearsTheSameGlass() {
        val source = keyboardSource()
        val card = source.substringAfter("private fun ImePartialCard")
            .substringBefore("private fun ImeRecordSurface")
        assertTrue(card.contains("AuraGlassSurface("))
        // The flat card paint it replaces is gone from the file.
        assertFalse(source.contains("surfaceContainerHigh"))
        assertFalse(source.contains("outlineVariant"))
    }

    @Test
    fun theKeysAreSquirclePiecesOfTheSameGlass() {
        val source = keyboardSource()
        val keyGlass = source.substringAfter("private fun ImeKeyGlass")
            .substringBefore("private fun ImeKey(")
        assertTrue(keyGlass.contains("AuraGlassSurface("))
        assertTrue(keyGlass.contains("shape = AuraSquircleSmall"))
        assertTrue(keyGlass.contains("strength = GlassStrength.Subtle"))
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
    fun thePanelFollowsTheKitGrammarWithTheSurfacesOwnActions() {
        val source = keyboardSource()
        // Composed on the cancel rule, worded by the service's
        // own localised status line, mapped through the grammar.
        assertTrue(source.contains("if (state.statePanelVisible)"))
        assertTrue(source.contains("AuraStatePanel("))
        assertTrue(source.contains("state = state.workState()"))
        assertTrue(source.contains("word = state.statusText"))
        // The fixed slots: cancel is the surface's cancel, the
        // check is the record tap (stop) — no new callbacks.
        val panel = source.substringAfter("private fun ImeStatePanel")
            .substringBefore("private fun ImePartialCard")
        assertTrue(panel.contains("IconButton(onClick = callbacks.onCancel)"))
        assertTrue(panel.contains("R.drawable.ic_close"))
        assertTrue(panel.contains("R.string.action_cancel"))
        assertTrue(panel.contains("IconButton(onClick = callbacks.onRecordTap)"))
        assertTrue(panel.contains("R.drawable.ic_check"))
        assertTrue(panel.contains("R.string.action_stop"))
        // The signal is the ported live waveform, gated on the
        // window exactly as the halo is: a hidden IME window runs
        // no frame loop.
        assertTrue(panel.contains("BubbleWaveform("))
        assertTrue(panel.contains("active = windowVisible && state.recording"))
    }

    @Test
    fun theStatusRowKeepsTheToggleAndLosesTheTextButtonCancel() {
        val source = keyboardSource()
        val row = source.substringAfter("private fun ImeStatusRow")
            .substringBefore("private fun ImeStatePanel")
        // The PP toggle cluster is untouched: label, switch, and
        // the service's callback.
        assertTrue(row.contains("R.string.ime_ai_fix_toggle"))
        assertTrue(row.contains("onCheckedChange = callbacks.onPpToggle"))
        // The word yields to the panel while the surface works.
        assertTrue(row.contains("if (state.statePanelVisible)"))
        assertTrue(row.contains("Spacer(Modifier.weight(1f))"))
        // The cancel text button is gone from the whole file —
        // its only remaining spelling is the panel slot's icon
        // description.
        assertFalse(source.contains("TextButton"))
        assertEquals(
            1,
            Regex("action_cancel").findAll(source).count(),
        )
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
