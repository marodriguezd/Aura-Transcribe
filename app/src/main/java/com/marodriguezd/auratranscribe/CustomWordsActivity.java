package com.marodriguezd.auratranscribe;

import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dictionary screen (Wispr Flow Dictionary, adapted): a searchable list of
 * custom words with a + button to add one and edit/delete per row, instead of
 * the previous single multi-line text field. Words are still stored one per
 * line in the {@code custom_words} marker and the ES+EN phonetic matching
 * (seseo/yeísmo, ñ→ny) keeps working as before; a line may also be a
 * replacement pair ({@code wrong => right}), edited as a single row, which
 * the Rust corrector applies verbatim. Below the list, the pending
 * auto-learn candidates from {@link CorrectionLearner} can be accepted into
 * the dictionary or discarded instead of staying invisible until the second
 * sighting promotes them. At the bottom, the terms section edits the
 * dictionary's second source ({@link DictionaryTerms}): correct spellings
 * with no wrong side, added by hand, which the corrector matches against
 * the final text with the same phonetic rules — so a known term is caught
 * the first time it is misheard, before any pair exists for it. Plain
 * lines that used to live among the pairs are moved into the terms list
 * on load (see {@link DictionaryTerms#migratePlainTerms}).
 */
public class CustomWordsActivity extends AppCompatActivity {
    private SettingsManager settings;
    private final Set<String> words = new LinkedHashSet<>();
    private final Set<String> terms = new LinkedHashSet<>();
    private final Set<String> learnedOrigins = new LinkedHashSet<>();
    private final Map<String, Integer> candidates = new LinkedHashMap<>();
    private String query = "";
    private LinearLayout listContainer;
    private LinearLayout listCandidates;
    private LinearLayout listTerms;
    private TextView txtAutoLearnStatus;
    private TextView txtCandidatesTitle;
    private TextView txtCandidatesSubtitle;
    private TextView txtEmpty;
    private TextView txtNoResults;
    private TextView txtTermsEmpty;
    private Button btnAddTerm;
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
        txtAutoLearnStatus = findViewById(R.id.txt_auto_learn_status);
        TextInputEditText editSearch = findViewById(R.id.edit_search);
        listContainer = findViewById(R.id.list_words);
        listCandidates = findViewById(R.id.list_candidates);
        txtCandidatesTitle = findViewById(R.id.txt_candidates_title);
        txtCandidatesSubtitle = findViewById(R.id.txt_candidates_subtitle);
        txtEmpty = findViewById(R.id.txt_empty);
        txtNoResults = findViewById(R.id.txt_no_results);
        listTerms = findViewById(R.id.list_terms);
        txtTermsEmpty = findViewById(R.id.txt_terms_empty);
        btnAddTerm = findViewById(R.id.btn_add_term);
        FloatingActionButton fabAdd = findViewById(R.id.fab_add_word);

        switchAutoLearn.setEnabled(false);
        editSearch.setEnabled(false);
        fabAdd.setEnabled(false);
        btnAddTerm.setEnabled(false);
        btnAddTerm.setOnClickListener(v -> showTermDialog(null));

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
            // The terms migration runs first: it may rewrite
            // custom_words, and the pairs list must show the result.
            final Set<String> loadedTerms =
                    new DictionaryTerms(getFilesDir()).migratePlainTerms();
            final String loaded = loadWords();
            final Set<String> parsed = CorrectionLearner.parseCustomWords(loaded);
            final Map<String, Integer> loadedCandidates =
                    new CorrectionLearner(getFilesDir()).loadCandidates();
            final Set<String> loadedOrigins =
                    new CorrectionLearner(getFilesDir()).loadLearnedOrigins();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                switchAutoLearn.setChecked(autoLearn);
                switchAutoLearn.setEnabled(true);
                renderAutoLearnStatus(switchAutoLearn);
                switchAutoLearn.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    bgExecutor.execute(() -> settings.setAutoLearnWordsEnabled(isChecked));
                    renderAutoLearnStatus(switchAutoLearn);
                });
                words.clear();
                words.addAll(parsed);
                terms.clear();
                terms.addAll(loadedTerms);
                learnedOrigins.clear();
                learnedOrigins.addAll(loadedOrigins);
                candidates.clear();
                candidates.putAll(loadedCandidates);
                editSearch.setEnabled(true);
                fabAdd.setEnabled(true);
                btnAddTerm.setEnabled(true);
                renderList();
                renderCandidates();
                renderTerms();
            });
        });
    }

    /**
     * The honest state of the auto-learn switch: on is not enough — the
     * learner can only watch edits through the accessibility service or
     * the Aura keyboard (plus the app's own Notes), so when neither
     * surface is live the screen says so instead of letting the user
     * believe corrections are being learned.
     */
    private void renderAutoLearnStatus(MaterialSwitch switchAutoLearn) {
        if (txtAutoLearnStatus == null) return;
        if (!switchAutoLearn.isChecked()) {
            txtAutoLearnStatus.setVisibility(View.GONE);
            return;
        }
        boolean observing = FloatingDictationAccessibilityService.isEnabled()
                || isAuraKeyboardSelected();
        txtAutoLearnStatus.setText(observing
                ? R.string.cw_auto_learn_status_active
                : R.string.cw_auto_learn_status_no_surface);
        txtAutoLearnStatus.setVisibility(View.VISIBLE);
    }

    private boolean isAuraKeyboardSelected() {
        String current = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return current != null && current.startsWith(getPackageName())
                && current.contains(RustInputMethodService.class.getSimpleName());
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
            TextView txtOrigin = row.findViewById(R.id.txt_origin);
            txtOrigin.setVisibility(learnedOrigins.contains(word) ? View.VISIBLE : View.GONE);
            ImageButton btnEdit = row.findViewById(R.id.btn_edit_word);
            btnEdit.setOnClickListener(v -> showWordDialog(word));
            ImageButton btnDelete = row.findViewById(R.id.btn_delete_word);
            btnDelete.setOnClickListener(v -> confirmDeleteWord(word));
            listContainer.addView(row);
        }
    }

    private void renderCandidates() {
        if (listCandidates == null) return;
        listCandidates.removeAllViews();
        boolean hasCandidates = !candidates.isEmpty();
        txtCandidatesTitle.setVisibility(hasCandidates ? View.VISIBLE : View.GONE);
        txtCandidatesSubtitle.setVisibility(hasCandidates ? View.VISIBLE : View.GONE);
        listCandidates.setVisibility(hasCandidates ? View.VISIBLE : View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (String candidate : candidates.keySet()) {
            View row = inflater.inflate(R.layout.item_candidate, listCandidates, false);
            TextView txtCandidate = row.findViewById(R.id.txt_candidate);
            txtCandidate.setText(candidate);
            Button btnAccept = row.findViewById(R.id.btn_accept_candidate);
            btnAccept.setOnClickListener(v -> acceptCandidate(candidate));
            Button btnDiscard = row.findViewById(R.id.btn_discard_candidate);
            btnDiscard.setOnClickListener(v -> discardCandidate(candidate));
            listCandidates.addView(row);
        }
    }

    private void renderTerms() {
        if (listTerms == null) return;
        listTerms.removeAllViews();
        txtTermsEmpty.setVisibility(terms.isEmpty() ? View.VISIBLE : View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (String term : terms) {
            View row = inflater.inflate(R.layout.item_custom_word, listTerms, false);
            TextView txtWord = row.findViewById(R.id.txt_word);
            txtWord.setText(term);
            ImageButton btnEdit = row.findViewById(R.id.btn_edit_word);
            btnEdit.setOnClickListener(v -> showTermDialog(term));
            ImageButton btnDelete = row.findViewById(R.id.btn_delete_word);
            btnDelete.setOnClickListener(v -> confirmDeleteTerm(term));
            listTerms.addView(row);
        }
    }

    private void showTermDialog(final String existingTerm) {
        final boolean isEdit = existingTerm != null;
        EditText input = new EditText(this);
        input.setHint(R.string.cw_term_hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (isEdit) {
            input.setText(existingTerm);
            input.setSelection(existingTerm.length());
        }
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        FrameLayout container = new FrameLayout(this);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new MaterialAlertDialogBuilder(this)
                .setTitle(isEdit ? R.string.cw_term_edit_title : R.string.cw_term_add_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(isEdit ? R.string.cw_save : R.string.cw_add, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    String typed = input.getText() != null ? input.getText().toString().trim() : "";
                    if (typed.isEmpty() || typed.contains("\n")) {
                        UiNotify.shortToast(this, R.string.cw_word_empty);
                        return;
                    }
                    if (typed.contains("=>")) {
                        UiNotify.shortToast(this, R.string.cw_term_invalid);
                        return;
                    }
                    for (String term : terms) {
                        if (!term.equals(existingTerm)
                                && term.equalsIgnoreCase(typed)) {
                            UiNotify.shortToast(this, R.string.cw_word_duplicate);
                            return;
                        }
                    }
                    Set<String> updated = new LinkedHashSet<>(terms);
                    if (isEdit) {
                        updated.remove(existingTerm);
                    }
                    updated.add(typed);
                    persistTerms(updated, true);
                })
                .show();
    }

    private void confirmDeleteTerm(final String term) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.cw_term_delete_title)
                .setMessage(getString(R.string.cw_term_delete_message, term))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.cw_delete, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    Set<String> updated = new LinkedHashSet<>(terms);
                    updated.remove(term);
                    persistTerms(updated, false);
                    UiNotify.shortToast(this, R.string.cw_term_deleted);
                })
                .show();
    }

    private void persistTerms(final Set<String> updated, final boolean toastSaved) {
        bgExecutor.execute(() -> {
            final boolean saved = new DictionaryTerms(getFilesDir()).saveTerms(updated);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (saved) {
                    terms.clear();
                    terms.addAll(updated);
                    renderTerms();
                    if (toastSaved) UiNotify.shortToast(this, R.string.cw_saved);
                } else {
                    UiNotify.shortToast(this, R.string.cw_save_error);
                }
            });
        });
    }

    private void acceptCandidate(final String candidate) {
        bgExecutor.execute(() -> {
            final boolean promoted = new CorrectionLearner(getFilesDir()).promoteCandidate(candidate);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (promoted) {
                    candidates.remove(candidate);
                    words.add(candidate);
                    learnedOrigins.add(candidate);
                    renderList();
                    renderCandidates();
                    UiNotify.shortToast(this, R.string.cw_candidate_accepted);
                } else {
                    UiNotify.shortToast(this, R.string.cw_save_error);
                }
            });
        });
    }

    private void discardCandidate(final String candidate) {
        bgExecutor.execute(() -> {
            final boolean removed = new CorrectionLearner(getFilesDir()).removeCandidate(candidate);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (removed) {
                    candidates.remove(candidate);
                    renderCandidates();
                    UiNotify.shortToast(this, R.string.cw_candidate_discarded);
                } else {
                    UiNotify.shortToast(this, R.string.cw_save_error);
                }
            });
        });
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
                .setMessage(R.string.cw_pair_hint)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(isEdit ? R.string.cw_save : R.string.cw_add, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    String typed = input.getText() != null ? input.getText().toString().trim() : "";
                    if (typed.isEmpty() || typed.contains("\n")) {
                        UiNotify.shortToast(this, R.string.cw_word_empty);
                        return;
                    }
                    String[] pair = CorrectionLearner.parsePair(typed);
                    if (pair != null) {
                        typed = pair[0] + " => " + pair[1];
                    } else if (typed.contains("=>")) {
                        UiNotify.shortToast(this, R.string.cw_pair_invalid);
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
                CorrectionLearner learner = new CorrectionLearner(getFilesDir());
                learner.removeCandidates(removed);
                // A deleted or edited-away entry loses its learned
                // origin with it; its replacement counts as by hand.
                learner.forgetLearnedOrigins(removed);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (saved) {
                    words.clear();
                    words.addAll(updated);
                    learnedOrigins.removeAll(removed);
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
