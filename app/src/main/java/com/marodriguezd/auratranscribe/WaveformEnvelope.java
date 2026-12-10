package com.marodriguezd.auratranscribe;

/**
 * Pure shaping math behind {@link WaveformView}.
 *
 * <p>The engine reports a linear level ({@code clamp(rms * 6, 0, 1)}, one
 * callback every ~50 ms). Normal speech lands low in that range, so the level
 * first passes through {@link #shape(float)}: a display gain plus an
 * exponential soft saturation that expands quiet speech into the visible
 * range while loud peaks approach — but never pin at — full height. Each bar
 * then gets a symmetric weight envelope (the centre bars move most, the edges
 * stay quieter) modulated by a slow sine so the row never looks like a single
 * scalar stretched across fixed slots. A one-pole follower then snaps the bars
 * up on a fast attack and lets them fall with a slower decay, which is what
 * makes speech read as living motion instead of a level meter. Everything
 * here is allocation-free so {@code onDraw()} can call it every frame.</p>
 */
final class WaveformEnvelope {
    static final int BAR_COUNT = 9;

    /** Gentle breathing amplitude shown while there is no audio level yet. */
    static final float IDLE_LEVEL = 0.16f;

    /** Display gain applied to the engine level before soft saturation. */
    static final float DISPLAY_GAIN = 1.75f;
    /** Soft-knee rate of the saturator: higher compresses the top end more. */
    static final float SOFT_KNEE = 2.2f;

    /** 1/s: the bars reach a new peak almost immediately. */
    private static final float ATTACK_RATE = 45f;
    /** 1/s: falling is visibly slower, so the wave keeps breathing. */
    private static final float DECAY_RATE = 12f;
    private static final float ORGANIC_SPEED = 6f;
    private static final float ORGANIC_DEPTH = 0.2f;
    private static final float EDGE_FLOOR = 0.45f;

    private WaveformEnvelope() {
    }

    /** Symmetric weight in {@code [EDGE_FLOOR, 1]}, peaking on the centre bar. */
    static float weight(int index, int count) {
        if (count <= 1) return 1f;
        float half = (count - 1) / 2f;
        float distance = Math.abs(index - half) / half;
        return 1f - (1f - EDGE_FLOOR) * distance * distance;
    }

    /** Slow per-bar modulation in {@code [1 - ORGANIC_DEPTH, 1]}. */
    static float organic(int index, float timeSeconds) {
        float phase = index * 1.7f;
        float wave = (float) Math.sin(timeSeconds * ORGANIC_SPEED + phase);
        return 1f - ORGANIC_DEPTH * (1f - wave) * 0.5f;
    }

    /**
     * Display shaping for one engine level: gain plus soft saturation,
     * {@code 1 - exp(-SOFT_KNEE * DISPLAY_GAIN * level)} on the clamped
     * level. Monotonic, exactly 0 at silence, and always below 1, so normal
     * speech (engine level ~0.15–0.45) lands at ~0.44–0.82 while a full-scale
     * peak reaches ~0.98 without ever clipping flat.
     */
    static float shape(float level) {
        if (level <= 0f) return 0f;
        float gained = Math.min(1f, level) * DISPLAY_GAIN;
        return 1f - (float) Math.exp(-SOFT_KNEE * gained);
    }

    /** Target amplitude for one bar at the given input level and time. */
    static float target(float level, int index, int count, float timeSeconds) {
        if (level <= 0f) return 0f;
        return shape(level) * weight(index, count) * organic(index, timeSeconds);
    }

    /** Target amplitude for one bar while idle (no audio level yet). */
    static float idleTarget(int index, int count, float timeSeconds) {
        return IDLE_LEVEL * weight(index, count) * organic(index, timeSeconds);
    }

    /** Advances one bar towards its target with a fast attack and a slow decay. */
    static float advance(float current, float target, float dtSeconds) {
        if (dtSeconds <= 0f) return current;
        float rate = target > current ? ATTACK_RATE : DECAY_RATE;
        float blend = 1f - (float) Math.exp(-rate * dtSeconds);
        return current + (target - current) * blend;
    }
}
