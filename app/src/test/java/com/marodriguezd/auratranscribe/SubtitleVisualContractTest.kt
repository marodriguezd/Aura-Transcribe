package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V7 Subtítulos (DV-6.9 ·
 * T1 «Cinta de cristal»), as re-seated by wave 5 (§3.10), in the
 * [RepoSource] pattern of the earlier visual pieces: the
 * properties no JVM seam can exercise — the invariant strip, the
 * mint partial register, the window's freedom from blur, the
 * pushed theme — are pinned against the sources. §11.2's
 * machinery (the stabilizer, the windowing ports, the measurer)
 * keeps its own suites and is not touched by this pass.
 */
class SubtitleVisualContractTest {

    private fun captionSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/subtitles/SubtitleCaption.kt"
    )

    private fun adapterSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "SubtitleCaptionAdapter.kt"
    )

    private fun serviceSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "LiveSubtitleService.kt"
    )

    private fun hostSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/subtitles/SubtitleComposeHost.kt"
    )

    private fun shapesSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/theme/Shapes.kt"
    )

    @Test
    fun theStripIsTheHouseSurfaceNotTheScrimCard() {
        // DV-6.9: the caption strip is the house surface, the
        // same material as the bubble and the IME bar (tinted
        // glass until wave 1) — the black
        // scrim card of the XML era is gone from this surface.
        // Wave 5 (§3.10) pins the seat's invariant member: the
        // caption overlay token on the strip's own squircle.
        // §2.3's Capsule row gives the strip its own measures
        // (18 dp / n = 3.6), apart from the bubble capsule's
        // (24 dp / 3.2f), so the pin fixes the token's declared
        // measures in Shapes.kt — not the token name alone —
        // and the strip cannot drift back onto the capsule's
        // geometry in silence.
        val source = captionSource()
        assertTrue(source.contains("AuraSurface("))
        assertTrue(source.contains("AuraDesignTokens.Acoustic.CaptionOverlayBg"))
        assertTrue(source.contains("AuraSquircleCaption"))
        assertFalse(source.contains("AuraSquircleCapsule"))
        assertTrue(
            shapesSource().contains(
                "val AuraSquircleCaption: AuraSquircleShape = " +
                    "AuraSquircleShape(18.dp, 3.6f)"
            )
        )
        assertFalse(source.contains("ScrimColor"))
        assertFalse(source.contains("RoundedCornerShape(12.dp)"))
    }

    @Test
    fun theSurfaceCarriesNoTouchBlocker() {
        // The window's touch story is unchanged: the close button
        // consumes its own taps, everything else reaches the
        // service's root-view drag listener. The surface chain paints
        // without claiming touches — no Material3 Surface and no
        // pointer-input node may appear in this surface (the #191
        // lesson, re-pinned for the caption window).
        val source = captionSource()
        assertFalse(source.contains("pointerInput("))
        assertFalse(source.contains("import androidx.compose.material3.Surface"))
        assertTrue(source.contains("IconButton(onClick = onClose"))
    }

    @Test
    fun thePartialTailRendersInTheHouseMint() {
        // The tail is the snapshot's partial span, rendered in the
        // house mint — the colour register DV-6.9 decided, keyed
        // to the same partialTailStart the pipeline already
        // emits. The View era's dimming (191/255 of the base
        // alpha) is gone. Since wave 5 the mint is the invariant
        // token itself (§2.7's #85D7AE), not the pushed scheme's
        // secondary: the strip no longer resolves through a
        // scheme at all.
        val source = captionSource()
        assertTrue(source.contains("val mint = AuraDesignTokens.Acoustic.ProcessingGlow"))
        assertTrue(source.contains("SpanStyle(color = mint)"))
        assertTrue(source.contains("state.partialTailStart"))
        assertFalse(source.contains("PARTIAL_ALPHA"))
        assertFalse(source.contains("191f / 255f"))
    }

    @Test
    fun finalsRenderInTheInvariantCaptionColour() {
        // Finals take §2.7's invariant soft white #EDF4EE (the
        // dark scheme's on-surface literal, named directly) —
        // wave 5's seat is invariant, so the pushed scheme
        // paints no part of the strip; the close glyph takes the
        // muted variant of the same register on its subtle tile.
        val source = captionSource()
        assertTrue(source.contains("color = OnSurfaceDark"))
        assertTrue(source.contains("tint = OnSurfaceVariantDark"))
        assertFalse(source.contains("colorScheme.onSurface"))
        assertFalse(source.contains("ScrimForeground"))
    }

    @Test
    fun theTextWidthStillFeedsTheOverflowMeasurer() {
        // §11.2's two-line budget is computed from the text's real
        // laid-out width; the skin change keeps the report — and
        // the caption paint that measures stays the shipped 18 sp.
        val source = captionSource()
        assertTrue(source.contains("onSizeChanged"))
        assertTrue(source.contains("fontSize = 18.sp"))
        assertTrue(adapterSource().contains("COMPLEX_UNIT_SP, 18f"))
    }

    @Test
    fun theCaptionWindowCarriesNoBlur() {
        // The strip's window was the policy's OVERLAY kind until
        // wave 5 retired the policy whole (§3.10): the strip is
        // opaque, the service asks for no radius and hands its
        // params to no applier, and the adapter's params stay
        // value-for-value — no blur flag is baked into the
        // factory either.
        val service = serviceSource()
        assertFalse(service.contains("GlassBlurPolicy"))
        assertFalse(service.contains("GlassWindowBlur"))
        assertFalse(service.contains("GlassWindowKind.OVERLAY"))
        assertFalse(service.contains("FLAG_BLUR_BEHIND"))
        assertFalse(adapterSource().contains("FLAG_BLUR_BEHIND"))
    }

    private fun screenSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/subtitles/LiveSubtitleScreen.kt"
    )

    @Test
    fun theScreenWearsItsWave7Seats() {
        // §3.9 (wave 7): the screen's headline is the T3 screen
        // register, the save-SRT action is the house secondary
        // button (the stock OutlinedButton is gone), the picker
        // and advanced dialogs are the opaque house dialog, and
        // the adb commands rest in their well blocks in the
        // MonoLicense register. The selectors' card was already
        // the flow monolith; it stays.
        val screen = screenSource()
        assertTrue(screen.contains("AuraT3Type.ScreenHeadline"))
        assertTrue(screen.contains("AuraSecondaryButton("))
        assertFalse(screen.contains("OutlinedButton"))
        assertTrue(screen.contains("AuraDialog("))
        assertFalse(screen.contains("AlertDialog("))
        assertTrue(screen.contains("AuraT3Type.MonoLicense"))
        assertTrue(screen.contains("AuraDesignTokens.Acoustic.Well"))
        assertTrue(screen.contains("tier = AuraSurfaceTier.MonolithFlow"))
    }

    @Test
    fun theStripWearsThePushedHouseTheme() {
        // The host still carries the bubble's pushed-theme flow:
        // the service sets it from ThemePrefs at setup and the
        // composition wraps the caption in AuraTheme. Since
        // wave 5 the strip itself is invariant and reads no
        // scheme colour; the wrap remains for the composition's
        // surroundings and costs the seat nothing.
        assertTrue(hostSource().contains("val darkTheme = MutableStateFlow(false)"))
        assertTrue(serviceSource().contains("host.darkTheme.value = ThemePrefs.isNight(night)"))
        assertTrue(adapterSource().contains("AuraTheme(darkTheme = darkTheme)"))
    }
}
