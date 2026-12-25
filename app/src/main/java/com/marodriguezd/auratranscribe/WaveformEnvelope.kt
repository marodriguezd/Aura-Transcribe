package com.marodriguezd.auratranscribe

/**
 * Pure shaping math behind the bubble's live waveform: written for
 * the original `WaveformView` (removed in the escoba; its last
 * version lives in git history), now driving the Compose port in
 * `BubblePill`.
 *
 * The engine reports a linear level (`clamp(rms * 6, 0, 1)`, one
 * callback every ~50 ms). Normal speech lands low in that range, so the level
 * first passes through [shape]: a display gain plus an exponential soft
 * saturation that expands quiet speech into the visible range while loud
 * peaks approach — but never pin at — full height. Each bar then gets a
 * symmetric weight envelope (the centre bars move most, the edges stay
 * quieter) modulated by a slow sine so the row never looks like a single
 * scalar stretched across fixed slots. A one-pole follower then snaps the
 * bars up on a fast attack and lets them fall with a slower decay, which is
 * what makes speech read as living motion instead of a level meter.
 * Everything here is allocation-free so `onDraw()` can call it every frame.
 */
object WaveformEnvelope {

    const val BAR_COUNT = 9

    /** Gentle breathing amplitude shown while there is no audio level yet. */
    const val IDLE_LEVEL = 0.16f

    /** Display gain applied to the engine level before soft saturation. */
    const val DISPLAY_GAIN = 1.75f

    /** Soft-knee rate of the saturator: higher compresses the top end more. */
    const val SOFT_KNEE = 2.2f

    /** 1/s: the bars reach a new peak almost immediately. */
    private const val ATTACK_RATE = 45f

    /** 1/s: falling is visibly slower, so the wave keeps breathing. */
    private const val DECAY_RATE = 12f
    private const val ORGANIC_SPEED = 6f
    private const val ORGANIC_DEPTH = 0.2f
    private const val EDGE_FLOOR = 0.45f

    /** Cap on the silent bar height, as a fraction of the strip. */
    private const val MIN_HEIGHT_FRACTION = 0.34f

    /** Symmetric weight in `[EDGE_FLOOR, 1]`, peaking on the centre bar. */
    @JvmStatic
    fun weight(index: Int, count: Int): Float {
        if (count <= 1) return 1f
        val half = (count - 1) / 2f
        val distance = Math.abs(index - half) / half
        return 1f - (1f - EDGE_FLOOR) * distance * distance
    }

    /** Slow per-bar modulation in `[1 - ORGANIC_DEPTH, 1]`. */
    @JvmStatic
    fun organic(index: Int, timeSeconds: Float): Float {
        val phase = index * 1.7f
        val wave = Math.sin((timeSeconds * ORGANIC_SPEED + phase).toDouble()).toFloat()
        return 1f - ORGANIC_DEPTH * (1f - wave) * 0.5f
    }

    /**
     * Display shaping for one engine level: gain plus soft saturation,
     * `1 - exp(-SOFT_KNEE * DISPLAY_GAIN * level)` on the clamped
     * level. Monotonic, exactly 0 at silence, and always below 1, so normal
     * speech (engine level ~0.15–0.45) lands at ~0.44–0.82 while a full-scale
     * peak reaches ~0.98 without ever clipping flat.
     */
    @JvmStatic
    fun shape(level: Float): Float {
        if (level <= 0f) return 0f
        val gained = minOf(1f, level) * DISPLAY_GAIN
        return 1f - Math.exp((-SOFT_KNEE * gained).toDouble()).toFloat()
    }

    /** Target amplitude for one bar at the given input level and time. */
    @JvmStatic
    fun target(level: Float, index: Int, count: Int, timeSeconds: Float): Float {
        if (level <= 0f) return 0f
        return shape(level) * weight(index, count) * organic(index, timeSeconds)
    }

    /** Target amplitude for one bar while idle (no audio level yet). */
    @JvmStatic
    fun idleTarget(index: Int, count: Int, timeSeconds: Float): Float =
        IDLE_LEVEL * weight(index, count) * organic(index, timeSeconds)

    /**
     * The height a bar rests at when its amplitude is zero: tall
     * enough to read as a capsule (`1.15 ×` the bar's width), but
     * never more than [MIN_HEIGHT_FRACTION] of the strip's height.
     * The cap is what keeps a wide strip alive (V6R): the IME
     * panel's waveform is full-width, so its bars are ~24 dp wide
     * and the width rule alone would park the minimum at ~27 dp of
     * a 36 dp strip — the envelope's whole dynamic range crushed
     * into the remaining ~6 dp, a row of dots that cannot visibly
     * move however live the level is. At the bubble's geometries
     * (56×24 dp pill, 28×18 dp card) the width rule stays the
     * smaller term, so the cap changes nothing there.
     */
    @JvmStatic
    fun minBarHeight(barWidth: Float, height: Float): Float =
        minOf(barWidth * 1.15f, height * MIN_HEIGHT_FRACTION)

    /** Advances one bar towards its target with a fast attack and a slow decay. */
    @JvmStatic
    fun advance(current: Float, target: Float, dtSeconds: Float): Float {
        if (dtSeconds <= 0f) return current
        val rate = if (target > current) ATTACK_RATE else DECAY_RATE
        val blend = 1f - Math.exp((-rate * dtSeconds).toDouble()).toFloat()
        return current + (target - current) * blend
    }
}
