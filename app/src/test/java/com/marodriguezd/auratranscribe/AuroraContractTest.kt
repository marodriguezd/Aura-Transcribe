package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The aurora canvas (frosted-glass loop, piece A, 2026-12-25):
 * the layer the glass exists to show. The pins are the wiring —
 * the aurora composable exists in the theme kit, paints with
 * `drawBehind` (no state, no pointer input of its own), and every
 * activity shell whose glass floats over its content roots its
 * content on it: MainActivity's four destinations (inside the
 * backdrop capture source, so the floating bar's frost can soften
 * it) and ModelsActivity.
 */
class AuroraContractTest {

    private fun mainSource(path: String): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/$path"
    )

    @Test
    fun theAuroraLivesInTheKitAndPaintsWithoutInput() {
        val aurora = mainSource("ui/theme/Aurora.kt")
        assertTrue(aurora.contains("fun AuraAuroraBackground("))
        assertTrue(aurora.contains("fun AuraAuroraShell("))
        assertTrue(aurora.contains("drawBehind"))
        assertTrue(!aurora.contains("clickable"))
        assertTrue(!aurora.contains("pointerInput"))
    }

    @Test
    fun everyGlassShellRootsOnTheAurora() {
        val main = mainSource("MainActivity.kt")
        assertEquals(
            4,
            Regex("AuraAuroraShell \\{").findAll(main).count(),
        )
        val models = mainSource("ModelsActivity.kt")
        assertEquals(
            1,
            Regex("AuraAuroraShell \\{").findAll(models).count(),
        )
    }
}
