package com.marodriguezd.auratranscribe;

import android.content.Context;

public final class SubtitlePrefs {
    private static final String FILE_NAME = MarkerStore.SUBTITLE_LINES;
    public static final int DEFAULT_MAX_LINES = 4;

    private SubtitlePrefs() {}

    public static int getMaxLines(Context ctx) {
        return MarkerFileHelper.readInt(ctx, FILE_NAME, DEFAULT_MAX_LINES);
    }

    public static void setMaxLines(Context ctx, int lines) {
        MarkerFileHelper.writeInt(ctx, FILE_NAME, lines);
    }

    private static final String OVERLAY_Y_FILE = MarkerStore.SUBTITLE_OVERLAY_Y;
    public static final int DEFAULT_OVERLAY_Y = 100;

    public static int getOverlayY(Context ctx) {
        return MarkerFileHelper.readInt(ctx, OVERLAY_Y_FILE, DEFAULT_OVERLAY_Y);
    }

    public static void setOverlayY(Context ctx, int y) {
        MarkerFileHelper.writeInt(ctx, OVERLAY_Y_FILE, y);
    }

    private static final String TRANSLATION_TARGET_FILE = MarkerStore.SUBTITLE_TRANSLATION_TARGET;

    public static String getTranslationTarget(Context ctx) {
        String v = MarkerFileHelper.readString(ctx, TRANSLATION_TARGET_FILE, "");
        return SubtitleTranslationTargets.isValid(v) ? v : SubtitleTranslationTargets.AUTO;
    }

    public static void setTranslationTarget(Context ctx, String tag) {
        MarkerFileHelper.writeString(ctx, TRANSLATION_TARGET_FILE,
                SubtitleTranslationTargets.isValid(tag) ? tag : SubtitleTranslationTargets.AUTO);
    }

    private static final String SOURCE_LANGUAGE_FILE = MarkerStore.SUBTITLE_SOURCE_LANGUAGE;

    public static String getSourceLanguage(Context ctx) {
        String v = MarkerFileHelper.readString(ctx, SOURCE_LANGUAGE_FILE, "");
        return SubtitleTranslationTargets.isValidSource(v) ? v : SubtitleTranslationTargets.AUTO;
    }

    public static void setSourceLanguage(Context ctx, String tag) {
        MarkerFileHelper.writeString(ctx, SOURCE_LANGUAGE_FILE,
                SubtitleTranslationTargets.isValidSource(tag) ? tag : SubtitleTranslationTargets.AUTO);
    }
}
