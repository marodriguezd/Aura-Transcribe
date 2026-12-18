package com.marodriguezd.auratranscribe.ui.dictionary

import com.marodriguezd.auratranscribe.CorrectionLearner

/**
 * How one line of the pairs list renders as a correction card
 * (DV-6.2, C1): a line the pipeline reads as a pair — the
 * canonical [CorrectionLearner.parsePair] reading, the very one
 * the corrector applies at delivery — shows its two forms with
 * the arrow between them, the misheard form muted and the
 * intended one plain. Any other line shows as it is: a plain
 * word the editor accepted (the terms migration claims it on
 * the next load), a dangling `=>` a hand-edited file left
 * behind, a comment. No arrow is invented for it, and the
 * stored line is never rewritten here — display only.
 */
sealed interface DictionaryWordCard {

    /** A `wrong => right` pair, both sides trimmed. */
    data class Pair(val wrong: String, val right: String) : DictionaryWordCard

    /** A line that is not a pair, shown verbatim. */
    data class Single(val text: String) : DictionaryWordCard
}

object DictionaryWordPresentation {

    fun cardFor(line: String): DictionaryWordCard {
        val pair = CorrectionLearner.parsePair(line)
        return if (pair != null) {
            DictionaryWordCard.Pair(pair[0], pair[1])
        } else {
            DictionaryWordCard.Single(line)
        }
    }
}
