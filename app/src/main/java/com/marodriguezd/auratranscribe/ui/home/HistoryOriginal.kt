package com.marodriguezd.auratranscribe.ui.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration

/**
 * The history entry's original view (piece M7c): the pre-correction
 * text with the terms the proximity stage replaced underlined in
 * the house primary, each one tappable into the fix sheet.
 *
 * A substitution underlines only when its heard side is found
 * verbatim in the text, searched from a moving cursor so repeated
 * phrases claim successive occurrences in order; a heard side the
 * cleanup moved out of the text simply gets no underline — the view
 * never marks a span it cannot place exactly.
 */
fun substitutionRanges(
    text: String,
    pairs: List<Pair<String, String>>,
): List<Pair<IntRange, Int>> {
    val result = ArrayList<Pair<IntRange, Int>>()
    var cursor = 0
    for ((index, pair) in pairs.withIndex()) {
        val heard = pair.first
        if (heard.isEmpty()) continue
        val start = text.indexOf(heard, cursor)
        if (start < 0) continue
        val end = start + heard.length
        result.add((start until end) to index)
        cursor = end
    }
    return result
}

/** [text] with each placed substitution as an underlined link. */
fun buildOriginalAnnotated(
    text: String,
    pairs: List<Pair<String, String>>,
    linkColor: Color,
    onFixPair: (Int) -> Unit,
): AnnotatedString {
    val ranges = substitutionRanges(text, pairs)
    return buildAnnotatedString {
        append(text)
        for ((range, pairIndex) in ranges) {
            addLink(
                LinkAnnotation.Clickable(
                    tag = "pair-$pairIndex",
                    styles = TextLinkStyles(
                        SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                        )
                    ),
                ) { onFixPair(pairIndex) },
                start = range.first,
                end = range.last + 1,
            )
        }
    }
}
