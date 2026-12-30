package com.marodriguezd.auratranscribe

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.marodriguezd.auratranscribe.ui.notes.NotesScreen
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Notes screen: the on-device scratchpad backed by [NotesStore].
 * Newest first; tapping a note copies it to the clipboard, the row
 * buttons edit and delete it, and the + button writes a new one. A
 * dictation that ended on the clipboard (no usable text field) also
 * lands here, recorded by the floating overlay. All store I/O runs on a
 * background executor, like the dictionary screen. The activity owns
 * the note list and every store action; [NotesScreen] only renders.
 */
class NotesActivity : AppCompatActivity() {
    private var notes by mutableStateOf<List<NotesStore.Entry>>(emptyList())
    private val bgExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "notes-io").apply { isDaemon = true }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AuraTheme {
                AuraAuroraShell {
                    NotesScreen(
                        notes = notes,
                        onBack = { finish() },
                        onCopyNote = { copyNote(it) },
                        onSaveNote = { existing, typed -> saveNote(existing, typed) },
                        onDeleteNote = { deleteNote(it) },
                    )
                }
            }
        }
        loadNotesAsync()
    }

    private fun loadNotesAsync() {
        bgExecutor.execute {
            val loaded = NotesStore.load(filesDir)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                notes = loaded
            }
        }
    }

    private fun copyNote(text: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager?
        clipboard?.setPrimaryClip(ClipData.newPlainText("note", text))
        UiNotify.shortToast(this, R.string.notes_copied)
    }

    private fun saveNote(existing: NotesStore.Entry?, typedRaw: String) {
        if (isFinishing || isDestroyed) return
        val typed = typedRaw.trim()
        if (typed.isEmpty()) {
            UiNotify.shortToast(this, R.string.notes_text_empty)
            return
        }
        bgExecutor.execute {
            val updated = if (existing != null) {
                NotesStore.update(filesDir, existing.timestampMillis, typed)
            } else {
                NotesStore.record(filesDir, typed, System.currentTimeMillis())
            }
            if (existing != null) {
                // Notes are where clipboard-landed dictations live, and
                // this is the one surface that can learn without
                // accessibility or the Aura keyboard: the text the note
                // held when the editor opened is the original, the saved
                // text is the user's edit of it. The learner itself stays
                // just as conservative, and the same auto-learn switch
                // gates it.
                if (SettingsManager(applicationContext).isAutoLearnWordsEnabled) {
                    CorrectionLearner(filesDir).recordObservation(existing.text, typed)
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                notes = updated
                UiNotify.shortToast(this, R.string.notes_saved)
            }
        }
    }

    private fun deleteNote(note: NotesStore.Entry) {
        if (isFinishing || isDestroyed) return
        bgExecutor.execute {
            val updated = NotesStore.delete(filesDir, note.timestampMillis)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                notes = updated
                UiNotify.shortToast(this, R.string.notes_deleted)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bgExecutor.shutdown()
    }
}
