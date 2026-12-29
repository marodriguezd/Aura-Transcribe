package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V7 Subtítulos (DV-6.9 ·
 * T1 «Cinta de cristal»), in the [RepoSource] pattern of the
 * earlier visual pieces: the properties no JVM seam can exercise —
 * the glass strip, the mint partial register, the window blur
 * routing, the pushed theme — are pinned against the sources.
 * §11.2's machinery (the stabilizer, the windowing ports, the
 * measurer) keeps its own suites and is not touched by this pass.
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

    @Test
    fun theStripIsTheHouseSurfaceNotTheScrimCard() {
        // DV-6.9: the caption strip is the house surface, the
        // same material as the bubble and the IME bar (tinted
        // glass until wave 1) — the black
        // scrim card of the XML era is gone from this surface.
        val source = captionSource()
        assertTrue(source.contains("AuraSurface("))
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
        // scheme's secondary (#85D7AE on dark) — the colour
        // register DV-6.9 decided, keyed to the same
        // partialTailStart the pipeline already emits. The View
        // era's dimming (191/255 of the base alpha) is gone.
        val source = captionSource()
        assertTrue(source.contains("val mint = MaterialTheme.colorScheme.secondary"))
        assertTrue(source.contains("SpanStyle(color = mint)"))
        assertTrue(source.contains("state.partialTailStart"))
        assertFalse(source.contains("PARTIAL_ALPHA"))
        assertFalse(source.contains("191f / 255f"))
    }

    @Test
    fun finalsRenderInTheStandardTextColour() {
        // Finals (and the close glyph) take the scheme's onSurface:
        // the board's soft white on the dark glass, the derived
        // dark on the light one — never a hard-coded caption colour.
        val source = captionSource()
        assertTrue(source.contains("colorScheme.onSurface"))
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
    fun theWindowBlurRoutesThroughTheGlassPolicy() {
        // An overlay window's blur is the V0 policy's verdict,
        // applied by the kit's window-side applier from the
        // service — the same route the bubble took in V5. The
        // adapter's params stay value-for-value: no blur flag is
        // baked into the factory.
        val service = serviceSource()
        assertTrue(service.contains("GlassBlurPolicy.blurBehindRadiusPx("))
        assertTrue(service.contains("GlassWindowKind.OVERLAY"))
        assertTrue(service.contains("GlassWindowBlur.apply(params"))
        assertFalse(adapterSource().contains("FLAG_BLUR_BEHIND"))
    }

    @Test
    fun theStripWearsThePushedHouseTheme() {
        // The glass resolves its tint and text from the colour
        // scheme, so the host carries the bubble's pushed-theme
        // flow: the service sets it from ThemePrefs at setup and
        // the composition wraps the caption in AuraTheme.
        assertTrue(hostSource().contains("val darkTheme = MutableStateFlow(false)"))
        assertTrue(serviceSource().contains("host.darkTheme.value = ThemePrefs.isNight(night)"))
        assertTrue(adapterSource().contains("AuraTheme(darkTheme = darkTheme)"))
    }
}
