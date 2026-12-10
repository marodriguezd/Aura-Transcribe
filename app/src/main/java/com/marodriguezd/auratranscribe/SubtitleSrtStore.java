package com.marodriguezd.auratranscribe;

import android.content.Context;

import java.io.File;

/**
 * Where the .srt rendering of the most recent live-subtitle session waits
 * for the user: a plain data file in {@code filesDir()} (not a settings
 * marker), overwritten by every new session that produces captions and
 * offered for saving from the subtitle screen.
 */
final class SubtitleSrtStore {
    static final String FILE_NAME = "last_subtitle_session.srt";

    private SubtitleSrtStore() {
    }

    static File file(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    static boolean hasSession(Context context) {
        File file = file(context);
        return file.isFile() && file.length() > 0;
    }
}
