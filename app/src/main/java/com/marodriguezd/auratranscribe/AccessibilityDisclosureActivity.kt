package com.marodriguezd.auratranscribe

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton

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
class AccessibilityDisclosureActivity : AppCompatActivity() {

    private var mAwaitingReturn = false
    private var mVerifiedEnabled = false
    private var mStatusText: TextView? = null
    private var mContinueButton: MaterialButton? = null
    private var mDeclineButton: MaterialButton? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_accessibility_disclosure)

        SystemBars.pad(findViewById(R.id.a11y_disclosure_root))

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        if (toolbar != null) toolbar.setNavigationOnClickListener { finish() }

        mStatusText = findViewById(R.id.txt_disclosure_status)
        mContinueButton = findViewById(R.id.btn_disclosure_continue)
        mDeclineButton = findViewById(R.id.btn_disclosure_decline)

        // §3.16 (Neon re-audit nº 3, R-11): the consent button
        // wears the house Lamé corners painted by the drawable
        // itself, not Material's shape drawable. The nº 2 piece
        // rode the curve on the button's shape model (the
        // AuraLameShapes button seat), but at this seat the
        // 24 dp corner span overlaps the ~40 dp button height
        // inside Material's path provider: the render measured
        // a near-circular arc plus a straight stroke spur at
        // both vertical edges, where the provider folds the
        // negative-length edges. The layout annuls the button's
        // own tint, stroke and insets; the drawable paints the
        // one capped path with the style's own state fills and
        // the button's resolved ripple colour.
        mContinueButton?.let {
            it.background = AuraSquircleDrawable.primaryButtonBackground(
                this, it.rippleColor
            )
        }

        if (savedInstanceState != null) {
            mAwaitingReturn = savedInstanceState.getBoolean(STATE_AWAITING_RETURN, false)
            mVerifiedEnabled = savedInstanceState.getBoolean(STATE_VERIFIED_ENABLED, false)
        }

        mContinueButton?.setOnClickListener { onContinueClicked() }
        mDeclineButton?.setOnClickListener { finish() }
        if (mVerifiedEnabled) renderVerifiedState()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_AWAITING_RETURN, mAwaitingReturn)
        outState.putBoolean(STATE_VERIFIED_ENABLED, mVerifiedEnabled)
    }

    override fun onResume() {
        super.onResume()
        if (!mAwaitingReturn || mVerifiedEnabled) return
        mAwaitingReturn = false
        if (FloatingDictationAccessibilityService.isEnabled()) {
            mVerifiedEnabled = true
            renderVerifiedState()
        } else {
            showStatus(R.string.a11y_disclosure_status_not_yet)
            mContinueButton?.setText(R.string.a11y_disclosure_retry)
        }
    }

    private fun onContinueClicked() {
        if (mVerifiedEnabled) {
            finish()
            return
        }
        // The verification on the next onResume covers both exits:
        // the guide's app-info detour and the settings screen itself.
        mAwaitingReturn = true
        if (RestrictedSettingsGuide.showIfNeeded(
                this,
                RestrictedSettingsGuide.Target.ACCESSIBILITY,
                ::openAccessibilitySettings, null
            )
        ) {
            return
        }
        openAccessibilitySettings()
    }

    private fun renderVerifiedState() {
        showStatus(R.string.a11y_disclosure_status_enabled)
        mContinueButton?.setText(R.string.a11y_disclosure_done)
        mDeclineButton?.visibility = View.GONE
    }

    private fun showStatus(textRes: Int) {
        val statusText = mStatusText ?: return
        statusText.setText(textRes)
        statusText.visibility = View.VISIBLE
    }

    private fun openAccessibilitySettings() {
        var opened = false
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            opened = true
        } catch (e: ActivityNotFoundException) {
        }
        if (!opened) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (e: ActivityNotFoundException) {
                mAwaitingReturn = false
                UiNotify.longToast(this, R.string.a11y_disclosure_no_settings)
            }
        }
        // No finish(): this screen is the way back, and onResume
        // verifies what the user managed to do out there.
    }

    companion object {
        private const val STATE_AWAITING_RETURN = "awaiting_return"
        private const val STATE_VERIFIED_ENABLED = "verified_enabled"
    }
}
