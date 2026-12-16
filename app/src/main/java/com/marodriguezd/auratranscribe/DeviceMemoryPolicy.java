package com.marodriguezd.auratranscribe;

public final class DeviceMemoryPolicy {
    public static final int BASELINE_CONTEXT_SIZE = 1024;
    public static final int BASELINE_THREADS = 4;
    public static final long BASELINE_IDLE_UNLOAD_MS = 0L;
    public static final long MID_IDLE_UNLOAD_MS = 90_000L;
    public static final long HIGH_IDLE_UNLOAD_MS = 180_000L;
    public static final long TWO_MINUTES_IDLE_UNLOAD_MS = 120_000L;
    public static final long FIVE_MINUTES_IDLE_UNLOAD_MS = 300_000L;
    /** Sentinel delay meaning "never unload for idleness": no unload is
     *  scheduled at all. Memory-trim, provider and model-removal unloads
     *  are separate paths and still apply. */
    public static final long NEVER_IDLE_UNLOAD_MS = -1L;
    public static final long MIB = 1024L * 1024L;
    public static final long GIB = 1024L * MIB;
    public static final long BASELINE_RAM_MAX_BYTES = 4L * GIB + 512L * MIB;
    public static final long MID_RAM_MAX_BYTES = 6L * GIB + 512L * MIB;
    public static final long BASELINE_FITS_MAX_BYTES = 600L * MIB;
    public static final long BASELINE_TIGHT_MAX_BYTES = 950L * MIB;
    public static final long MID_FITS_MAX_BYTES = 1_200L * MIB;
    public static final long MID_TIGHT_MAX_BYTES = 1_800L * MIB;
    public static final long HIGH_FITS_MAX_BYTES = 2_400L * MIB;
    public static final long HIGH_TIGHT_MAX_BYTES = 3_600L * MIB;
    public static final int MIN_ADAPTIVE_TOKENS = 48;
    public static final int MAX_ADAPTIVE_TOKENS = 512;

    public enum RamTier { BASELINE_4GB, MID_6GB, HIGH_8GB_PLUS }
    public enum ModelFit { FITS, TIGHT_WARNING, TOO_LARGE }

    /**
     * The user's idle-unload choice for the local refinement model.
     * {@link #UNSET} is "no choice stored": the per-tier policy
     * ({@link #idleUnloadDelayMs(RamTier)}) decides, exactly as before
     * this setting existed. Any other value overrides the tier policy.
     */
    public enum IdleUnloadPreference { UNSET, IMMEDIATE, TWO_MINUTES, FIVE_MINUTES, NEVER }

    private DeviceMemoryPolicy() { }

    public static RamTier classifyTier(long totalRamBytes, boolean isLowRamDevice) {
        if (isLowRamDevice || totalRamBytes <= 0L || totalRamBytes <= BASELINE_RAM_MAX_BYTES) {
            return RamTier.BASELINE_4GB;
        }
        return totalRamBytes <= MID_RAM_MAX_BYTES ? RamTier.MID_6GB : RamTier.HIGH_8GB_PLUS;
    }

    public static ModelFit evaluateModelFit(RamTier tier, long modelSizeBytes) {
        if (modelSizeBytes <= 0L) return ModelFit.FITS;
        switch (tier != null ? tier : RamTier.BASELINE_4GB) {
            case HIGH_8GB_PLUS:
                return modelSizeBytes <= HIGH_FITS_MAX_BYTES ? ModelFit.FITS
                        : modelSizeBytes <= HIGH_TIGHT_MAX_BYTES ? ModelFit.TIGHT_WARNING
                        : ModelFit.TOO_LARGE;
            case MID_6GB:
                return modelSizeBytes <= MID_FITS_MAX_BYTES ? ModelFit.FITS
                        : modelSizeBytes <= MID_TIGHT_MAX_BYTES ? ModelFit.TIGHT_WARNING
                        : ModelFit.TOO_LARGE;
            default:
                return modelSizeBytes <= BASELINE_FITS_MAX_BYTES ? ModelFit.FITS
                        : modelSizeBytes <= BASELINE_TIGHT_MAX_BYTES ? ModelFit.TIGHT_WARNING
                        : ModelFit.TOO_LARGE;
        }
    }

    public static long idleUnloadDelayMs(RamTier tier) {
        switch (tier != null ? tier : RamTier.BASELINE_4GB) {
            case HIGH_8GB_PLUS: return HIGH_IDLE_UNLOAD_MS;
            case MID_6GB: return MID_IDLE_UNLOAD_MS;
            default: return BASELINE_IDLE_UNLOAD_MS;
        }
    }

    /**
     * The delay that actually applies after a local refinement: the
     * user's stored choice when they made one, the per-tier policy
     * otherwise. {@link IdleUnloadPreference#NEVER} resolves to
     * {@link #NEVER_IDLE_UNLOAD_MS}, which callers must treat as "do
     * not schedule an idle unload" rather than as a delay.
     */
    public static long effectiveIdleUnloadDelayMs(IdleUnloadPreference preference, RamTier tier) {
        switch (preference != null ? preference : IdleUnloadPreference.UNSET) {
            case IMMEDIATE: return BASELINE_IDLE_UNLOAD_MS;
            case TWO_MINUTES: return TWO_MINUTES_IDLE_UNLOAD_MS;
            case FIVE_MINUTES: return FIVE_MINUTES_IDLE_UNLOAD_MS;
            case NEVER: return NEVER_IDLE_UNLOAD_MS;
            default: return idleUnloadDelayMs(tier);
        }
    }

    /** Parses the stored marker value; anything unrecognised is UNSET. */
    public static IdleUnloadPreference parseIdleUnloadPreference(String raw) {
        if (raw == null) return IdleUnloadPreference.UNSET;
        switch (raw.trim()) {
            case "immediate": return IdleUnloadPreference.IMMEDIATE;
            case "2min": return IdleUnloadPreference.TWO_MINUTES;
            case "5min": return IdleUnloadPreference.FIVE_MINUTES;
            case "never": return IdleUnloadPreference.NEVER;
            default: return IdleUnloadPreference.UNSET;
        }
    }

    /** The marker value to store for a choice; UNSET stores empty,
     *  which deletes the marker file (the pre-setting state). */
    public static String idleUnloadPreferenceMarkerValue(IdleUnloadPreference preference) {
        switch (preference != null ? preference : IdleUnloadPreference.UNSET) {
            case IMMEDIATE: return "immediate";
            case TWO_MINUTES: return "2min";
            case FIVE_MINUTES: return "5min";
            case NEVER: return "never";
            default: return "";
        }
    }

    public static int computeAdaptiveMaxTokens(int preparedChars, boolean isVoiceEditMode,
                                               int hardMaxTokens) {
        int upper = Math.min(hardMaxTokens > 0 ? hardMaxTokens : MAX_ADAPTIVE_TOKENS,
                MAX_ADAPTIVE_TOKENS);
        if (isVoiceEditMode) return upper;
        int estimated = (int) Math.ceil(Math.max(0, preparedChars) / 2.2) + 32;
        return Math.max(Math.min(MIN_ADAPTIVE_TOKENS, upper), Math.min(upper, estimated));
    }
}
