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

    @Test
    fun theScreenEstablishesItsContentColour() {
        // N-01 (reaudit 3): the scaffold's container is
        // transparent, which establishes no content colour, so
        // the screen names the canvas text colour itself —
        // onBackground (§2.7) — at its root. Without the line,
        // every bare Text/Icon below inherits black and the
        // screen is illegible on the dark canvas.
        val screen = screenSource()
        assertTrue(
            screen.contains(
                "contentColor = MaterialTheme.colorScheme.onBackground"
            )
        )
    }

    @Test
    fun theShellEstablishesTheAmbientContentColour() {
        // N-01, the root seat: the aurora shell paints its
        // canvas with a drawBehind layer, not a Surface, so the
        // shell itself provides the ambient content colour —
        // onBackground — to everything it hosts. A screen's own
        // provision still overrides it locally.
        val shell = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "ui/theme/Aurora.kt"
        )
        assertTrue(
            shell.contains(
                "LocalContentColor provides " +
                    "MaterialTheme.colorScheme.onBackground"
            )
        )
    }

    @Test
    fun theMeasuredSeatsWearExplicitOnSurface() {
        // N-01, the explicit defences Neon prescribed on top of
        // the provision: the back arrow's tint and onSurface on
        // the headline, the version line, the two section
        // headings and the notices' headers and body — the six
        // seats reaudit 3 measured in pure black. (The GPL line
        // keeps onSurfaceVariant and the licence links primary;
        // neither is counted here.)
        val screen = screenSource()
        assertTrue(
            screen.contains("tint = MaterialTheme.colorScheme.onSurface")
        )
        assertTrue(
            RepoSource.occurrences(
                screen,
                "color = MaterialTheme.colorScheme.onSurface,"
            ) >= 6
        )
    }

    @Test
    fun theScreenConsumesTheSystemBarInsets() {
        // R-04 (reaudit 2): the activity draws edge to edge, so
        // the screen wraps its list in the house Scaffold with
        // the systemBars ∪ displayCutout insets — the union
        // NotesScreen and LiveSubtitleScreen consume — and the
        // list applies the scaffold's padding, keeping the back
        // arrow's 48 dp target below the status bar and the
        // last lines above the gesture pill.
        val screen = screenSource()
        assertTrue(screen.contains("Scaffold("))
        assertTrue(
            screen.contains(
                "contentWindowInsets = " +
                    "WindowInsets.systemBars.union(WindowInsets.displayCutout)"
            )
        )
        assertTrue(screen.contains(".padding(padding)"))
    }
}
