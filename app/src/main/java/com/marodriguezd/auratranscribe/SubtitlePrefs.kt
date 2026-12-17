package com.marodriguezd.auratranscribe

import android.content.Context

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
}
