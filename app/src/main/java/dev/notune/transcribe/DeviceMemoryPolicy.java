package dev.notune.transcribe;

/**
 * Pure-Java memory policy and adaptive token budget for on-device LLM
 * post-processing, anchored on a universal <strong>4 GB RAM baseline</strong>.
 *
 * <p>Has zero {@code android.*} imports so every RAM-tier threshold, model-fit
 * decision, idle-unload delay, and token-budget rule is directly unit-testable
 * on the JVM.</p>
 */
public final class DeviceMemoryPolicy {

    /** Universal 4 GB baseline context window (tokens) unless user overrides {@code pp_local_ctx}. */
    public static final int BASELINE_CONTEXT_SIZE = 1024;

    /** Universal 4 GB baseline CPU thread count. */
    public static final int BASELINE_THREADS = 4;

    /**
     * Idle auto-unload delay for 4 GB baseline devices: {@code 0 ms} so the
     * local LLM unloads immediately after inference completes, keeping ASR and
     * LLM memory footprints overlapping only during the brief refinement window.
     */
    public static final long BASELINE_IDLE_UNLOAD_MS = 0L;

    /** Idle auto-unload delay for 6 GB mid-tier devices (90 seconds). */
    public static final long MID_IDLE_UNLOAD_MS = 90_000L;

    /** Idle auto-unload delay for 8 GB+ devices (180 seconds). */
    public static final long HIGH_IDLE_UNLOAD_MS = 180_000L;

    public static final long MIB = 1024L * 1024L;
    public static final long GIB = 1024L * MIB;

    /** Upper bound of {@link RamTier#BASELINE_4GB}: 4.5 GiB. */
    public static final long BASELINE_RAM_MAX_BYTES = 4L * GIB + 512L * MIB;

    /** Upper bound of {@link RamTier#MID_6GB}: 6.5 GiB. */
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

    /**
     * Classifies device total physical RAM and low-RAM status into a
     * {@link RamTier}. Low-RAM devices and unknown/non-positive RAM values
     * conservatively default to {@link RamTier#BASELINE_4GB}.
     */
    public static RamTier classifyTier(long totalRamBytes, boolean isLowRamDevice) {
        if (isLowRamDevice || totalRamBytes <= 0L || totalRamBytes <= BASELINE_RAM_MAX_BYTES) {
            return RamTier.BASELINE_4GB;
        }
        if (totalRamBytes <= MID_RAM_MAX_BYTES) {
            return RamTier.MID_6GB;
        }
        return RamTier.HIGH_8GB_PLUS;
    }

    /**
     * Evaluates whether a GGUF file of {@code modelSizeBytes} fits safely in
     * memory on {@code tier} alongside the resident Nemotron ASR engine.
     */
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

    /** Returns the idle auto-unload delay in milliseconds for {@code tier}. */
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

    /**
     * Computes a tight generation token budget so compact 0.5B–1B models do not
     * ramble or loop on short dictations.
     *
     * <ul>
     *   <li>Voice Edit Mode: {@code Math.min(hardMaxTokens, 512)}.</li>
     *   <li>Standard dictation: {@code ceil(preparedChars / 2.2) + 32}, clamped
     *       into {@code [48, Math.min(hardMaxTokens, 512)]}.</li>
     * </ul>
     */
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
