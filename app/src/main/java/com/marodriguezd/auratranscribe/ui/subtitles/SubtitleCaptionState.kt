package com.marodriguezd.auratranscribe.ui.subtitles

/**
 * Immutable snapshot of what the live-subtitle caption surface paints —
 * the Compose-era replacement for the service's `TextView.setText(...)`
 * calls.
 *
 * The snapshot carries the **visible window only**: the service has
 * already run every decision that produces it — the stabilizer
 * (`SubtitleDisplayStabilizer`), the committed/segment buffers, the
 * `CaptionWindow` offset math and the max-lines overflow cut — exactly
 * as it does today before touching the view. The composable windows
 * nothing and stabilizes nothing; it renders [text] and marks the
 * not-yet-final tail. That is what keeps the stabilizer the single
 * source of what is shown: there is no second implementation of its
 * decisions inside the composition to drift from it.
 *
 * [partialTailStart] is the index into [text] where the partial tail
 * begins — the same range the service once painted with a
 * `ForegroundColorSpan`. What the range *means* never changed; how
 * it is marked did, with the visual phase (DV-6.9): the tail now
 * renders in the house mint (the colour scheme's `secondary`)
 * instead of at the reduced alpha of
 * `SubtitleDisplayStabilizer.withPartialAlpha`. `-1` (or any value
 * outside the text) means everything visible is final. The status
 * lines (waiting for audio, the localised problem line) are plain
 * snapshots with no tail: the adapter picks the string, as the
 * service's call sites do today.
 *
 * Being a value type is load-bearing: pushing an equal snapshot into
 * the host's `StateFlow` is a no-op, so a partial callback that changes
 * nothing on screen (a render call with an unchanged tail, frequent in
 * translation mode) costs no recomposition — the Compose analogue of
 * `setText` with the same string being cheap in the View era.
 */
data class SubtitleCaptionState(
    val text: String = "",
    val partialTailStart: Int = -1,
) {
    companion object {
        /** Nothing to show yet (the state a fresh host starts with). */
        val EMPTY = SubtitleCaptionState()
    }
}
