package com.marodriguezd.auratranscribe

import java.io.File

/**
 * The snippets cache the four capture surfaces (bubble, popup,
 * recognition service, IME) each used to hand-roll (style piece,
 * tanda C): the parsed `snippets` file, reloaded on the shared
 * marker-I/O lane only when the file's mtime moves, so a delivery
 * path never does file I/O. The dictation being delivered while a
 * reload is in flight still expands against the previous cache;
 * an edit made in the Snippets screen is picked up by the next
 * dictation at the latest.
 *
 * The mtime is captured BEFORE the load and that is the one kept
 * (B22): re-reading it afterwards could record a newer mtime for
 * content that was never loaded, and that change would never be
 * detected.
 */
class SnippetCache {

    @Volatile
    var current: List<SnippetStore.Snippet> = emptyList()
        private set

    @Volatile
    private var loadedMtime: Long = -1L

    fun refreshAsync(filesDir: File) {
        MarkerIo.executor().execute {
            val file = File(filesDir, MarkerStore.SNIPPETS)
            val mtime = file.lastModified()
            if (mtime == loadedMtime) return@execute
            current = SnippetStore.load(filesDir)
            loadedMtime = mtime
        }
    }
}
