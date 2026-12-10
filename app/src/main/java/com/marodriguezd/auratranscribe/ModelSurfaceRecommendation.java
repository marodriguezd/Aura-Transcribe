package com.marodriguezd.auratranscribe;

import java.util.EnumSet;
import java.util.Locale;

/**
 * Which catalog model each dictation surface is best served by, and how
 * an installed {@code .gguf} file maps back to one of those picks.
 *
 * <p>The mapping is the one the first-run chooser already states in
 * {@code model_choice_parakeet} / {@code model_choice_nemotron}:
 *
 * <ul>
 *   <li><b>Floating bubble</b> — Parakeet TDT 0.6B v3: no live streaming,
 *       each finished phrase is transcribed at once, which keeps the
 *       bubble fast and light.</li>
 *   <li><b>Voice keyboard (IME) and live dictation</b> — Nemotron 3.5:
 *       the streaming model, showing words while the user speaks.</li>
 * </ul>
 *
 * <p>This is deliberately separate from {@link ModelRecommendation}:
 * that class answers "which of the two should <em>this phone</em>
 * download first" (RAM tier + performance cores), while this one
 * answers "which surface is a model <em>for</em>". The two combine in
 * the UI: a model can carry its surface badge and, when it is also the
 * phone's pick, the device "Recommended" badge.
 *
 * <p>Filename recognition is conservative on purpose. It only resolves
 * the two surface models, from the distinctive tokens of their upstream
 * file names (any quantisation suffix counts: the first-run
 * {@code Q4_K_M} files and a hand-imported {@code Q5_K_M} Nemotron are
 * the same model family). Any other file resolves to {@code null} and
 * gets no surface badge: an arbitrary import's identity is not guessed,
 * the same reason installed files get no per-language grade (see
 * {@code docs/ui/model-picker-grades.md} §1).
 */
public final class ModelSurfaceRecommendation {

    /** A dictation surface a model can be the recommended pick for. */
    public enum Surface { BUBBLE, KEYBOARD }

    /** One badge an installed-model row or pack row can carry. */
    public enum Badge { FOR_BUBBLE, FOR_KEYBOARD, FOR_DEVICE }

    /** Model key of the floating-bubble pick. */
    public static final String BUBBLE_MODEL_KEY = ModelLanguageGrades.PARAKEET_V3;

    /** Model key of the voice-keyboard / live-dictation pick. */
    public static final String KEYBOARD_MODEL_KEY = ModelLanguageGrades.NEMOTRON;

    private ModelSurfaceRecommendation() { }

    /** The surface a catalog model is the pick for, or null. */
    public static Surface surfaceForKey(String modelKey) {
        if (BUBBLE_MODEL_KEY.equals(modelKey)) return Surface.BUBBLE;
        if (KEYBOARD_MODEL_KEY.equals(modelKey)) return Surface.KEYBOARD;
        return null;
    }

    /** The catalog model key that is the pick for a surface. */
    public static String keyForSurface(Surface surface) {
        if (surface == null) return null;
        return surface == Surface.BUBBLE ? BUBBLE_MODEL_KEY : KEYBOARD_MODEL_KEY;
    }

    /**
     * Catalog model key for an installed {@code .gguf} file name, or
     * null when the name does not unambiguously identify one of the two
     * surface models. Matching is case-insensitive on the file name
     * only (no path), and quantisation-agnostic.
     */
    public static String keyForFileName(String fileName) {
        if (fileName == null) return null;
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.contains("nemotron")) return ModelLanguageGrades.NEMOTRON;
        if (name.contains("parakeet") && name.contains("v3")) {
            return ModelLanguageGrades.PARAKEET_V3;
        }
        return null;
    }

    /**
     * Badges for a model: its surface badge (if it is a surface pick)
     * plus {@link Badge#FOR_DEVICE} when it is also the phone's
     * recommended model ({@code deviceRecommendedKey}, from
     * {@link ModelRecommendation}). Iteration order is surface first,
     * device second, so a composed line reads naturally.
     */
    public static EnumSet<Badge> badgesFor(String modelKey, String deviceRecommendedKey) {
        EnumSet<Badge> badges = EnumSet.noneOf(Badge.class);
        if (modelKey == null) return badges;
        Surface surface = surfaceForKey(modelKey);
        if (surface == Surface.BUBBLE) badges.add(Badge.FOR_BUBBLE);
        if (surface == Surface.KEYBOARD) badges.add(Badge.FOR_KEYBOARD);
        if (modelKey.equals(deviceRecommendedKey)) badges.add(Badge.FOR_DEVICE);
        return badges;
    }
}
