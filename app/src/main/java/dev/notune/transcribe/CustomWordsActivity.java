package dev.notune.transcribe;

import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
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
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dictionary screen (Wispr Flow Dictionary, adapted): a searchable list of
 * custom words with a + button to add one and edit/delete per row, instead of
 * the previous single multi-line text field. The storage format and the
 * phonetic correction engine ({@link CorrectionLearner}) are untouched: words
 * are still stored one per line in the {@code custom_words} marker and the
 * ES+EN phonetic matching (seseo/yeísmo, ñ→ny) keeps working as before.
 */
public class CustomWordsActivity extends AppCompatActivity {
    private SettingsManager settings;
    private final Set<String> words = new LinkedHashSet<>();
    private String query = "";
    private LinearLayout listContainer;
    private TextView txtEmpty;
    private TextView txtNoResults;
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "custom-words-io");
        t.setDaemon(true);
        return t;
    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_custom_words);

        settings = new SettingsManager(this);

        SystemBars.pad(findViewById(R.id.custom_words_root));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) toolbar.setNavigationOnClickListener(v -> finish());

        MaterialSwitch switchAutoLearn = findViewById(R.id.switch_auto_learn_words);
        TextInputEditText editSearch = findViewById(R.id.edit_search);
        listContainer = findViewById(R.id.list_words);
        txtEmpty = findViewById(R.id.txt_empty);
        txtNoResults = findViewById(R.id.txt_no_results);
        FloatingActionButton fabAdd = findViewById(R.id.fab_add_word);

        switchAutoLearn.setEnabled(false);
        editSearch.setEnabled(false);
        fabAdd.setEnabled(false);

        editSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                query = s != null ? s.toString().trim() : "";
                renderList();
            }
        });
        fabAdd.setOnClickListener(v -> showWordDialog(null));

        loadWordsAsync(switchAutoLearn, editSearch, fabAdd);
    }

    private void loadWordsAsync(MaterialSwitch switchAutoLearn, TextInputEditText editSearch,
                                FloatingActionButton fabAdd) {
        bgExecutor.execute(() -> {
            final boolean autoLearn = settings.isAutoLearnWordsEnabled();
            final String loaded = loadWords();
            final Set<String> parsed = CorrectionLearner.parseCustomWords(loaded);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                switchAutoLearn.setChecked(autoLearn);
                switchAutoLearn.setEnabled(true);
                switchAutoLearn.setOnCheckedChangeListener((buttonView, isChecked) ->
                        bgExecutor.execute(() -> settings.setAutoLearnWordsEnabled(isChecked)));
                words.clear();
                words.addAll(parsed);
                editSearch.setEnabled(true);
                fabAdd.setEnabled(true);
                renderList();
            });
        });
    }

    private void renderList() {
        if (listContainer == null) return;
        listContainer.removeAllViews();
        List<String> visible = visibleWords();
        txtEmpty.setVisibility(words.isEmpty() ? View.VISIBLE : View.GONE);
        txtNoResults.setVisibility(!words.isEmpty() && visible.isEmpty() ? View.VISIBLE : View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (String word : visible) {
            View row = inflater.inflate(R.layout.item_custom_word, listContainer, false);
            TextView txtWord = row.findViewById(R.id.txt_word);
            txtWord.setText(word);
            ImageButton btnEdit = row.findViewById(R.id.btn_edit_word);
            btnEdit.setOnClickListener(v -> showWordDialog(word));
            ImageButton btnDelete = row.findViewById(R.id.btn_delete_word);
            btnDelete.setOnClickListener(v -> confirmDeleteWord(word));
            listContainer.addView(row);
        }
    }

    private List<String> visibleWords() {
        List<String> visible = new ArrayList<>();
        String needle = query.toLowerCase(Locale.ROOT);
        for (String word : words) {
            if (needle.isEmpty() || word.toLowerCase(Locale.ROOT).contains(needle)) {
                visible.add(word);
            }
        }
        return visible;
    }

    private void showWordDialog(final String existingWord) {
        final boolean isEdit = existingWord != null;
        EditText input = new EditText(this);
        input.setHint(R.string.cw_word_hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (isEdit) {
            input.setText(existingWord);
            input.setSelection(existingWord.length());
        }
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        FrameLayout container = new FrameLayout(this);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new MaterialAlertDialogBuilder(this)
                .setTitle(isEdit ? R.string.cw_edit_title : R.string.cw_add_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(isEdit ? R.string.cw_save : R.string.cw_add, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    String typed = input.getText() != null ? input.getText().toString().trim() : "";
                    if (typed.isEmpty() || typed.contains("\n")) {
                        UiNotify.shortToast(this, R.string.cw_word_empty);
                        return;
                    }
                    for (String word : words) {
                        if (!word.equals(existingWord)
                                && word.equalsIgnoreCase(typed)) {
                            UiNotify.shortToast(this, R.string.cw_word_duplicate);
                            return;
                        }
                    }
                    Set<String> updated = new LinkedHashSet<>(words);
                    if (isEdit) {
                        updated.remove(existingWord);
                    }
                    updated.add(typed);
                    persistWords(updated, true);
                })
                .show();
    }

    private void confirmDeleteWord(final String word) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.cw_delete_title)
                .setMessage(getString(R.string.cw_delete_message, word))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.cw_delete, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    Set<String> updated = new LinkedHashSet<>(words);
                    updated.remove(word);
                    persistWords(updated, false);
                    UiNotify.shortToast(this, R.string.cw_word_deleted);
                })
                .show();
    }

    private void persistWords(final Set<String> updated, final boolean toastSaved) {
        final Set<String> removed = new LinkedHashSet<>(words);
        removed.removeAll(updated);
        final String content = joinWords(updated);
        bgExecutor.execute(() -> {
            final boolean saved = saveWords(content);
            if (saved && !removed.isEmpty()) {
                new CorrectionLearner(getFilesDir()).removeCandidates(removed);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (saved) {
                    words.clear();
                    words.addAll(updated);
                    renderList();
                    if (toastSaved) UiNotify.shortToast(this, R.string.cw_saved);
                } else {
                    UiNotify.shortToast(this, R.string.cw_save_error);
                }
            });
        });
    }

    private static String joinWords(Set<String> words) {
        StringBuilder sb = new StringBuilder();
        for (String word : words) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(word);
        }
        return sb.toString();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bgExecutor.shutdown();
    }

    private String loadWords() {
        return MarkerFileHelper.readString(this, MarkerStore.CUSTOM_WORDS, "");
    }

    private boolean saveWords(String content) {
        String trimmed = content.trim();
        if (trimmed.isEmpty()) {
            MarkerFileHelper.delete(this, MarkerStore.CUSTOM_WORDS);
            return MarkerFileHelper.readString(this, MarkerStore.CUSTOM_WORDS, "").isEmpty();
        }
        MarkerFileHelper.writeString(this, MarkerStore.CUSTOM_WORDS, trimmed);
        return trimmed.equals(MarkerFileHelper.readString(this, MarkerStore.CUSTOM_WORDS, null));
    }
}
