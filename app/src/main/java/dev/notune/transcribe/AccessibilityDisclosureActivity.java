package dev.notune.transcribe;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

public class AccessibilityDisclosureActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_accessibility_disclosure);

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.a11y_disclosure_root), (v, windowInsets) -> {
                    Insets insets = windowInsets.getInsets(
                            WindowInsetsCompat.Type.systemBars()
                                    | WindowInsetsCompat.Type.displayCutout());
                    v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
                    return windowInsets;
                });

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) {
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        MaterialButton continueButton = findViewById(R.id.btn_disclosure_continue);
        if (continueButton != null) {
            continueButton.setOnClickListener(v -> openAccessibilitySettings());
        }

        MaterialButton declineButton = findViewById(R.id.btn_disclosure_decline);
        if (declineButton != null) {
            declineButton.setOnClickListener(v -> finish());
        }
    }

    private void openAccessibilitySettings() {
        boolean opened = false;
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            opened = true;
        } catch (android.content.ActivityNotFoundException e) {
        }
        if (!opened) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (android.content.ActivityNotFoundException e) {
                android.widget.Toast.makeText(this, R.string.a11y_disclosure_no_settings,
                        android.widget.Toast.LENGTH_LONG).show();
            }
        }
        finish();
    }
}
