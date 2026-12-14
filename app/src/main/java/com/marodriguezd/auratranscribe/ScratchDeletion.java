package com.marodriguezd.auratranscribe;

/**
 * The text math of taking back the bubble's last insertion when the
 * user dictates the scratch command ("borra eso" / "scratch that") as
 * its own dictation. The deterministic cleanup can only scratch inside
 * one text; reaching the delivery before it happens on the surface,
 * and this is the pure part of that reach: given the field's current
 * text and the exact string the bubble last inserted, compute the
 * field without it.
 *
 * <p>Deliberately conservative — the removal only fires in shapes
 * where the inserted span is certainly the delivery being taken back:
 * the inserted text is a suffix of the field (the normal shape: the
 * paste landed at the caret and nothing came after it), or its last
 * occurrence is followed by nothing but whitespace. Anything else —
 * the user typed real text after the insertion, edited inside it, or
 * the field no longer holds it — returns {@code null} and nothing is
 * deleted: a scratch that cannot be sure it is removing the right
 * text removes nothing.
 */
final class ScratchDeletion {

    private ScratchDeletion() {
    }

    /** A successful removal: the field's new text and the caret
     * position (the index the removed span started at). */
    static final class Result {
        final String text;
        final int caret;

        Result(String text, int caret) {
            this.text = text;
            this.caret = caret;
        }
    }

    static Result withoutLastInsertion(String currentText, String insertedText) {
        if (currentText == null || insertedText == null || insertedText.isEmpty()) {
            return null;
        }
        if (currentText.endsWith(insertedText)) {
            int caret = currentText.length() - insertedText.length();
            return new Result(currentText.substring(0, caret), caret);
        }
        int start = currentText.lastIndexOf(insertedText);
        if (start < 0) return null;
        String tail = currentText.substring(start + insertedText.length());
        if (!tail.trim().isEmpty()) return null;
        return new Result(currentText.substring(0, start), start);
    }
}
