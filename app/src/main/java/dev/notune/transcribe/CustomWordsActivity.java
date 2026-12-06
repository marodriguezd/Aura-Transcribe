package dev.notune.transcribe;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CustomWordsActivity extends AppCompatActivity {
    private SettingsManager settings;
    private Set<String> initialWords = new HashSet<>();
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

        applyInsets(findViewById(R.id.custom_words_root));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) {
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        MaterialSwitch switchAutoLearn = findViewById(R.id.switch_auto_learn_words);
        TextInputEditText edit = findViewById(R.id.edit_words);
        Button save = findViewById(R.id.btn_save);
        switchAutoLearn.setEnabled(false);
        edit.setEnabled(false);
        save.setEnabled(false);

        loadWordsAsync(switchAutoLearn, edit, save);
        save.setOnClickListener(v -> saveWordsAsync(edit, save));
    }

    private void applyInsets(View rootView) {
        if (rootView == null) return;
        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
            );
            v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });
    }

    private void loadWordsAsync(MaterialSwitch switchAutoLearn, TextInputEditText edit,
                                Button save) {
        bgExecutor.execute(() -> {
            final boolean autoLearn = settings.isAutoLearnWordsEnabled();
            final String loaded = loadWords();
            final Set<String> parsedInitial = CorrectionLearner.parseCustomWords(loaded);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                switchAutoLearn.setChecked(autoLearn);
                switchAutoLearn.setEnabled(true);
                switchAutoLearn.setOnCheckedChangeListener((buttonView, isChecked) ->
                        bgExecutor.execute(() -> settings.setAutoLearnWordsEnabled(isChecked)));
                initialWords = parsedInitial;
                edit.setText(loaded);
                edit.setEnabled(true);
                save.setEnabled(true);
            });
        });
    }

    private void saveWordsAsync(TextInputEditText edit, Button save) {
        final String newContent = edit.getText() != null ? edit.getText().toString() : "";
        final Set<String> initialSnapshot = new HashSet<>(initialWords);
        save.setEnabled(false);
        bgExecutor.execute(() -> {
            final boolean saved = saveWords(newContent);
            if (saved) {
                Set<String> remaining = CorrectionLearner.parseCustomWords(newContent);
                Set<String> removed = new HashSet<>(initialSnapshot);
                removed.removeAll(remaining);
                if (!removed.isEmpty()) {
                    new CorrectionLearner(getFilesDir()).removeCandidates(removed);
                }
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                UiNotify.shortToast(this, saved ? R.string.cw_saved : R.string.cw_save_error);

                if (saved) {
                    finish();
                } else {
                    save.setEnabled(true);
                }
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bgExecutor.shutdown();
    }

    private String loadWords() {
        return MarkerFileHelper.readString(this, "custom_words", "");
    }

    private boolean saveWords(String content) {
        String trimmed = content.trim();
        if (trimmed.isEmpty()) {
            MarkerFileHelper.delete(this, "custom_words");
            return MarkerFileHelper.readString(this, "custom_words", "").isEmpty();
        }
        MarkerFileHelper.writeString(this, "custom_words", trimmed);
        return trimmed.equals(MarkerFileHelper.readString(this, "custom_words", null));
    }
}
