package com.marodriguezd.auratranscribe

import java.util.EnumSet
import java.util.Locale

/**
 * Which catalog model each dictation surface is best served by, and how
 * an installed `.gguf` file maps back to one of those picks.
 *
 * The mapping is the one the first-run chooser already states in
 * `model_choice_nano` / `model_choice_nemotron`:
 *
 * - **Floating bubble** — Cohere Transcribe 2 Nano: no live streaming,
 *   each finished phrase is transcribed at once, which keeps the
 *   bubble fast and light. (The pick was Parakeet TDT 0.6B v3 until
 *   the 1.3.10 Nano migration, 2026-12-20; Parakeet stays in the
 *   catalog as a downloadable alternative with no surface role.)
 * - **Voice keyboard (IME) and live dictation** — Nemotron 3.5:
 *   the streaming model, showing words while the user speaks.
 *
 * This is deliberately separate from [ModelRecommendation]:
 * that class answers "which of the two should *this phone*
 * download first" (RAM tier + performance cores), while this one
 * answers "which surface is a model *for*". The two combine in
 * the UI: a model can carry its surface badge and, when it is also the
 * phone's pick, the device "Recommended" badge.
 *
 * Filename recognition is conservative on purpose. It only resolves
 * the two surface models, from the distinctive tokens of their upstream
 * file names (any quantisation suffix counts: the first-run
 * `Q4_K_M` / `Q8_0` files and a hand-imported `Q5_K_M` Nemotron are
 * the same model family). Any other file resolves to `null` and
 * gets no surface badge: an arbitrary import's identity is not guessed,
 * the same reason installed files get no per-language grade (see
 * `docs/ui/model-picker-grades.md` §1).
 */
object ModelSurfaceRecommendation {

    /** A dictation surface a model can be the recommended pick for. */
    enum class Surface { BUBBLE, KEYBOARD }

    /** One badge an installed-model row or pack row can carry. */
    enum class Badge { FOR_BUBBLE, FOR_KEYBOARD, FOR_DEVICE }

    /** Model key of the floating-bubble pick. */
    const val BUBBLE_MODEL_KEY: String = ModelLanguageGrades.COHERE

    /** Model key of the voice-keyboard / live-dictation pick. */
    const val KEYBOARD_MODEL_KEY: String = ModelLanguageGrades.NEMOTRON

    /** The surface a catalog model is the pick for, or null. */
    @JvmStatic
    fun surfaceForKey(modelKey: String?): Surface? {
        if (BUBBLE_MODEL_KEY == modelKey) return Surface.BUBBLE
        if (KEYBOARD_MODEL_KEY == modelKey) return Surface.KEYBOARD
        return null
    }

    /** The catalog model key that is the pick for a surface. */
    @JvmStatic
    fun keyForSurface(surface: Surface?): String? {
        if (surface == null) return null
        return if (surface == Surface.BUBBLE) BUBBLE_MODEL_KEY else KEYBOARD_MODEL_KEY
    }

    /**
     * Catalog model key for an installed `.gguf` file name, or
     * null when the name does not unambiguously identify one of the two
     * surface models. Matching is case-insensitive on the file name
     * only (no path), and quantisation-agnostic.
     */
    @JvmStatic
    fun keyForFileName(fileName: String?): String? {
        if (fileName == null) return null
        val name = fileName.lowercase(Locale.ROOT)
        if (name.contains("nemotron")) return ModelLanguageGrades.NEMOTRON
        if (name.contains("cohere") && name.contains("nano")) {
            return ModelLanguageGrades.COHERE
        }
        return null
    }

    /**
     * Badges for a model: its surface badge (if it is a surface pick)
     * plus [Badge.FOR_DEVICE] when it is also the phone's
     * recommended model (`deviceRecommendedKey`, from
     * [ModelRecommendation]). Iteration order is surface first,
     * device second, so a composed line reads naturally.
     */
    @JvmStatic
    fun badgesFor(modelKey: String?, deviceRecommendedKey: String?): EnumSet<Badge> {
        val badges = EnumSet.noneOf(Badge::class.java)
        if (modelKey == null) return badges
        val surface = surfaceForKey(modelKey)
        if (surface == Surface.BUBBLE) badges.add(Badge.FOR_BUBBLE)
        if (surface == Surface.KEYBOARD) badges.add(Badge.FOR_KEYBOARD)
        if (modelKey == deviceRecommendedKey) badges.add(Badge.FOR_DEVICE)
        return badges
    }
}
