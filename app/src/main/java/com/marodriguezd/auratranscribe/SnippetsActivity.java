package com.marodriguezd.auratranscribe;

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
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Snippets screen (Wispr Flow Snippets, adapted): a searchable list of
 * voice-triggered snippets with a + button to add one and edit/delete per
 * row, mirroring {@link CustomWordsActivity}. Snippets live in the
 * {@code snippets} marker ({@link SnippetStore}); expansion happens in
 * {@link SnippetExpander} on the overlay's final text, with or without
 * post-processing.
 */
public class SnippetsActivity extends AppCompatActivity {
    private final List<SnippetStore.Snippet> snippets = new ArrayList<>();
    private String query = "";
    private LinearLayout listContainer;
    private TextView txtEmpty;
    private TextView txtNoResults;
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "snippets-io");
        t.setDaemon(true);
        return t;
    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_snippets);

        SystemBars.pad(findViewById(R.id.snippets_root));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) toolbar.setNavigationOnClickListener(v -> finish());

        TextInputEditText editSearch = findViewById(R.id.edit_search);
        listContainer = findViewById(R.id.list_snippets);
        txtEmpty = findViewById(R.id.txt_empty);
        txtNoResults = findViewById(R.id.txt_no_results);
        FloatingActionButton fabAdd = findViewById(R.id.fab_add_snippet);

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
        fabAdd.setOnClickListener(v -> showSnippetDialog(null));

        bgExecutor.execute(() -> {
            final List<SnippetStore.Snippet> loaded = SnippetStore.load(getFilesDir());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                snippets.clear();
                snippets.addAll(loaded);
                editSearch.setEnabled(true);
                fabAdd.setEnabled(true);
                renderList();
            });
        });
    }

    private void renderList() {
        if (listContainer == null) return;
        listContainer.removeAllViews();
        List<SnippetStore.Snippet> visible = visibleSnippets();
        txtEmpty.setVisibility(snippets.isEmpty() ? View.VISIBLE : View.GONE);
        txtNoResults.setVisibility(!snippets.isEmpty() && visible.isEmpty()
                ? View.VISIBLE : View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (SnippetStore.Snippet snippet : visible) {
            View row = inflater.inflate(R.layout.item_snippet, listContainer, false);
            TextView txtTrigger = row.findViewById(R.id.txt_trigger);
            txtTrigger.setText(snippet.trigger);
            TextView txtExpansion = row.findViewById(R.id.txt_expansion);
            txtExpansion.setText(snippet.expansion);
            ImageButton btnEdit = row.findViewById(R.id.btn_edit_snippet);
            btnEdit.setOnClickListener(v -> showSnippetDialog(snippet));
            ImageButton btnDelete = row.findViewById(R.id.btn_delete_snippet);
            btnDelete.setOnClickListener(v -> confirmDeleteSnippet(snippet));
            listContainer.addView(row);
        }
    }

    private List<SnippetStore.Snippet> visibleSnippets() {
        List<SnippetStore.Snippet> visible = new ArrayList<>();
        String needle = query.toLowerCase(Locale.ROOT);
        for (SnippetStore.Snippet snippet : snippets) {
            if (needle.isEmpty()
                    || snippet.trigger.toLowerCase(Locale.ROOT).contains(needle)
                    || snippet.expansion.toLowerCase(Locale.ROOT).contains(needle)) {
                visible.add(snippet);
            }
        }
        return visible;
    }

    private void showSnippetDialog(final SnippetStore.Snippet existing) {
        final boolean isEdit = existing != null;
        float density = getResources().getDisplayMetrics().density;
        int padding = (int) (24 * density);

        EditText inputTrigger = new EditText(this);
        inputTrigger.setHint(R.string.snip_trigger_hint);
        inputTrigger.setSingleLine(true);
        inputTrigger.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);

        EditText inputExpansion = new EditText(this);
        inputExpansion.setHint(R.string.snip_expansion_hint);
        inputExpansion.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        inputExpansion.setMinLines(3);
        inputExpansion.setGravity(android.view.Gravity.TOP);

        if (isEdit) {
            inputTrigger.setText(existing.trigger);
            inputTrigger.setSelection(existing.trigger.length());
            inputExpansion.setText(existing.expansion);
        }

        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.addView(inputTrigger, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams expansionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        expansionParams.topMargin = (int) (12 * density);
        fields.addView(inputExpansion, expansionParams);

        FrameLayout container = new FrameLayout(this);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(fields, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new MaterialAlertDialogBuilder(this)
                .setTitle(isEdit ? R.string.snip_edit_title : R.string.snip_add_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(isEdit ? R.string.snip_save : R.string.snip_add,
                        (dialog, which) -> {
                            if (isFinishing() || isDestroyed()) return;
                            String trigger = inputTrigger.getText() != null
                                    ? inputTrigger.getText().toString() : "";
                            String expansion = inputExpansion.getText() != null
                                    ? inputExpansion.getText().toString() : "";
                            SnippetStore.Problem problem =
                                    SnippetStore.validate(trigger, expansion);
                            if (problem != SnippetStore.Problem.NONE) {
                                UiNotify.shortToast(this, problemToast(problem));
                                return;
                            }
                            String key = SnippetStore.triggerKey(trigger);
                            for (SnippetStore.Snippet snippet : snippets) {
                                if (snippet != existing
                                        && SnippetStore.triggerKey(snippet.trigger).equals(key)) {
                                    UiNotify.shortToast(this, R.string.snip_duplicate);
                                    return;
                                }
                            }
                            List<SnippetStore.Snippet> updated = new ArrayList<>(snippets);
                            if (isEdit) updated.remove(existing);
                            updated.add(new SnippetStore.Snippet(
                                    SnippetStore.normalizeTrigger(trigger), expansion));
                            persistSnippets(updated, true);
                        })
                .show();
    }

    private static int problemToast(SnippetStore.Problem problem) {
        switch (problem) {
            case EMPTY_TRIGGER:
                return R.string.snip_trigger_empty;
            case TRIGGER_TOO_LONG:
                return R.string.snip_trigger_too_long;
            case EMPTY_EXPANSION:
                return R.string.snip_expansion_empty;
            case EXPANSION_TOO_LONG:
                return R.string.snip_expansion_too_long;
            default:
                return R.string.snip_save_error;
        }
    }

    private void confirmDeleteSnippet(final SnippetStore.Snippet snippet) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.snip_delete_title)
                .setMessage(getString(R.string.snip_delete_message, snippet.trigger))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.snip_delete, (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) return;
                    List<SnippetStore.Snippet> updated = new ArrayList<>(snippets);
                    updated.remove(snippet);
                    persistSnippets(updated, false);
                    UiNotify.shortToast(this, R.string.snip_deleted);
                })
                .show();
    }

    private void persistSnippets(final List<SnippetStore.Snippet> updated,
                                 final boolean toastSaved) {
        bgExecutor.execute(() -> {
            final boolean saved = SnippetStore.save(getFilesDir(), updated);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (saved) {
                    snippets.clear();
                    snippets.addAll(updated);
                    renderList();
                    if (toastSaved) UiNotify.shortToast(this, R.string.snip_saved);
                } else {
                    UiNotify.shortToast(this, R.string.snip_save_error);
                }
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bgExecutor.shutdown();
    }
}
