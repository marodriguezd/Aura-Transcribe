package com.marodriguezd.auratranscribe

import android.content.Context
import java.io.File

/**
 * Where the .srt rendering of the most recent live-subtitle session waits
 * for the user: a plain data file in `filesDir()` (not a settings
 * marker), overwritten by every new session that produces captions and
 * offered for saving from the subtitle screen.
 */
internal object SubtitleSrtStore {
    const val FILE_NAME = "last_subtitle_session.srt"

    @JvmStatic
    fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    @JvmStatic
    fun hasSession(context: Context): Boolean {
        val sessionFile = file(context)
        return sessionFile.isFile && sessionFile.length() > 0
    }
}
