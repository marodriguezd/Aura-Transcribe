package com.marodriguezd.auratranscribe

import android.content.Context

/**
 * The presentation delay the user picked for live subtitles (grill
 * S5): a finished sentence is held for this long before it is shown
 * whole. AUTO is the default and the only value device calibration
 * may move later; SHORT / MEDIUM / LONG are fixed user choices.
 */
enum class SubtitleDelayMode {
    AUTO,
    SHORT,
    MEDIUM,
    LONG
}

object SubtitlePrefs {
    private val FILE_NAME = MarkerStore.SUBTITLE_LINES

    const val DEFAULT_MAX_LINES = 4

    @JvmStatic
    fun getMaxLines(ctx: Context): Int {
        return MarkerFileHelper.readInt(ctx, FILE_NAME, DEFAULT_MAX_LINES)
    }

    @JvmStatic
    fun setMaxLines(ctx: Context, lines: Int) {
        MarkerFileHelper.writeInt(ctx, FILE_NAME, lines)
    }

    private val OVERLAY_Y_FILE = MarkerStore.SUBTITLE_OVERLAY_Y

    const val DEFAULT_OVERLAY_Y = 100

    @JvmStatic
    fun getOverlayY(ctx: Context): Int {
        return MarkerFileHelper.readInt(ctx, OVERLAY_Y_FILE, DEFAULT_OVERLAY_Y)
    }

    @JvmStatic
    fun setOverlayY(ctx: Context, y: Int) {
        MarkerFileHelper.writeInt(ctx, OVERLAY_Y_FILE, y)
    }

    private val TRANSLATION_TARGET_FILE = MarkerStore.SUBTITLE_TRANSLATION_TARGET

    @JvmStatic
    fun getTranslationTarget(ctx: Context): String {
        val v = MarkerFileHelper.readString(ctx, TRANSLATION_TARGET_FILE, "") ?: ""
        return v.takeIf { SubtitleTranslationTargets.isValid(it) }
            ?: SubtitleTranslationTargets.AUTO
    }

    @JvmStatic
    fun setTranslationTarget(ctx: Context, tag: String?) {
        MarkerFileHelper.writeString(
            ctx, TRANSLATION_TARGET_FILE,
            tag?.takeIf { SubtitleTranslationTargets.isValid(it) }
                ?: SubtitleTranslationTargets.AUTO
        )
    }

    private val SOURCE_LANGUAGE_FILE = MarkerStore.SUBTITLE_SOURCE_LANGUAGE

    @JvmStatic
    fun getSourceLanguage(ctx: Context): String {
        val v = MarkerFileHelper.readString(ctx, SOURCE_LANGUAGE_FILE, "") ?: ""
        return v.takeIf { SubtitleTranslationTargets.isValidSource(it) }
            ?: SubtitleTranslationTargets.AUTO
    }

    @JvmStatic
    fun setSourceLanguage(ctx: Context, tag: String?) {
        MarkerFileHelper.writeString(
            ctx, SOURCE_LANGUAGE_FILE,
            tag?.takeIf { SubtitleTranslationTargets.isValidSource(it) }
                ?: SubtitleTranslationTargets.AUTO
        )
    }

    private val DELAY_FILE = MarkerStore.SUBTITLE_DELAY

    // The fixed choices behind the delay modes. AUTO_DELAY_MS is the
    // calibrated default the design reserves for device tuning
    // (design §2/L1): it equals MEDIUM today, but only AUTO may move
    // when the A059 calibration lands; MEDIUM stays 1 200 ms forever.
    const val AUTO_DELAY_MS = 1200L
    const val SHORT_DELAY_MS = 600L
    const val MEDIUM_DELAY_MS = 1200L
    const val LONG_DELAY_MS = 2500L

    @JvmStatic
    fun getDelayMode(ctx: Context): SubtitleDelayMode {
        return parseDelayMode(MarkerFileHelper.readString(ctx, DELAY_FILE, ""))
    }

    @JvmStatic
    fun setDelayMode(ctx: Context, mode: SubtitleDelayMode) {
        MarkerFileHelper.writeString(ctx, DELAY_FILE, mode.name.lowercase())
    }

    /** Unknown or absent stored values resolve to AUTO. */
    @JvmStatic
    fun parseDelayMode(raw: String?): SubtitleDelayMode {
        return when (raw?.trim()?.lowercase()) {
            "short" -> SubtitleDelayMode.SHORT
            "medium" -> SubtitleDelayMode.MEDIUM
            "long" -> SubtitleDelayMode.LONG
            else -> SubtitleDelayMode.AUTO
        }
    }

    @JvmStatic
    fun delayMs(mode: SubtitleDelayMode): Long {
        return when (mode) {
            SubtitleDelayMode.AUTO -> AUTO_DELAY_MS
            SubtitleDelayMode.SHORT -> SHORT_DELAY_MS
            SubtitleDelayMode.MEDIUM -> MEDIUM_DELAY_MS
            SubtitleDelayMode.LONG -> LONG_DELAY_MS
        }
    }
}
