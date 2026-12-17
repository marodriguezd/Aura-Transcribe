package com.marodriguezd.auratranscribe

object DeviceMemoryPolicy {
    const val BASELINE_CONTEXT_SIZE = 1024
    const val BASELINE_THREADS = 4
    const val BASELINE_IDLE_UNLOAD_MS = 0L
    const val MID_IDLE_UNLOAD_MS = 90_000L
    const val HIGH_IDLE_UNLOAD_MS = 180_000L
    const val TWO_MINUTES_IDLE_UNLOAD_MS = 120_000L
    const val FIVE_MINUTES_IDLE_UNLOAD_MS = 300_000L

    /** Sentinel delay meaning "never unload for idleness": no unload is
     *  scheduled at all. Memory-trim, provider and model-removal unloads
     *  are separate paths and still apply. */
    const val NEVER_IDLE_UNLOAD_MS = -1L
    const val MIB = 1024L * 1024L
    const val GIB = 1024L * MIB
    const val BASELINE_RAM_MAX_BYTES = 4L * GIB + 512L * MIB
    const val MID_RAM_MAX_BYTES = 6L * GIB + 512L * MIB
    const val BASELINE_FITS_MAX_BYTES = 600L * MIB
    const val BASELINE_TIGHT_MAX_BYTES = 950L * MIB
    const val MID_FITS_MAX_BYTES = 1_200L * MIB
    const val MID_TIGHT_MAX_BYTES = 1_800L * MIB
    const val HIGH_FITS_MAX_BYTES = 2_400L * MIB
    const val HIGH_TIGHT_MAX_BYTES = 3_600L * MIB
    const val MIN_ADAPTIVE_TOKENS = 48
    const val MAX_ADAPTIVE_TOKENS = 512

    enum class RamTier { BASELINE_4GB, MID_6GB, HIGH_8GB_PLUS }

    enum class ModelFit { FITS, TIGHT_WARNING, TOO_LARGE }

    /**
     * The user's idle-unload choice for the local refinement model.
     * [UNSET] is "no choice stored": the per-tier policy
     * ([idleUnloadDelayMs]) decides, exactly as before this setting
     * existed. Any other value overrides the tier policy.
     */
    enum class IdleUnloadPreference { UNSET, IMMEDIATE, TWO_MINUTES, FIVE_MINUTES, NEVER }

    @JvmStatic
    fun classifyTier(totalRamBytes: Long, isLowRamDevice: Boolean): RamTier {
        if (isLowRamDevice || totalRamBytes <= 0L || totalRamBytes <= BASELINE_RAM_MAX_BYTES) {
            return RamTier.BASELINE_4GB
        }
        return if (totalRamBytes <= MID_RAM_MAX_BYTES) RamTier.MID_6GB else RamTier.HIGH_8GB_PLUS
    }

    @JvmStatic
    fun evaluateModelFit(tier: RamTier?, modelSizeBytes: Long): ModelFit {
        if (modelSizeBytes <= 0L) return ModelFit.FITS
        return when (tier ?: RamTier.BASELINE_4GB) {
            RamTier.HIGH_8GB_PLUS ->
                if (modelSizeBytes <= HIGH_FITS_MAX_BYTES) {
                    ModelFit.FITS
                } else if (modelSizeBytes <= HIGH_TIGHT_MAX_BYTES) {
                    ModelFit.TIGHT_WARNING
                } else {
                    ModelFit.TOO_LARGE
                }
            RamTier.MID_6GB ->
                if (modelSizeBytes <= MID_FITS_MAX_BYTES) {
                    ModelFit.FITS
                } else if (modelSizeBytes <= MID_TIGHT_MAX_BYTES) {
                    ModelFit.TIGHT_WARNING
                } else {
                    ModelFit.TOO_LARGE
                }
            else ->
                if (modelSizeBytes <= BASELINE_FITS_MAX_BYTES) {
                    ModelFit.FITS
                } else if (modelSizeBytes <= BASELINE_TIGHT_MAX_BYTES) {
                    ModelFit.TIGHT_WARNING
                } else {
                    ModelFit.TOO_LARGE
                }
        }
    }

    @JvmStatic
    fun idleUnloadDelayMs(tier: RamTier?): Long =
        when (tier ?: RamTier.BASELINE_4GB) {
            RamTier.HIGH_8GB_PLUS -> HIGH_IDLE_UNLOAD_MS
            RamTier.MID_6GB -> MID_IDLE_UNLOAD_MS
            else -> BASELINE_IDLE_UNLOAD_MS
        }

    /**
     * The delay that actually applies after a local refinement: the
     * user's stored choice when they made one, the per-tier policy
     * otherwise. [IdleUnloadPreference.NEVER] resolves to
     * [NEVER_IDLE_UNLOAD_MS], which callers must treat as "do not
     * schedule an idle unload" rather than as a delay.
     */
    @JvmStatic
    fun effectiveIdleUnloadDelayMs(preference: IdleUnloadPreference?, tier: RamTier?): Long =
        when (preference ?: IdleUnloadPreference.UNSET) {
            IdleUnloadPreference.IMMEDIATE -> BASELINE_IDLE_UNLOAD_MS
            IdleUnloadPreference.TWO_MINUTES -> TWO_MINUTES_IDLE_UNLOAD_MS
            IdleUnloadPreference.FIVE_MINUTES -> FIVE_MINUTES_IDLE_UNLOAD_MS
            IdleUnloadPreference.NEVER -> NEVER_IDLE_UNLOAD_MS
            else -> idleUnloadDelayMs(tier)
        }

    /** Parses the stored marker value; anything unrecognised is UNSET. */
    @JvmStatic
    fun parseIdleUnloadPreference(raw: String?): IdleUnloadPreference {
        if (raw == null) return IdleUnloadPreference.UNSET
        return when (raw.trim()) {
            "immediate" -> IdleUnloadPreference.IMMEDIATE
            "2min" -> IdleUnloadPreference.TWO_MINUTES
            "5min" -> IdleUnloadPreference.FIVE_MINUTES
            "never" -> IdleUnloadPreference.NEVER
            else -> IdleUnloadPreference.UNSET
        }
    }

    /** The marker value to store for a choice; UNSET stores empty,
     *  which deletes the marker file (the pre-setting state). */
    @JvmStatic
    fun idleUnloadPreferenceMarkerValue(preference: IdleUnloadPreference?): String =
        when (preference ?: IdleUnloadPreference.UNSET) {
            IdleUnloadPreference.IMMEDIATE -> "immediate"
            IdleUnloadPreference.TWO_MINUTES -> "2min"
            IdleUnloadPreference.FIVE_MINUTES -> "5min"
            IdleUnloadPreference.NEVER -> "never"
            else -> ""
        }

    @JvmStatic
    fun computeAdaptiveMaxTokens(
        preparedChars: Int,
        isVoiceEditMode: Boolean,
        hardMaxTokens: Int,
    ): Int {
        val upper = minOf(
            if (hardMaxTokens > 0) hardMaxTokens else MAX_ADAPTIVE_TOKENS,
            MAX_ADAPTIVE_TOKENS,
        )
        if (isVoiceEditMode) return upper
        val estimated = (Math.ceil(maxOf(0, preparedChars) / 2.2) + 32).toInt()
        return maxOf(minOf(MIN_ADAPTIVE_TOKENS, upper), minOf(upper, estimated))
    }
}
