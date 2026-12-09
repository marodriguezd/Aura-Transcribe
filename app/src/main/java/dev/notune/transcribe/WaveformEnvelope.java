package dev.notune.transcribe;

/**
 * Pure shaping math behind {@link WaveformView}.
 *
 * <p>Each bar gets a symmetric weight envelope (the centre bars move most, the
 * edges stay quieter) modulated by a slow sine so the row never looks like a
 * single scalar stretched across fixed slots. A one-pole follower then snaps the
 * bars up on a fast attack and lets them fall with a slower decay, which is what
 * makes speech read as living motion instead of a level meter. Everything here
 * is allocation-free so {@code onDraw()} can call it every frame.</p>
 */
final class WaveformEnvelope {
    static final int BAR_COUNT = 9;

    /** Gentle breathing amplitude shown while there is no audio level yet. */
    static final float IDLE_LEVEL = 0.16f;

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

    /** Target amplitude for one bar at the given input level and time. */
    static float target(float level, int index, int count, float timeSeconds) {
        if (level <= 0f) return 0f;
        float clamped = Math.min(1f, level);
        return clamped * weight(index, count) * organic(index, timeSeconds);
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
