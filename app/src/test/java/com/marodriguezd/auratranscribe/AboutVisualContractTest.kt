package com.marodriguezd.auratranscribe

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for wave 7's Acerca de seat (LENGUAJE.md
 * §3.8), in the [RepoSource] pattern of the earlier visual
 * pieces: the properties no JVM seam can exercise — the N0
 * canvas, the dividers between the licence links, the expanded
 * licence's well block in the mono register — are pinned
 * against the sources. The screen's content (which notices and
 * licences it lists) is the packaged assets' own and is not
 * touched by this pass; the licence gates keep their suites.
 */
class AboutVisualContractTest {

    private fun screenSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/about/AboutScreen.kt"
    )

    @Test
    fun theScreenRestsOnTheN0Canvas() {
        // §3.8: the screen adopts the N0 canvas — the activity
        // roots it on the aurora shell, as the other shells do.
        val activity = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "AboutActivity.kt"
        )
        assertTrue(activity.contains("AuraAuroraShell {"))
        assertTrue(screenSource().contains("AuraT3Type.ScreenHeadline"))
    }

    @Test
    fun theLicenceLinksAreSeparatedByTheHouseHairline() {
        // §3.8: the licence links in primary, separated by
        // AuraBlockDivider — no divider after the last one.
        val screen = screenSource()
        assertTrue(screen.contains("AuraBlockDivider("))
        assertTrue(screen.contains("index < licenses.lastIndex"))
        assertTrue(
            screen.contains("color = MaterialTheme.colorScheme.primary")
        )
    }

    @Test
    fun theExpandedLicenceRestsInTheWellInMono() {
        // §3.8: the expanded licence text is enclosed in the
        // surfaceWell monolith (the acoustic well on dark, the
        // container step on light) in the small squircle at
        // 12 dp of padding, read in the MonoLicense register.
        val screen = screenSource()
        assertTrue(screen.contains("AuraDesignTokens.Acoustic.Well"))
        assertTrue(screen.contains("shape = AuraSquircleSmall"))
        assertTrue(screen.contains("AuraT3Type.MonoLicense"))
        assertTrue(screen.contains(".padding(12.dp)"))
    }
}
