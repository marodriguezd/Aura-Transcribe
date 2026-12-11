package com.marodriguezd.auratranscribe;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

public class AccessibilityDisclosureActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_accessibility_disclosure);

        SystemBars.pad(findViewById(R.id.a11y_disclosure_root));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) toolbar.setNavigationOnClickListener(v -> finish());

        MaterialButton continueButton = findViewById(R.id.btn_disclosure_continue);
        if (continueButton != null) continueButton.setOnClickListener(v -> {
            if (RestrictedSettingsGuide.showIfNeeded(this,
                    RestrictedSettingsGuide.Target.ACCESSIBILITY,
                    this::openAccessibilitySettings, null)) {
                return;
            }
            openAccessibilitySettings();
        });

        MaterialButton declineButton = findViewById(R.id.btn_disclosure_decline);
        if (declineButton != null) declineButton.setOnClickListener(v -> finish());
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
                UiNotify.longToast(this, R.string.a11y_disclosure_no_settings);
            }
        }
        finish();
    }
}
