package com.marodriguezd.auratranscribe

import java.util.Locale

/**
 * The downloaded-pack management policy (live-subtitles design,
 * Pieza 6b; grill T4): translation packs download on first use and
 * the user can delete them. What ML Kit actually stores — and the
 * only thing its remote-model API enumerates — is one model per
 * language ([com.google.mlkit.nl.translate.TranslateRemoteModel]
 * carries a single language), so the management unit is the
 * language pack: a pair's translation draws on the packs of its
 * two ends, and deleting a language removes it for every pair
 * that uses it. It downloads again on the next first use, exactly
 * as T4's download rule already works.
 *
 * This policy is the pure half of the surface: given the raw
 * language codes the store reports, it decides what the start
 * screen lists — only languages the subtitle engine can serve,
 * once each, in a stable order — and whether a deletion may run
 * at all. The store seam ([SubtitlePackStore]) and the screen
 * stay thin over it; the policy is JVM-tested.
 */
object SubtitlePackPolicy {

    /**
     * The listable language codes in [rawCodes] (the store's
     * report, unfiltered): blanks and nulls dropped, codes the
     * subtitle engine cannot serve dropped (the remote-model
     * store is ML Kit-wide, so a model this app never downloaded
     * for subtitles must not surface as a deletable subtitle
     * pack), duplicates collapsed, the rest sorted by code so the
     * list is stable across refreshes.
     */
    @JvmStatic
    fun listableCodes(rawCodes: Collection<String?>): List<String> {
        val out = ArrayList<String>()
        for (raw in rawCodes) {
            val code = raw?.trim()?.lowercase(Locale.ROOT) ?: continue
            if (code.isEmpty()) continue
            if (!OnDeviceSubtitleTranslator.isSupportedCode(code)) continue
            if (!out.contains(code)) out.add(code)
        }
        out.sort()
        return out
    }

    /**
     * Whether a pack deletion may run: never while a subtitle
     * session is active. The session's translator is its own
     * instance with its own bookkeeping, and the model files are
     * shared — deleting a pack under a live session would pull
     * the files from under its translations. The surface declares
     * the block instead (the session note) and the action stays
     * available again as soon as the session ends.
     */
    @JvmStatic
    fun deletionAllowed(sessionActive: Boolean): Boolean = !sessionActive
}
