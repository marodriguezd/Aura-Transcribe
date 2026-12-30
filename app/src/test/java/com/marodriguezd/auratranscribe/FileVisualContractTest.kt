package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the file-transcription screen after its
 * wave-8 migration (§3.12, Fase B of the approved migration,
 * §4.2), in the [RepoSource] pattern of the other contract
 * suites: the properties no JVM seam can exercise — the composed
 * host, the result card's seat, the stacked actions, the retired
 * classic layout — are pinned against the sources. The activity's
 * flow itself stays device-verified (§11.4), as it was over the
 * classic layout.
 */
class FileVisualContractTest {

    private fun screenSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/file/TranscribeFileScreen.kt"
    )

    private fun activitySource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "TranscribeFileActivity.kt"
    )

    @Test
    fun theActivityHostsTheComposedScreenOnTheCanvas() {
        val source = activitySource()
        assertTrue(source.contains("setContent {"))
        assertTrue(source.contains("AuraTheme {"))
        assertTrue(source.contains("AuraAuroraShell {"))
        assertTrue(source.contains("TranscribeFileScreen("))
        assertFalse(source.contains("setContentView"))
        assertFalse(source.contains("findViewById"))
        assertFalse(source.contains("R.layout.transcribe_file_activity"))
    }

    @Test
    fun theResultCardWearsTheCardExpMonolithSeat() {
        // §3.12: the result rests in the elevated monolith at the
        // CardExp span — the seat the classic card's Lamé
        // drawable painted in Fase A.
        val source = screenSource()
        assertTrue(source.contains("AuraSurface("))
        assertTrue(source.contains("shape = AuraSquircleCardExp"))
        assertTrue(source.contains("tier = AuraSurfaceTier.MonolithElevated"))
    }

    @Test
    fun theActionsAreTheKitStack() {
        // Copy is the affirmative action; Cancel, Save SRT and
        // Share SRT are the secondary seat — stacked vertically,
        // the D-27 order the horizontal row could never hold.
        val source = screenSource()
        assertTrue(source.contains("AuraButton(onClick = onCopy)"))
        assertTrue(source.contains("R.string.file_copy_to_clipboard"))
        assertTrue(source.contains("AuraSecondaryButton("))
        assertTrue(source.contains("onClick = onCancel"))
        assertTrue(source.contains("AuraSecondaryButton(onClick = onSaveSrt)"))
        assertTrue(source.contains("AuraSecondaryButton(onClick = onShareSrt)"))
        assertTrue(source.contains("R.string.file_save_srt"))
        assertTrue(source.contains("R.string.file_share_srt"))
    }

    @Test
    fun theProgressSeatIsTheIndeterminateSpinnerInPrimary() {
        // The flow reports no percentage: the seat is the
        // indeterminate indicator in `primary` over the status
        // line, as the classic bar showed the phase.
        val source = screenSource()
        assertTrue(source.contains("CircularProgressIndicator("))
        assertTrue(source.contains("color = MaterialTheme.colorScheme.primary"))
    }

    @Test
    fun theDrawableKeepsNoResultCardFactory() {
        // The resultCard factory's only consumer was this
        // screen's classic layout; both retired together.
        val drawable = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "AuraSquircleDrawable.kt"
        )
        assertFalse(drawable.contains("fun resultCard"))
    }

    @Test
    fun theNativeCallbackContractIsUntouched() {
        // §6: the migration changes the render path only — the
        // JNI callbacks Rust invokes by name keep their names
        // and signatures.
        val source = activitySource()
        assertTrue(source.contains("fun onStatusUpdate(status: String?)"))
        assertTrue(source.contains("fun onStatusUpdate(status: String?, opId: Int)"))
        assertTrue(source.contains("fun onTextTranscribed(text: String?, opId: Int)"))
        assertTrue(source.contains("private external fun initNative"))
    }
}
