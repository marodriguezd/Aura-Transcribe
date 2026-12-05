package dev.notune.transcribe;

public final class DeviceMemoryPolicy {
    public static final int BASELINE_CONTEXT_SIZE = 1024;
    public static final int BASELINE_THREADS = 4;
    public static final long BASELINE_IDLE_UNLOAD_MS = 0L;
    public static final long MID_IDLE_UNLOAD_MS = 90_000L;
    public static final long HIGH_IDLE_UNLOAD_MS = 180_000L;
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

    public enum RamTier {
        BASELINE_4GB,
        MID_6GB,
        HIGH_8GB_PLUS
    }

    public enum ModelFit {
        FITS,
        TIGHT_WARNING,
        TOO_LARGE
    }

    private DeviceMemoryPolicy() {
    }

    public static RamTier classifyTier(long totalRamBytes, boolean isLowRamDevice) {
        if (isLowRamDevice || totalRamBytes <= 0L || totalRamBytes <= BASELINE_RAM_MAX_BYTES) {
            return RamTier.BASELINE_4GB;
        }
        if (totalRamBytes <= MID_RAM_MAX_BYTES) {
            return RamTier.MID_6GB;
        }
        return RamTier.HIGH_8GB_PLUS;
    }

    public static ModelFit evaluateModelFit(RamTier tier, long modelSizeBytes) {
        if (modelSizeBytes <= 0L) {
            return ModelFit.FITS;
        }
        RamTier effectiveTier = tier != null ? tier : RamTier.BASELINE_4GB;
        final long fitsMax;
        final long tightMax;
        switch (effectiveTier) {
            case HIGH_8GB_PLUS:
                fitsMax = HIGH_FITS_MAX_BYTES;
                tightMax = HIGH_TIGHT_MAX_BYTES;
                break;
            case MID_6GB:
                fitsMax = MID_FITS_MAX_BYTES;
                tightMax = MID_TIGHT_MAX_BYTES;
                break;
            case BASELINE_4GB:
            default:
                fitsMax = BASELINE_FITS_MAX_BYTES;
                tightMax = BASELINE_TIGHT_MAX_BYTES;
                break;
        }
        if (modelSizeBytes <= fitsMax) {
            return ModelFit.FITS;
        }
        if (modelSizeBytes <= tightMax) {
            return ModelFit.TIGHT_WARNING;
        }
        return ModelFit.TOO_LARGE;
    }

    public static long idleUnloadDelayMs(RamTier tier) {
        RamTier effectiveTier = tier != null ? tier : RamTier.BASELINE_4GB;
        switch (effectiveTier) {
            case HIGH_8GB_PLUS:
                return HIGH_IDLE_UNLOAD_MS;
            case MID_6GB:
                return MID_IDLE_UNLOAD_MS;
            case BASELINE_4GB:
            default:
                return BASELINE_IDLE_UNLOAD_MS;
        }
    }

    public static int computeAdaptiveMaxTokens(int preparedChars,
                                               boolean isVoiceEditMode,
                                               int hardMaxTokens) {
        int safeHardMax = hardMaxTokens > 0 ? hardMaxTokens : MAX_ADAPTIVE_TOKENS;
        int upper = Math.min(safeHardMax, MAX_ADAPTIVE_TOKENS);
        if (isVoiceEditMode) {
            return upper;
        }
        int safeChars = Math.max(0, preparedChars);
        int estimated = (int) Math.ceil(safeChars / 2.2) + 32;
        int lower = Math.min(MIN_ADAPTIVE_TOKENS, upper);
        return Math.max(lower, Math.min(upper, estimated));
    }
}
