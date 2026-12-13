package com.marodriguezd.auratranscribe;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Notes screen: the on-device scratchpad backed by {@link NotesStore}.
 * Newest first; tapping a note copies it to the clipboard, the row
 * buttons edit and delete it, and the + button writes a new one. A
 * dictation that ended on the clipboard (no usable text field) also
 * lands here, recorded by the floating overlay. All store I/O runs on a
 * background executor, like the dictionary screen.
 */
public class NotesActivity extends AppCompatActivity {
    private final List<NotesStore.Entry> notes = new ArrayList<>();
    private LinearLayout listContainer;
    private TextView txtEmpty;
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "notes-io");
        t.setDaemon(true);
        return t;
    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notes);

        SystemBars.pad(findViewById(R.id.notes_root));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) toolbar.setNavigationOnClickListener(v -> finish());

        listContainer = findViewById(R.id.list_notes);
        txtEmpty = findViewById(R.id.txt_notes_empty);
        FloatingActionButton fabAdd = findViewById(R.id.fab_add_note);
        fabAdd.setOnClickListener(v -> showNoteDialog(null));

        loadNotesAsync();
    }

    private void loadNotesAsync() {
        bgExecutor.execute(() -> {
            final List<NotesStore.Entry> loaded = NotesStore.load(getFilesDir());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                notes.clear();
                notes.addAll(loaded);
                renderList();
            });
        });
    }

    private void renderList() {
        if (listContainer == null) return;
        listContainer.removeAllViews();
        txtEmpty.setVisibility(notes.isEmpty() ? View.VISIBLE : View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        DateFormat format = DateFormat.getDateTimeInstance(
                DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault());
        for (NotesStore.Entry note : notes) {
            View row = inflater.inflate(R.layout.item_note, listContainer, false);
            TextView txtTime = row.findViewById(R.id.txt_note_time);
            txtTime.setText(format.format(new Date(note.timestampMillis)));
            TextView txtText = row.findViewById(R.id.txt_note_text);
            txtText.setText(note.text);
            row.setOnClickListener(v -> copyNote(note.text));
            ImageButton btnEdit = row.findViewById(R.id.btn_edit_note);
            btnEdit.setOnClickListener(v -> showNoteDialog(note));
            ImageButton btnDelete = row.findViewById(R.id.btn_delete_note);
            btnDelete.setOnClickListener(v -> confirmDeleteNote(note));
            listContainer.addView(row);
        }
    }

    private void copyNote(String text) {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("note", text));
        }
        UiNotify.shortToast(this, R.string.notes_copied);
    }

    private void showNoteDialog(final NotesStore.Entry existing) {
        final boolean isEdit = existing != null;
        EditText input = new EditText(this);
        input.setHint(R.string.notes_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMinLines(3);
        if (isEdit) {
            input.setText(existing.text);
            input.setSelection(existing.text.length());
        }
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        FrameLayout container = new FrameLayout(this);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new MaterialAlertDialogBuilder(this)
                .setTitle(isEdit ? R.string.notes_edit_title : R.string.notes_add_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.cw_save, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    String typed = input.getText() != null
                            ? input.getText().toString().trim() : "";
                    if (typed.isEmpty()) {
                        UiNotify.shortToast(this, R.string.notes_text_empty);
                        return;
                    }
                    bgExecutor.execute(() -> {
                        final List<NotesStore.Entry> updated = isEdit
                                ? NotesStore.update(getFilesDir(),
                                        existing.timestampMillis, typed)
                                : NotesStore.record(getFilesDir(), typed,
                                        System.currentTimeMillis());
                        if (isEdit) {
                            // Notes are where clipboard-landed dictations
                            // live, and this is the one surface that can
                            // learn without accessibility or the Aura
                            // keyboard: the text the note held when the
                            // editor opened is the original, the saved
                            // text is the user's edit of it. The learner
                            // itself stays just as conservative (one
                            // plausible word, two sightings) and the same
                            // auto-learn switch gates it.
                            if (new SettingsManager(getApplicationContext())
                                    .isAutoLearnWordsEnabled()) {
                                new CorrectionLearner(getFilesDir())
                                        .recordObservation(existing.text, typed);
                            }
                        }
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            notes.clear();
                            notes.addAll(updated);
                            renderList();
                            UiNotify.shortToast(this, R.string.notes_saved);
                        });
                    });
                })
                .show();
    }

    private void confirmDeleteNote(final NotesStore.Entry note) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.notes_delete_title)
                .setMessage(R.string.notes_delete_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.notes_delete, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    bgExecutor.execute(() -> {
                        final List<NotesStore.Entry> updated =
                                NotesStore.delete(getFilesDir(), note.timestampMillis);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            notes.clear();
                            notes.addAll(updated);
                            renderList();
                            UiNotify.shortToast(this, R.string.notes_deleted);
                        });
                    });
                })
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bgExecutor.shutdown();
    }
}
