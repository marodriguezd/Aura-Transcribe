package com.marodriguezd.auratranscribe

/**
 * The text math of taking back the bubble's last insertion when the
 * user dictates the scratch command ("borra eso" / "scratch that") as
 * its own dictation. The deterministic cleanup can only scratch inside
 * one text; reaching the delivery before it happens on the surface,
 * and this is the pure part of that reach: given the field's current
 * text and the exact string the bubble last inserted, compute the
 * field without it.
 *
 * Deliberately conservative — the removal only fires in shapes
 * where the inserted span is certainly the delivery being taken back:
 * the inserted text is a suffix of the field (the normal shape: the
 * paste landed at the caret and nothing came after it), or its last
 * occurrence is followed by nothing but whitespace. Anything else —
 * the user typed real text after the insertion, edited inside it, or
 * the field no longer holds it — returns `null` and nothing is
 * deleted: a scratch that cannot be sure it is removing the right
 * text removes nothing.
 */
object ScratchDeletion {

    /** A successful removal: the field's new text and the caret
     * position (the index the removed span started at). */
    class Result(
        @JvmField val text: String,
        @JvmField val caret: Int
    )

    @JvmStatic
    fun withoutLastInsertion(currentText: String?, insertedText: String?): Result? {
        if (currentText == null || insertedText == null || insertedText.isEmpty()) {
            return null
        }
        if (currentText.endsWith(insertedText)) {
            val caret = currentText.length - insertedText.length
            return Result(currentText.substring(0, caret), caret)
        }
        val start = currentText.lastIndexOf(insertedText)
        if (start < 0) return null
        val tail = currentText.substring(start + insertedText.length)
        if (tail.trim { it <= ' ' }.isNotEmpty()) return null
        return Result(currentText.substring(0, start), start)
    }
}
