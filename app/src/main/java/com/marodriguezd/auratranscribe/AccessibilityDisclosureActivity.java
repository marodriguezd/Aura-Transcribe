package com.marodriguezd.auratranscribe;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

/**
 * The accessibility disclosure and guided setup in one screen. The
 * disclosure text says what the service can see, why it is optional
 * and what it unlocks; continuing walks the user through the
 * restricted-settings guide (when it applies) into Android's
 * Accessibility settings — and, unlike the original flow, this screen
 * stays alive underneath: on return it verifies whether the service
 * actually came on and says so, offering the next step (done, back to
 * the bubble switch) or a retry through the guide. Before this, the
 * activity finished as it opened Settings and the user came back
 * blind, with no way to know whether they had succeeded.
 */
public class AccessibilityDisclosureActivity extends AppCompatActivity {

    private static final String STATE_AWAITING_RETURN = "awaiting_return";
    private static final String STATE_VERIFIED_ENABLED = "verified_enabled";

    private boolean mAwaitingReturn;
    private boolean mVerifiedEnabled;
    private TextView mStatusText;
    private MaterialButton mContinueButton;
    private MaterialButton mDeclineButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_accessibility_disclosure);

        SystemBars.pad(findViewById(R.id.a11y_disclosure_root));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar != null) toolbar.setNavigationOnClickListener(v -> finish());

        mStatusText = findViewById(R.id.txt_disclosure_status);
        mContinueButton = findViewById(R.id.btn_disclosure_continue);
        mDeclineButton = findViewById(R.id.btn_disclosure_decline);

        if (savedInstanceState != null) {
            mAwaitingReturn = savedInstanceState.getBoolean(STATE_AWAITING_RETURN, false);
            mVerifiedEnabled = savedInstanceState.getBoolean(STATE_VERIFIED_ENABLED, false);
        }

        if (mContinueButton != null) {
            mContinueButton.setOnClickListener(v -> onContinueClicked());
        }
        if (mDeclineButton != null) {
            mDeclineButton.setOnClickListener(v -> finish());
        }
        if (mVerifiedEnabled) renderVerifiedState();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_AWAITING_RETURN, mAwaitingReturn);
        outState.putBoolean(STATE_VERIFIED_ENABLED, mVerifiedEnabled);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!mAwaitingReturn || mVerifiedEnabled) return;
        mAwaitingReturn = false;
        if (FloatingDictationAccessibilityService.isEnabled()) {
            mVerifiedEnabled = true;
            renderVerifiedState();
        } else {
            showStatus(R.string.a11y_disclosure_status_not_yet);
            if (mContinueButton != null) {
                mContinueButton.setText(R.string.a11y_disclosure_retry);
            }
        }
    }

    private void onContinueClicked() {
        if (mVerifiedEnabled) {
            finish();
            return;
        }
        // The verification on the next onResume covers both exits:
        // the guide's app-info detour and the settings screen itself.
        mAwaitingReturn = true;
        if (RestrictedSettingsGuide.showIfNeeded(this,
                RestrictedSettingsGuide.Target.ACCESSIBILITY,
                this::openAccessibilitySettings, null)) {
            return;
        }
        openAccessibilitySettings();
    }

    private void renderVerifiedState() {
        showStatus(R.string.a11y_disclosure_status_enabled);
        if (mContinueButton != null) {
            mContinueButton.setText(R.string.a11y_disclosure_done);
        }
        if (mDeclineButton != null) mDeclineButton.setVisibility(View.GONE);
    }

    private void showStatus(int textRes) {
        if (mStatusText == null) return;
        mStatusText.setText(textRes);
        mStatusText.setVisibility(View.VISIBLE);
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
                mAwaitingReturn = false;
                UiNotify.longToast(this, R.string.a11y_disclosure_no_settings);
            }
        }
        // No finish(): this screen is the way back, and onResume
        // verifies what the user managed to do out there.
    }
}
