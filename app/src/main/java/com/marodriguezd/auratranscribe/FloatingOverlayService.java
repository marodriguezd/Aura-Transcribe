package com.marodriguezd.auratranscribe;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;

import androidx.annotation.StringRes;
import androidx.core.app.NotificationCompat;
import androidx.core.widget.ImageViewCompat;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FloatingOverlayService extends Service {
    private static final String TAG = "FloatingOverlayService";
    private static final String CHANNEL_ID = "floating_dictation_channel";
    private static final int NOTIFICATION_ID = 404;
    private static final int SETUP_ERROR_NOTIFICATION_ID = 405;
    public static final String ACTION_START = "com.marodriguezd.auratranscribe.action.START_FLOATING";
    public static final String ACTION_STOP = "com.marodriguezd.auratranscribe.action.STOP_FLOATING";

    public static final String ACTION_REFRESH_SCOPE =
            "com.marodriguezd.auratranscribe.action.REFRESH_FLOATING_SCOPE";

    public static final String ACTION_SHOW =
            "com.marodriguezd.auratranscribe.action.SHOW_FLOATING";
    private static final String BUBBLE_POS_MARKER = MarkerStore.FLOATING_BUBBLE_POS;
    private static final String SNOOZE_MARKER = MarkerStore.FLOATING_SNOOZED;
    /** Waveform alpha while the pill processes audio (Wispr photo _8: the wave
     * stays visible but faded next to the spinner, so the pill keeps its width
     * and reads as working, not idle). */
    private static final float BUBBLE_WAVEFORM_PROCESSING_ALPHA = 0.35f;

    static {
        NativeLibraries.ensureAsrLoaded(TAG, false);
    }

    WindowManager mWindowManager;
    View mOverlayView;
    WindowManager.LayoutParams mParams;
    private boolean mViewIsNight;
    private View mBubbleRoot;
    private View mBubbleContent;
    private View mBubbleCenter;
    private View mBubbleCenterContent;
    private View mRestingBadge;
    private View mPasteBadge;
    private View mPillCancelWrap;
    private View mPillConfirmWrap;
    private View mPillGapStart;
    private View mPillGapEnd;
    private WaveformView mBubbleWaveform;
    private WaveformView mPanelWaveform;
    private View mStatusDot;
    private ImageView mMoreButton;
    private View mActionStrip;
    private View mPanelRoot;
    private View mTutorialRoot;
    private View mRecordCircle;
    private ValueAnimator mPulseAnimator;
    private TextView mStatusText;
    private ProgressBar mProgress;
    private MaterialSwitch mPpToggle;
    private Button mCancelButton;
    private Button mModeButton;
    private ImageView mCloseButton;
    private View mRecordRow;
    private ImageView mBubbleIcon;
    private ImageView mPillCancel;
    private ImageView mPillConfirm;
    private ImageView mMicIcon;
    private Button mInsertButton;
    private TextView mHintText;
    private ImageView mStopButton;
    private Runnable mPillConfirmResetRunnable;
    private int mPillConfirmGeneration;
    private boolean mPillConfirmShowing = false;
    private ProgressBar mBubbleProgress;
    private int mBubbleX = 20;
    private int mBubbleY = 200;
    private OverlayDismissTarget mDismiss;
    private static final long INACTIVITY_REST_DELAY_MS = 2500L;
    private static final long ANCHOR_MOVE_MS = 200L;
    private static final long CARET_ANCHOR_DELAY_MS = 120L;
    public static final int RESTING_PILL_WIDTH_DP = 56;
    /** Height of the resting piece: with the 56 dp width it reads as a
     * rounded square carrying the Aura mark, like the Wispr Flow resting
     * bubble carries its brand glyph, instead of a squashed pill. */
    public static final int RESTING_PILL_HEIGHT_DP = 56;
    /** Height of the three-piece pill row (the 48 dp touch-target row). */
    public static final int PILL_ROW_HEIGHT_DP = 48;
    /** Room around the pill row inside the overlay window, so the 6 dp
     * elevation shadow of each piece is drawn instead of clipped at the
     * window edge (Wispr photo _7: three separate floating pieces). */
    public static final int PILL_SHADOW_MARGIN_DP = 8;
    /** Gap between the [X] circle, the centre pill and the [✓] circle. */
    public static final int PILL_PIECE_GAP_DP = 8;
    private static final long DELIVERY_CONFIRM_HOLD_MS = 700L;
    private static final long DELIVERY_CONFIRM_FADE_MS = 180L;
    private static final long PILL_CONFIRM_HOLD_MS = 1100L;
    private static final long HOLD_TO_TALK_DELAY_MS = 200L;
    private static final long SESSION_WARNING_DISPLAY_MS = 4000L;
    private static final int BLUR_BEHIND_RADIUS_DP = 24;
    private ValueAnimator mSnapAnimator;
    private ValueAnimator mDockAnimator;
    private ValueAnimator mMoveAnimator;
    private int mMoveTargetX;
    private int mMoveTargetY;
    private boolean mMoveTargetValid = false;
    private boolean mIsResting = false;
    private boolean mIsRestingLeft = false;
    private boolean mIsRestingInPlace = false;
    /** Which surface the centre piece is currently painted with: the
     * resting square ({@code true}) or the active capsule row
     * ({@code false}). The layout inflates the capsule row, so this
     * starts false and is reset on every (re)inflation in
     * {@link #bindOverlayViews()}; {@link #updatePillGlyph()} repaints
     * whenever {@link OverlayPillPolicy#restingSurface} disagrees, so
     * the idle pill can never be left wearing the active row. */
    private boolean mSurfaceResting = false;
    private int mPreImeY = -1;
    int mLastImeHeight = 0;

    /** Cadence of the no-accessibility keyboard poll (see
     * {@link #pollImeHeight}): fast enough that the bubble tracks the
     * keyboard within a fraction of a second, slow enough that the
     * WindowManager metrics query stays negligible. */
    private static final long IME_POLL_INTERVAL_MS = 400L;
    private boolean mImePollerRunning;
    private final Runnable mImePoller = new Runnable() {
        @Override
        public void run() {
            if (mIsDestroyed) {
                mImePollerRunning = false;
                return;
            }
            pollImeHeight();
            if (mMainHandler != null) mMainHandler.postDelayed(this, IME_POLL_INTERVAL_MS);
        }
    };
    private boolean mHoldArmed = false;
    private final Runnable mHoldStartRunnable = this::beginHoldRecording;
    private final Runnable mSessionWarningRunnable = this::showSessionLimitWarning;
    private final Runnable mSessionStopRunnable = this::stopAtSessionLimit;
    private final Runnable mSessionWarningClearRunnable = this::clearSessionLimitWarning;
    private static volatile boolean sIsRunning = false;
    private final Runnable mCaretAnchorRunnable = this::anchorToCaret;
    OverlaySnoozeController mSnooze;
    private OverlayScopeController mScope;

    public static boolean isRunning() {
        return sIsRunning;
    }

    private final Runnable mInactivityRunnable = this::enterRestingState;
    private final Runnable mSnoozeReturnRunnable = this::leaveSnooze;
    private final Runnable mDeliveryConfirmRunnable = this::fadeOutDeliveryConfirmation;
    private int mLastScreenWidth = 0;
    private final LatestValue mPendingBubblePosition = new LatestValue();
    private ExecutorService mPositionWriter;
    private final Runnable mWriteBubblePosition = () -> {
        String value = mPendingBubblePosition.take();
        if (value == null) return;
        try {
            MarkerFileHelper.writeString(getApplicationContext(), BUBBLE_POS_MARKER, value);
        } catch (RuntimeException t) {
            Log.w(TAG, "Could not save the bubble position", t);
        }
    };
    Handler mMainHandler;
    private final OverlaySessionController mSession = new OverlaySessionController();
    /** Expanded card or compact pill while streaming (OverlayBubbleMode).
     * Default COMPACT (capsule-first) until the marker is read; the marker
     * is loaded off the main thread, like the bubble position. Only a
     * stored "expanded" — written solely by the mode button, so always an
     * explicit user choice — switches a session to the card. */
    private OverlayBubbleMode.Mode mBubbleMode = OverlayBubbleMode.Mode.COMPACT;
    /** Latest real partial of the running session, or null. Recorded as
     * session data only: since 2026-12-11 the floating card never renders
     * transcript text (waveform and state glyphs only, Miguel's design
     * call), so nothing paints this — it is kept because the delivery and
     * history paths treat the latest partial as the session's fallback
     * text. Never synthesised: only onPartialText writes it, so a
     * non-streaming model (Parakeet V3) leaves it null. */
    private String mLastPartial = null;
    private String mLastStatus = "Ready";
    private String mLastRawTranscript = null;
    private DictationContext mSessionDictationContext = DictationContext.EMPTY;
    private String mTranscribedResult = null;
    volatile boolean mIsDestroyed = false;

    /** Snippet cache for {@link #deliverFinalText}: loaded off the UI
     * thread by {@link #refreshSnippetsAsync()} and reloaded whenever the
     * {@code snippets} marker changes on disk, so the delivery path never
     * does file I/O. */
    private volatile List<SnippetStore.Snippet> mSnippets = Collections.emptyList();
    private volatile long mSnippetsLoadedMtime = -1L;

    @Override
    public void onCreate() {
        super.onCreate();
        mMainHandler = new Handler(Looper.getMainLooper());
        mPositionWriter = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "overlay-position");
            t.setDaemon(true);
            return t;
        });
        mWindowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        mDismiss = new OverlayDismissTarget(this);
        mScope = new OverlayScopeController(this);
        refreshSnippetsAsync();
        loadBubbleMode();
        initSnooze();
        if (!hasStartPermissions() || !startNativeForeground()) return;
        attachOverlayView();
    }

    private void initSnooze() {
        mSnooze = new OverlaySnoozeController(
                new OverlaySnoozeController.Storage() {
                    @Override
                    public String read() {
                        return MarkerFileHelper.readString(FloatingOverlayService.this, SNOOZE_MARKER, null);
                    }

                    @Override
                    public void write(String value) {
                        MarkerFileHelper.writeString(FloatingOverlayService.this, SNOOZE_MARKER, value);
                    }
                },
                this::scheduleSnoozeReturn,
                () -> {
                    if (mMainHandler != null) mMainHandler.removeCallbacks(mSnoozeReturnRunnable);
                });
        mSnooze.restore(System.currentTimeMillis());
    }

    private boolean hasStartPermissions() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            failStart("RECORD_AUDIO not granted; refusing to start floating service",
                    R.string.floating_service_name, R.string.floating_need_mic_body, null);
            return false;
        }
        if (!Settings.canDrawOverlays(this)) {
            failStart("Overlay permission missing; refusing to start floating service",
                    R.string.floating_overlay_permission_title,
                    R.string.floating_overlay_permission_msg, null);
            return false;
        }
        return true;
    }

    private boolean startNativeForeground() {
        try {
            initNative(this);
        } catch (Throwable t) {
            failStart("Error in initNative", R.string.floating_service_name,
                    R.string.floating_start_failed_body, t);
            return false;
        }
        try {
            startMicrophoneForeground();
        } catch (Throwable t) {
            failStart("Failed to start foreground service", R.string.floating_service_name,
                    R.string.floating_start_failed_body, t);
            return false;
        }
        return true;
    }

    private void attachOverlayView() {
        try {
            setupOverlayView();
            AudioDeviceManager.withMicMode(this,
                    mode -> AudioDeviceManager.prewarmMicrophone(this, mode));
            sIsRunning = true;
        } catch (Throwable t) {
            failStart("Failed to attach overlay view", R.string.floating_service_name,
                    R.string.floating_start_failed_body, t);
        }
    }

    private void startMicrophoneForeground() {
        createNotificationChannel();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIFICATION_ID, buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIFICATION_ID, buildNotification());
        }
    }

    /** Reports a start-up failure to the user and abandons the service. */
    private void failStart(String logMessage, @StringRes int titleRes, @StringRes int bodyRes,
                           Throwable error) {
        if (error == null) {
            Log.w(TAG, logMessage);
        } else {
            Log.e(TAG, logMessage, error);
        }
        notifySetupError(getString(titleRes), getString(bodyRes));
        stopSelf();
    }

    private void createNotificationChannel() {
        Notifications.ensureChannel(this, CHANNEL_ID,
                R.string.floating_service_name, R.string.floating_service_description);
    }

    private Notification buildNotification() {
        PendingIntent stopPi = Notifications.serviceIntent(
                this, FloatingOverlayService.class, ACTION_STOP, 2);
        PendingIntent showPi = Notifications.serviceIntent(
                this, FloatingOverlayService.class, ACTION_SHOW, 3);
        NotificationCompat.Builder builder = Notifications.ongoing(this, CHANNEL_ID,
                R.string.floating_service_name, OverlayNotifications.bodyRes(mSnooze.isSnoozed()),
                R.drawable.ic_mic, showPi);
        if (OverlayNotifications.showsShowAction(mSnooze.isSnoozed())) {
            builder.addAction(R.drawable.ic_mic,
                    getString(R.string.floating_notification_show), showPi);
        }
        return builder.addAction(R.drawable.ic_close,
                        getString(R.string.floating_notification_stop), stopPi)
                .build();
    }

    private void refreshNotification() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(NOTIFICATION_ID, buildNotification());
        } catch (Throwable t) {
            Log.w(TAG, "Could not update the floating notification", t);
        }
    }

    private void notifySetupError(String title, String body) {
        try {
            createNotificationChannel();
            PendingIntent pi = PendingIntent.getActivity(
                    this,
                    0,
                    new Intent(this, MainActivity.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notifications.post(this, SETUP_ERROR_NOTIFICATION_ID, CHANNEL_ID, title, body,
                    R.drawable.ic_mic, pi);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to show setup error notification", t);
        }
    }

    private void bindOverlayViews() {
        mBubbleRoot = mOverlayView.findViewById(R.id.floating_bubble_root);
        mBubbleContent = mOverlayView.findViewById(R.id.floating_bubble_content);
        mBubbleCenter = mOverlayView.findViewById(R.id.floating_bubble_center);
        mBubbleCenterContent = mOverlayView.findViewById(R.id.floating_bubble_center_content);
        mRestingBadge = mOverlayView.findViewById(R.id.floating_resting_badge);
        mPasteBadge = mOverlayView.findViewById(R.id.floating_paste_badge);
        mPillCancelWrap = mOverlayView.findViewById(R.id.floating_pill_cancel_wrap);
        mPillConfirmWrap = mOverlayView.findViewById(R.id.floating_pill_confirm_wrap);
        mPillGapStart = mOverlayView.findViewById(R.id.floating_pill_gap_start);
        mPillGapEnd = mOverlayView.findViewById(R.id.floating_pill_gap_end);
        mBubbleWaveform = mOverlayView.findViewById(R.id.floating_bubble_waveform);
        mPanelWaveform = mOverlayView.findViewById(R.id.floating_panel_waveform);
        mStatusDot = mOverlayView.findViewById(R.id.floating_status_dot);
        mMoreButton = mOverlayView.findViewById(R.id.floating_more_button);
        mActionStrip = mOverlayView.findViewById(R.id.floating_action_strip);
        mPanelRoot = mOverlayView.findViewById(R.id.floating_panel_root);
        mTutorialRoot = mOverlayView.findViewById(R.id.floating_tutorial_root);
        View tutorialDismiss = mOverlayView.findViewById(R.id.floating_tutorial_dismiss);
        if (tutorialDismiss != null) {
            tutorialDismiss.setOnClickListener(v -> {
                dismissTutorial();
                if (!mSession.isRecording() && !mSession.isResultPending()
                        && mTranscribedResult == null && isPanelVisible()) {
                    collapsePanel();
                }
            });
        }

        mStatusText = mOverlayView.findViewById(R.id.floating_status_text);
        mProgress = mOverlayView.findViewById(R.id.floating_progress);
        mPpToggle = mOverlayView.findViewById(R.id.floating_pp_toggle);
        mCancelButton = mOverlayView.findViewById(R.id.floating_cancel_button);
        mModeButton = mOverlayView.findViewById(R.id.floating_mode_button);
        mCloseButton = mOverlayView.findViewById(R.id.floating_close_button);
        mRecordRow = mOverlayView.findViewById(R.id.floating_record_row);
        mRecordCircle = mOverlayView.findViewById(R.id.floating_record_circle);
        mBubbleIcon = mOverlayView.findViewById(R.id.floating_bubble_icon);
        mPillCancel = mOverlayView.findViewById(R.id.floating_pill_cancel);
        mPillConfirm = mOverlayView.findViewById(R.id.floating_pill_confirm);
        mMicIcon = mOverlayView.findViewById(R.id.floating_mic_icon);
        mInsertButton = mOverlayView.findViewById(R.id.floating_insert_button);
        mHintText = mOverlayView.findViewById(R.id.floating_hint);
        mStopButton = mOverlayView.findViewById(R.id.floating_stop_button);
        mBubbleProgress = mOverlayView.findViewById(R.id.floating_bubble_progress);
        // A freshly inflated view wears the layout's capsule row; the next
        // updatePillGlyph() paints whichever surface the state demands.
        mSurfaceResting = false;
    }

    private void setupOverlayView() {
        mOverlayView = inflateThemedOverlay();
        bindOverlayViews();
        createWindowParams();
        setupGestureAndListeners();
        applyOverlayIconTints();
        mWindowManager.addView(mOverlayView, mParams);
        mLastScreenWidth = getRealScreenWidth();
        attachWindowInsetsListener();
        installAccessibilityListeners();
        seedScopeFromCurrentFocus();
        scheduleInactivityTimer();
        maybeShowFirstUseTutorial();
    }

    /**
     * First-use tutorial (piece 4.4): the first time the bubble is set
     * up, the card opens once with the gestures explained — hold to
     * talk, drag to dismiss, where the text lands. The
     * {@code floating_tutorial_seen} marker is written when the user
     * dismisses it (or starts a session), so it never comes back; a
     * theme-driven view rebuild while it is still unseen simply shows
     * it again, which is still the first use.
     */
    private void maybeShowFirstUseTutorial() {
        if (mTutorialRoot == null) return;
        if (new SettingsManager(this).isFloatingTutorialSeen()) return;
        mTutorialRoot.setVisibility(View.VISIBLE);
        expandPanel();
    }

    /** Hides the first-use tutorial and records that it has been seen. */
    private void dismissTutorial() {
        if (mTutorialRoot == null || mTutorialRoot.getVisibility() != View.VISIBLE) return;
        mTutorialRoot.setVisibility(View.GONE);
        new SettingsManager(this).setFloatingTutorialSeen();
    }

    private View inflateThemedOverlay() {
        Context night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this));
        mViewIsNight = ThemePrefs.isNight(night);
        Context themed = new android.view.ContextThemeWrapper(night, R.style.AppTheme);
        // Root must stay null: the overlay root is attached to the WindowManager,
        // so it must not be measured against a parent view at inflation time.
        return LayoutInflater.from(themed).inflate(R.layout.overlay_floating_dictation, null);
    }

    private void createWindowParams() {
        mParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        mParams.gravity = Gravity.TOP | Gravity.START;
        mParams.x = mBubbleX;
        mParams.y = mBubbleY;
        loadBubblePosition();
    }

    private void installAccessibilityListeners() {
        FloatingDictationAccessibilityService.setFocusListener(
                isEditableFocused -> postToMain(() -> onTextFieldFocusChanged(isEditableFocused)));
        FloatingDictationAccessibilityService.setCaretMoveListener(this::onCaretMoved);
        FloatingDictationAccessibilityService.setAvailabilityListener(
                available -> postToMain(this::onAccessibilityAvailabilityChanged));
    }

    private void postToMain(Runnable action) {
        if (mMainHandler == null) return;
        mMainHandler.post(() -> {
            if (mIsDestroyed) return;
            action.run();
        });
    }

    private void seedScopeFromCurrentFocus() {
        Boolean fieldFocused = FloatingDictationAccessibilityService.probeInputFieldFocused();
        if (fieldFocused == null && !mScope.isSeedRetried() && mMainHandler != null) {
            mScope.markSeedRetried();
            mMainHandler.postDelayed(this::seedScopeFromCurrentFocus, 700L);
            return;
        }
        if (fieldFocused != null) mScope.setFieldFocused(fieldFocused);
        mScope.markStateKnown();

        mScope.apply(false);
        if (mScope.isFieldFocused()) anchorToCaret();
    }

    private void onTextFieldFocusChanged(boolean focused) {
        mScope.setFieldFocused(focused);
        mScope.markStateKnown();
        if (focused) {
            leaveSnooze();
            mScope.cancelHide();
            mScope.apply();
            if (mIsResting && isAnchoredToField()) leaveRestingState(false);
            anchorToCaret();
            int imeHeight = currentImeHeight();
            if (imeHeight <= 0) imeHeight = (int) (getRealScreenHeight() * 0.35f);
            handleImeVisibility(imeHeight);
            return;
        }
        handleImeVisibility(0);
        mScope.scheduleHide();

        returnToSavedSpot(true);
    }

    /** The IME height the WindowManager metrics report right now
     * (API 30+), independent of this window's own insets: the
     * corroborating reading for the keyboard signal, used by the
     * scope corroboration in {@link #handleImeVisibility} and by
     * {@link OverlayScopeController}. Package-private for the
     * controller, like the other scope inputs it reads here. Zero
     * when the query is unavailable (API 26–29, no window manager)
     * or fails. */
    int currentImeHeight() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || mWindowManager == null) return 0;
        try {
            WindowInsets insets = mWindowManager.getCurrentWindowMetrics().getWindowInsets();
            // The height counts only while the IME inset is visible:
            // a dismissed keyboard can keep reporting its last frame
            // height, and a height without visibility is not a keyboard.
            if (!insets.isVisible(WindowInsets.Type.ime())) return 0;
            return insets.getInsets(WindowInsets.Type.ime()).bottom;
        } catch (Throwable t) {
            return 0;
        }
    }

    boolean isSessionActive() {
        return mSession.isRecording()
                || mSession.isResultPending()
                || mTranscribedResult != null
                || isPanelVisible();
    }

    /** A finished transcript is being held for the user (it waits on the
     * clipboard, the card offers its Insert action): the scope keeps the
     * bubble reachable for it even with no field focused. */
    boolean isTranscriptWaiting() {
        return mTranscribedResult != null;
    }

    boolean isFieldScopeEnabled() {
        try {
            return new SettingsManager(this).isFloatingFieldScopeEnabled();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean isAnchoredToField() {
        return mScope.isFieldFocused();
    }

    private boolean anchorToCaret() {
        if (mIsDestroyed || mParams == null || mOverlayView == null
                || mWindowManager == null) return false;
        if (mIsResting) return false;
        if (isPanelVisible()) return false;
        if (!isAnchoredToField()) return false;
        FloatingDictationAccessibilityService.CaretAnchor anchor =
                FloatingDictationAccessibilityService.probeCaretAnchor();
        if (anchor == null) return false;
        float density = getResources().getDisplayMetrics().density;
        int pillWidth = (mBubbleRoot != null && mBubbleRoot.getWidth() > 0)
                ? mBubbleRoot.getWidth() : measureBubbleWidth();
        int pillHeight = (mBubbleRoot != null && mBubbleRoot.getHeight() > 0)
                ? mBubbleRoot.getHeight() : pillWindowHeightPx();
        int[] bars = systemBarInsets();
        // The anchor's floor is the navigation bar — or the keyboard,
        // when it is up: an inexact anchor (the field-bounds fallback
        // for WebView/Compose fields, or an app that does not resize
        // for the keyboard) can otherwise park the pill inside the
        // keyboard's zone, below the caret it serves.
        int bottomInset = OverlayWindowGeometry.effectiveBottomInset(
                bars[1], knownImeHeight(), imeMarginPx());
        int[] offsets = OverlayAnchorPolicy.offsets(
                anchor.x, anchor.top, anchor.bottom, anchor.exact,
                pillWidth, pillHeight,
                getRealScreenWidth(), getRealScreenHeight(),
                bars[0], bottomInset, (int) (OverlayAnchorPolicy.GAP_DP * density));
        // Anchoring an idle pill parks the resting square at the caret
        // (the resting-in-place look), not the capsule row it left the
        // dock with; mid-session this is a no-op re-derivation.
        updatePillGlyph();
        if (offsets[0] == currentMoveTargetX() && offsets[1] == currentMoveTargetY()) return true;
        mPreImeY = -1;

        animateMoveTo(offsets[0], offsets[1], null);
        return true;
    }

    private void onCaretMoved() {
        if (mIsDestroyed || mMainHandler == null) return;
        if (!isAnchoredToField()) return;
        if (mSession.isRecording() || mSession.isResultPending()) return;
        if (mIsResting) return;
        mMainHandler.removeCallbacks(mCaretAnchorRunnable);
        mMainHandler.postDelayed(mCaretAnchorRunnable, CARET_ANCHOR_DELAY_MS);
    }

    private void returnToSavedSpot() {
        returnToSavedSpot(false);
    }

    /**
     * Sends the idle pill back to the saved spot. With
     * {@code sequenceHide} (the focus-loss path) the trip also settles
     * the scope hide that focus loss posted alongside it, per
     * {@link OverlayScopePolicy#homecoming}: the pending hide is held
     * until the pill lands and re-armed there, and if the hide already
     * landed while the saved spot was being read, the window is placed
     * home invisibly instead of staying GONE at its anchored spot.
     * Either way the pill ends up hidden at home, never mid-trip.
     */
    private void returnToSavedSpot(boolean sequenceHide) {
        if (mIsDestroyed || mParams == null || mOverlayView == null
                || mWindowManager == null) return;
        if (mScope.isFieldFocused() || isFieldScopeEnabled()) return;
        if (mSnooze.isSnoozed() || isSessionActive()) return;
        if (!sequenceHide && mScope.isHidden()) return;
        readSavedBubblePosition(saved -> {
            if (mIsDestroyed || mParams == null || mOverlayView == null
                    || mWindowManager == null || !canMoveWindow()) return;
            if (mScope.isFieldFocused() || isFieldScopeEnabled()) return;
            if (mSnooze.isSnoozed() || isSessionActive()) return;
            if (!sequenceHide && mScope.isHidden()) return;
            // Heading home idle: the square is what travels back, not the
            // capsule row the pill may have worn while anchored.
            updatePillGlyph();
            int[] spot = parseSavedSpot(saved);
            if (spot == null) return;
            // Home may sit under an open keyboard (the spot was saved
            // with it closed): travel to the spot's keyboard-displaced
            // twin and let the close restore finish the trip.
            int bubbleHeight = (mBubbleRoot != null && mBubbleRoot.getHeight() > 0)
                    ? mBubbleRoot.getHeight() : pillWindowHeightPx();
            int targetY = displacedYForKeyboard(spot[1], bubbleHeight);
            int homecoming = OverlayScopePolicy.homecoming(sequenceHide, mScope.isHidden());
            if (homecoming == OverlayScopePolicy.HOMECOMING_SNAP) {
                // Already GONE where it was anchored: nobody can see
                // the jump, so place the window home directly, the way
                // the startup read paints the saved spot.
                mBubbleX = spot[0];
                mBubbleY = targetY;
                mParams.x = spot[0];
                mParams.y = targetY;
                updateWindowLayout();
                return;
            }
            if (homecoming == OverlayScopePolicy.HOMECOMING_SEQUENCED) {
                // Hold the hide focus loss posted until the pill is
                // home; the scope re-decides from there. A refocus in
                // the meantime cancels this move, and a cancelled move
                // never runs its end action, so no stale hide is armed.
                mScope.cancelHide();
                animateMoveTo(spot[0], targetY, mScope::scheduleHide);
                return;
            }
            if (spot[0] == currentMoveTargetX() && targetY == currentMoveTargetY()) return;
            animateMoveTo(spot[0], targetY, null);
        });
    }

    private void setupGestureAndListeners() {
        installPillTouchListener();
        installOverlayActions();
    }

    private void installPillTouchListener() {
        mBubbleRoot.setOnTouchListener(new PillTouchListener());
    }

    private final class PillTouchListener implements View.OnTouchListener {
        private int initialX, initialY;
        private float initialTouchX, initialTouchY;
        private boolean isClick = false;
        private boolean mHasStartedDrag = false;
        private boolean mWasRestingOnDown = false;
        private boolean mWasRestingInPlaceOnDown = false;
        private int mSessionIdOnDown = 0;

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            if (mIsDestroyed) return true;
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    return onDown(event);
                case MotionEvent.ACTION_MOVE:
                    return onDrag(event);
                case MotionEvent.ACTION_UP:
                    return onUp(v);
                case MotionEvent.ACTION_CANCEL:
                    return onCancelGesture();
                default:
                    return false;
            }
        }

        private boolean onDown(MotionEvent event) {
            mScope.noteTouch();
            cancelInactivityTimer();
            cancelAnimators();
            mWasRestingOnDown = mIsResting;
            mWasRestingInPlaceOnDown = mIsRestingInPlace;
            initialX = mParams.x;
            initialY = mParams.y;
            initialTouchX = event.getRawX();
            initialTouchY = event.getRawY();
            isClick = true;
            mHasStartedDrag = false;
            mSessionIdOnDown = mSession.sessionId();
            armHoldToTalk();
            if (mBubbleRoot != null) mBubbleRoot.setAlpha(1.0f);
            return true;
        }

        private boolean onDrag(MotionEvent event) {
            mScope.noteTouch();
            int dx = (int) (event.getRawX() - initialTouchX);
            int dy = (int) (event.getRawY() - initialTouchY);
            if (!mHasStartedDrag && OverlayGestures.startsDrag(dx, dy)) beginDrag();
            if (mHasStartedDrag) updateDrag(event, dx, dy);
            return true;
        }

        private void beginDrag() {
            mHasStartedDrag = true;
            isClick = false;
            cancelHoldToTalk();
            mPreImeY = -1;
            leaveRestingState(false);
            if (mWasRestingOnDown && !mWasRestingInPlaceOnDown) {
                float density = getResources().getDisplayMetrics().density;
                int fullWidth = Math.max((int) (48 * density), measureBubbleWidth());
                initialX = OverlayGestures.dragOriginX(mIsRestingLeft,
                        getRealScreenWidth(), fullWidth);
            }
            mDismiss.show();
            tickBubble();
        }

        private void updateDrag(MotionEvent event, int dx, int dy) {
            mParams.x = initialX + dx;
            // The drag is clamped live: with the keyboard up, its top
            // edge (minus the usual margin) is the floor, so the bubble
            // can never be dragged behind it; the status bar is the
            // ceiling, as the release snap already enforced. The
            // dismiss target reads the raw finger position, so
            // snooze-by-drag keeps working while the keyboard is up.
            // Uses the last reported IME height — no WindowManager
            // query per move event.
            int bubbleHeight = (mBubbleRoot != null && mBubbleRoot.getHeight() > 0)
                    ? mBubbleRoot.getHeight() : pillWindowHeightPx();
            mParams.y = clampYForKeyboard(initialY + dy, bubbleHeight, mLastImeHeight);
            mBubbleX = mParams.x;
            mBubbleY = mParams.y;
            updateWindowLayout();
            mDismiss.updateHover(event.getRawX(), event.getRawY());
        }

        private boolean onUp(View v) {
            v.performClick();
            cancelHoldToTalk();
            boolean wasHoldRecording = mSession.holdsRecording();
            if (wasHoldRecording) finishHoldRecording();
            boolean sessionRanDuringGesture = mSession.sessionId() != mSessionIdOnDown;
            boolean dismissRequested = mDismiss.isHovering();
            mDismiss.hide();
            OverlayGestures.Release release = OverlayGestures.onRelease(
                    dismissRequested, wasHoldRecording, isClick,
                    mWasRestingOnDown, sessionRanDuringGesture);
            if (release == OverlayGestures.Release.HIDE_FOR_NOW) hideForNow();
            else if (release == OverlayGestures.Release.RESTING_TAP) onRestingPillTap();
            else if (release == OverlayGestures.Release.PILL_TAP) onPillTap();
            else snapToNearestEdge(null);
            return true;
        }

        private boolean onCancelGesture() {
            cancelHoldToTalk();
            if (mSession.holdsRecording()) finishHoldRecording();
            mDismiss.hide();
            snapToNearestEdge(null);
            return true;
        }
    }

    private void installOverlayActions() {
        mCloseButton.setOnClickListener(v -> collapsePanel());

        if (mMoreButton != null) {
            mMoreButton.setOnClickListener(v -> {
                boolean expanded = mActionStrip == null
                        || mActionStrip.getVisibility() != View.VISIBLE;
                setActionStripExpanded(expanded);
            });
        }

        installPostProcessToggle();

        mCancelButton.setOnClickListener(v -> cancelCurrentTranscription());

        if (mModeButton != null) {
            mModeButton.setOnClickListener(v -> toggleBubbleMode());
            updateModeButton();
        }

        // The listeners live on the circle wrappers (the clickable pieces);
        // the ImageViews inside are only the icons. The wrapper's ripple
        // background is the press feedback, and its content description is
        // what TalkBack announces.
        if (mPillCancelWrap != null) {
            mPillCancelWrap.setOnClickListener(v -> {
                if (mSession.isRecording() || mSession.isResultPending()) {
                    cancelCurrentTranscription();
                }
            });
        }

        if (mPillConfirmWrap != null) {
            mPillConfirmWrap.setOnClickListener(v -> {
                if (mSession.isRecording()) stopRecordingSession();
            });
        }

        mRecordRow.setOnClickListener(v -> {
            if (mSession.isRecording()) {
                stopRecordingSession();
            } else {
                startRecordingSession();
            }
        });

        if (mStopButton != null) {
            mStopButton.setOnClickListener(v -> {
                if (mSession.isRecording()) stopRecordingSession();
            });
        }

        mInsertButton.setOnClickListener(v -> insertPendingResult());
    }

    private void installPostProcessToggle() {
        if (mPpToggle != null) {
            mPpToggle.setEnabled(false);
            mPpToggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (mSuppressPpToggle) return;
                final SettingsManager sm = new SettingsManager(FloatingOverlayService.this);
                if (!isChecked) {
                    sm.setPostProcessEnabledAsync(false);
                    if (!mSession.isRecording() && mStatusText != null
                            && getString(R.string.ime_refining).equals(mStatusText.getText().toString())) {
                        mSession.invalidate();
                        PostProcessor.cancelAllFor(FloatingOverlayService.this);
                        if (mLastRawTranscript != null && !mLastRawTranscript.trim().isEmpty()) {
                            deliverFinalText(mLastRawTranscript);
                        }
                    }
                    return;
                }

                sm.readPostProcessConfigured(mMainHandler::post, usable -> {
                    if (mIsDestroyed) return;
                    if (!buttonView.isChecked()) return;
                    if (!usable) {
                        mSuppressPpToggle = true;
                        try {
                            buttonView.setChecked(false);
                        } finally {
                            mSuppressPpToggle = false;
                        }
                        sm.setPostProcessEnabledAsync(false);
                        int guidanceRes = SettingsManager.PROVIDER_LOCAL_LLM.equals(
                                sm.getProviderId())
                                ? R.string.pp_local_model_required
                                : R.string.pp_not_configured_prompt;
                        UiNotify.longToast(FloatingOverlayService.this, guidanceRes);
                        return;
                    }
                    sm.setPostProcessEnabledAsync(true);
                });
            });
            syncPostProcessToggle();
        }
    }

    private void onRestingPillTap() {
        if (handlePendingResult()) return;
        // A tap on the resting bubble starts dictating at once, on the
        // three-piece capsule — in both modes. The stored mode never
        // opens the card at session start (OverlayBubbleMode
        // .opensCardAtSessionStart is always false); the card appears
        // only on a mid-session expand or when the final text needs
        // review.
        startRecordingSession();
    }

    /** Loads the persisted bubble mode off the main thread; COMPACT until then. */
    private void loadBubbleMode() {
        ExecutorService reader = mPositionWriter;
        if (reader == null || reader.isShutdown()) return;
        reader.execute(() -> {
            String saved = null;
            try {
                saved = MarkerFileHelper.readString(
                        getApplicationContext(), OverlayBubbleMode.MARKER, null);
            } catch (RuntimeException t) {
                Log.w(TAG, "Could not read the bubble mode", t);
            }
            String value = saved;
            if (mMainHandler == null) return;
            mMainHandler.post(() -> {
                if (!mIsDestroyed) {
                    mBubbleMode = OverlayBubbleMode.parse(value);
                    updateModeButton();
                }
            });
        });
    }

    private void saveBubbleMode() {
        ExecutorService writer = mPositionWriter;
        if (writer == null || writer.isShutdown()) return;
        String value = OverlayBubbleMode.serialize(mBubbleMode);
        writer.execute(() -> {
            try {
                MarkerFileHelper.writeString(
                        getApplicationContext(), OverlayBubbleMode.MARKER, value);
            } catch (RuntimeException t) {
                Log.w(TAG, "Could not save the bubble mode", t);
            }
        });
    }

    /**
     * Quick switch between the expanded card and the compact pill, from the
     * card's action strip. The choice persists (it drives this button's
     * label and the next mid-session switch) and applies immediately to a
     * running session: switching to compact collapses the card back to
     * the pill without stopping, switching to expanded opens the card on
     * the partials received so far. It no longer decides where the next
     * session starts — every session starts on the capsule.
     */
    private void toggleBubbleMode() {
        mBubbleMode = OverlayBubbleMode.toggle(mBubbleMode);
        saveBubbleMode();
        updateModeButton();
        if (mSession.isRecording() || mSession.isResultPending()) {
            if (mBubbleMode == OverlayBubbleMode.Mode.COMPACT && isPanelVisible()) {
                collapsePanel();
            } else if (mBubbleMode == OverlayBubbleMode.Mode.EXPANDED
                    && !isPanelVisible()) {
                expandPanel();
            }
        }
    }

    /** The button offers the mode it switches to, so its label is the action. */
    private void updateModeButton() {
        if (mModeButton == null) return;
        mModeButton.setText(mBubbleMode == OverlayBubbleMode.Mode.EXPANDED
                ? R.string.floating_bubble_mode_compact
                : R.string.floating_bubble_mode_expanded);
    }

    private void onPillTap() {
        if (handlePendingResult()) return;
        if (mSession.isRecording()) {
            // Mid-session tap on the capsule body: expand the card on the
            // partials received so far (or collapse it back), as before.
            togglePanel();
            return;
        }
        // Idle pill, shown but not docked at rest: the tap means the
        // same as a tap on the resting bubble — start dictating on the
        // capsule. It used to toggle the card open on its "Listo" state
        // without recording, which is the old shape Miguel kept hitting:
        // since the single-appearance change the idle pill always looks
        // resting, but the docked flag only turns true once the
        // inactivity timer docks it, so most idle taps landed here.
        startRecordingSession();
    }

    private boolean handlePendingResult() {
        if (mIsDestroyed) return true;
        if (mSession.isResultPending()) {
            expandPanel();
            return true;
        }
        if (mTranscribedResult != null) {
            retryPillPaste();
            return true;
        }
        return false;
    }

    private void togglePanel() {
        if (mPanelRoot.getVisibility() == View.VISIBLE) {
            collapsePanel();
        } else {
            expandPanel();
        }
    }

    private void expandPanel() {
        cancelInactivityTimer();
        cancelDeliveryConfirmation();
        leaveRestingState(false);

        if (!mSession.isRecording() && !mSession.isResultPending() && mTranscribedResult == null
                && mStatusText != null) {
            mStatusText.setText(R.string.floating_status_ready);
        }

        boolean wasVisible = isPanelVisible();
        if (mActionStrip != null) mActionStrip.setVisibility(View.GONE);
        if (mMoreButton != null) mMoreButton.setRotation(0f);
        mBubbleRoot.setVisibility(View.GONE);
        mPanelRoot.setVisibility(View.VISIBLE);
        if (mPpToggle != null) syncPostProcessToggle();

        resizeWindow(true);
        if (!wasVisible) animatePanelIn();

        // Expanding mid-session shows the record row like any other card
        // state: the partials received so far stay recorded in mLastPartial
        // as session data, but the card renders no transcript text.

        updatePillGlyph();
    }

    private void collapsePanel() {
        if (mPanelRoot != null) {
            mPanelRoot.animate().cancel();
            mPanelRoot.setAlpha(1f);
            mPanelRoot.setTranslationY(0f);
        }
        mPanelRoot.setVisibility(View.GONE);
        mBubbleRoot.setVisibility(View.VISIBLE);

        resetBodyToRecordRow();
        mTranscribedResult = null;
        if (mInsertButton != null) mInsertButton.setVisibility(View.GONE);
        resizeWindow(false);

        if (!mSnooze.isSnoozed() && !mScope.isHidden() && anchorToCaret()) {
            scheduleInactivityTimer();
        } else {
            snapToNearestEdge(null);
        }

        mScope.apply();

        updatePillGlyph();
        animatePillIn();
    }

    /** Fades the card in from just below its resting place; geometry is already final. */
    private void animatePanelIn() {
        if (mPanelRoot == null) return;
        mPanelRoot.animate().cancel();
        if (!motionAllowed()) {
            mPanelRoot.setAlpha(1f);
            mPanelRoot.setTranslationY(0f);
            return;
        }
        float offset = 10 * getResources().getDisplayMetrics().density;
        mPanelRoot.setAlpha(0f);
        mPanelRoot.setTranslationY(offset);
        mPanelRoot.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(200)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** Fades the pill back in after the card closes, without touching its geometry. */
    private void animatePillIn() {
        if (mBubbleRoot == null) return;
        mBubbleRoot.animate().cancel();
        if (!motionAllowed()) {
            mBubbleRoot.setAlpha(1f);
            return;
        }
        mBubbleRoot.setAlpha(0f);
        mBubbleRoot.animate()
                .alpha(1f)
                .setDuration(160)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private void setActionStripExpanded(boolean expanded) {
        if (mActionStrip == null) return;
        mActionStrip.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (mMoreButton != null) {
            if (isTouchExplorationEnabled()) {
                mMoreButton.setRotation(expanded ? 180f : 0f);
            } else {
                mMoreButton.animate().rotation(expanded ? 180f : 0f).setDuration(200).start();
            }
        }
    }

    private void resizeWindow(boolean expanded) {
        if (mWindowManager == null || mOverlayView == null || mParams == null) return;
        try {
            if (expanded) {
                float density = getResources().getDisplayMetrics().density;
                int screenWidth = getResources().getDisplayMetrics().widthPixels;
                int margin = (int) (16 * density);
                int[] bars = systemBarInsets();
                int statusBar = bars[0];
                int navBar = bars[1];

                int panelWidth = Math.min(screenWidth - margin * 2, (int) (420 * density));
                panelWidth = Math.max(panelWidth, (int) (280 * density));
                int panelHeight = measurePanelHeight(panelWidth);

                int screenHeight = getRealScreenHeight();
                int bubbleHeight = mBubbleRoot != null && mBubbleRoot.getHeight() > 0
                        ? mBubbleRoot.getHeight() : pillWindowHeightPx();
                int bubbleCenterY = mBubbleY + bubbleHeight / 2;
                int minTop = statusBar + margin;
                int maxTop = screenHeight - navBar - panelHeight - margin - mLastImeHeight;
                int desiredTop = bubbleCenterY - panelHeight / 2;
                int top = Math.max(minTop, Math.min(desiredTop, Math.max(minTop, maxTop)));
                mParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                mParams.width = panelWidth;
                mParams.x = 0;
                mParams.y = top;
            } else {
                mParams.gravity = Gravity.TOP | Gravity.START;
                mParams.width = WindowManager.LayoutParams.WRAP_CONTENT;
                mParams.x = mBubbleX;
                mParams.y = mBubbleY;
            }

            applyWindowBlur(expanded);
            mWindowManager.updateViewLayout(mOverlayView, mParams);
        } catch (Throwable t) {
            Log.w(TAG, "resizeWindow failed", t);
        }
    }

    private void applyWindowBlur(boolean expanded) {
        if (mParams == null) return;
        boolean blur = expanded && isCrossWindowBlurAvailable();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (blur) {
                float density = getResources().getDisplayMetrics().density;
                mParams.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                mParams.setBlurBehindRadius((int) (BLUR_BEHIND_RADIUS_DP * density));
            } else {
                mParams.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
            }
        }
        applyCardSurfaceAlpha(OverlayTheming.cardSurfaceAlpha(expanded, blur));
    }

    private boolean isCrossWindowBlurAvailable() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || mWindowManager == null) return false;
        try {
            return mWindowManager.isCrossWindowBlurEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    private void applyCardSurfaceAlpha(int alpha) {
        if (mPanelRoot == null) return;
        Drawable background = mPanelRoot.getBackground();
        if (background == null) return;
        background.mutate().setAlpha(alpha);
    }

    boolean isTouchExplorationEnabled() {
        try {
            AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
            return am != null && am.isTouchExplorationEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    int getRealScreenHeight() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return mWindowManager.getCurrentWindowMetrics().getBounds().height();
            }
            Point size = new Point();
            mWindowManager.getDefaultDisplay().getRealSize(size);
            return size.y;
        } catch (Throwable t) {
            return getResources().getDisplayMetrics().heightPixels;
        }
    }

    private int measurePanelHeight(int panelWidth) {
        try {
            int widthSpec = View.MeasureSpec.makeMeasureSpec(panelWidth, View.MeasureSpec.EXACTLY);
            int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            mPanelRoot.measure(widthSpec, heightSpec);
            return mPanelRoot.getMeasuredHeight();
        } catch (Throwable t) {
            return (int) (280 * getResources().getDisplayMetrics().density);
        }
    }

    private int measureBubbleWidth() {
        float density = getResources().getDisplayMetrics().density;
        int fallback = (int) (150 * density);
        if (mBubbleRoot == null) return fallback;
        try {
            int widthSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            // The root wraps the 48 dp row plus the 8 dp shadow margin on
            // both sides, so measure it at the full window height.
            int heightSpec = View.MeasureSpec.makeMeasureSpec(
                    restingWindowHeightPx(), View.MeasureSpec.EXACTLY);
            mBubbleRoot.measure(widthSpec, heightSpec);
            int measured = mBubbleRoot.getMeasuredWidth();
            return measured > 0 ? measured : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private void loadBubblePosition() {
        readSavedBubblePosition(this::applySavedBubblePosition);
    }

    private void applySavedBubblePosition(String saved) {
        if (mIsDestroyed || mParams == null) return;
        int[] spot = parseSavedSpot(saved);
        if (spot == null) return;
        mBubbleX = spot[0];
        mParams.x = mBubbleX;
        // The saved spot is the user's own, but painting it verbatim
        // under an already-open keyboard buries the bubble until the
        // next IME event — and if the insets callback landed before
        // this read, that event is already spent. Paint it above the
        // keyboard instead; displacedYForKeyboard remembers the spot
        // so the keyboard closing slides the bubble back to it. This
        // path never writes the marker, so the spot itself is kept.
        mBubbleY = displacedYForKeyboard(spot[1], restingWindowHeightPx());
        mParams.y = mBubbleY;
        int restingWidth = restingWindowWidthPx();
        int screenWidth = getRealScreenWidth();
        if (mBubbleX <= 0) {
            mParams.x = calculateRestingX(true, screenWidth, restingWidth);
            mBubbleX = mParams.x;
            applyRestingAppearance(true);
        } else if (mBubbleX >= screenWidth - restingWidth) {
            mParams.x = calculateRestingX(false, screenWidth, restingWidth);
            mBubbleX = mParams.x;
            applyRestingAppearance(false);
        }
        updateWindowLayout();
    }

    private int[] parseSavedSpot(String saved) {
        if (saved == null || saved.isEmpty()) return null;
        int[] spot = OverlayBubblePosition.parse(
                saved,
                getRealScreenWidth(),
                getRealScreenHeight(),
                restingWindowWidthPx(),
                measureBubbleWidth(),
                restingWindowHeightPx());
        if (spot == null) Log.w(TAG, "Invalid saved bubble position");
        return spot;
    }

    private void readSavedBubblePosition(java.util.function.Consumer<String> callback) {
        if (callback == null) return;
        ExecutorService reader = mPositionWriter;
        if (reader == null || reader.isShutdown()) {
            callback.accept(null);
            return;
        }
        reader.execute(() -> {
            String saved = null;
            try {
                saved = MarkerFileHelper.readString(
                        getApplicationContext(), BUBBLE_POS_MARKER, null);
            } catch (RuntimeException t) {
                Log.w(TAG, "Could not read the bubble position", t);
            }
            String value = saved;
            if (mMainHandler == null) return;
            mMainHandler.post(() -> {
                if (!mIsDestroyed) callback.accept(value);
            });
        });
    }

    private void saveBubblePosition() {
        // Every save funnels through here, including ones that land while
        // the keyboard displaces the bubble (destroy, settle, shrink):
        // persist the resting Y (mPreImeY while displaced), never the
        // keyboard-avoidance Y currently painted in mBubbleY.
        mPendingBubblePosition.set(OverlayBubblePosition.format(
                mBubbleX, OverlayBubblePosition.restingY(mBubbleY, mPreImeY)));
        if (mPositionWriter != null && !mPositionWriter.isShutdown()) {
            mPositionWriter.execute(mWriteBubblePosition);
        }
    }

    int[] systemBarInsets() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mWindowManager != null) {
            try {
                WindowInsets insets = mWindowManager.getCurrentWindowMetrics().getWindowInsets();
                Insets bars = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                return new int[]{bars.top, bars.bottom};
            } catch (Throwable t) {
                Log.w(TAG, "WindowMetrics insets unavailable; falling back", t);
            }
        }
        try {
            View anchor = mOverlayView != null ? mOverlayView : mDismiss.view();
            if (anchor != null) {
                WindowInsets insets = anchor.getRootWindowInsets();
                if (insets != null) {
                    return new int[]{
                            insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetBottom()};
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Root window insets unavailable", t);
        }
        return new int[]{0, 0};
    }

    int getRealScreenWidth() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return mWindowManager.getCurrentWindowMetrics().getBounds().width();
            }
            Point size = new Point();
            mWindowManager.getDefaultDisplay().getRealSize(size);
            return size.x;
        } catch (Throwable t) {
            return getResources().getDisplayMetrics().widthPixels;
        }
    }

    private void armHoldToTalk() {
        if (mIsDestroyed || mSession.isRecording() || mSession.isResultPending() || mMainHandler == null) return;

        if (isTouchExplorationEnabled()) return;
        mHoldArmed = true;
        mMainHandler.removeCallbacks(mHoldStartRunnable);
        mMainHandler.postDelayed(mHoldStartRunnable, HOLD_TO_TALK_DELAY_MS);
    }

    private void cancelHoldToTalk() {
        mHoldArmed = false;
        if (mMainHandler != null) mMainHandler.removeCallbacks(mHoldStartRunnable);
    }

    private void beginHoldRecording() {
        if (!mHoldArmed || mIsDestroyed || mSession.isRecording() || mSession.isResultPending()) {
            mHoldArmed = false;
            return;
        }
        mHoldArmed = false;
        mSession.beginHold();

        startRecordingSession();
    }

    private void finishHoldRecording() {
        if (!mSession.finishHold()) return;
        if (mSession.isRecording()) stopRecordingSession();
    }

    private void scheduleSessionLimit() {
        if (mMainHandler == null) return;
        cancelSessionLimit();
        mMainHandler.postDelayed(mSessionWarningRunnable,
                DictationSessionLimit.WARNING_AT_MS);
        mMainHandler.postDelayed(mSessionStopRunnable,
                DictationSessionLimit.LIMIT_MS);
    }

    private void cancelSessionLimit() {
        if (mMainHandler == null) return;
        mMainHandler.removeCallbacks(mSessionWarningRunnable);
        mMainHandler.removeCallbacks(mSessionStopRunnable);
        mMainHandler.removeCallbacks(mSessionWarningClearRunnable);
    }

    private void showSessionLimitWarning() {
        if (mIsDestroyed || !mSession.isRecording()) return;
        if (mStatusText != null) mStatusText.setText(R.string.floating_session_limit_warning);
        if (mMainHandler != null) {
            mMainHandler.removeCallbacks(mSessionWarningClearRunnable);
            mMainHandler.postDelayed(mSessionWarningClearRunnable,
                    SESSION_WARNING_DISPLAY_MS);
        }
    }

    private void clearSessionLimitWarning() {
        if (mIsDestroyed || !mSession.isRecording() || mStatusText == null) return;
        mStatusText.setText(R.string.ime_listening);
    }

    private void stopAtSessionLimit() {
        if (mIsDestroyed || !mSession.isRecording()) return;
        stopRecordingSession();
    }

    private void tickBubble() {
        tickBubble(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    void tickBubble(int feedbackConstant) {
        if (mBubbleRoot == null) return;
        try {
            mBubbleRoot.performHapticFeedback(feedbackConstant);
        } catch (Throwable ignored) {}
    }

    private void startRecordingSession() {
        // Engaging with the bubble ends the first-use tutorial: the
        // gestures are being used, so the explanation has done its job.
        dismissTutorial();
        if (mSession.isResultPending()) {
            if (mPanelRoot == null || mPanelRoot.getVisibility() != View.VISIBLE) expandPanel();
            return;
        }
        cancelInactivityTimer();
        cancelDeliveryConfirmation();
        SettingsManager sm = new SettingsManager(this);
        if (!AudioDeviceManager.acquireMicrophone(this, sm.getMicMode())) {
            mSession.endHold();
            leaveRestingState(false);
            if (mStatusText != null) mStatusText.setText(getString(R.string.mic_bluetooth_unavailable));
            return;
        }
        leaveRestingState(false);
        mSession.start();

        tickBubble();
        mLastRawTranscript = null;
        mLastPartial = null;
        mTranscribedResult = null;

        mSessionDictationContext =
                FloatingDictationAccessibilityService.captureActiveContextSnapshot();
        try {
            setEphemeralContext(mSessionDictationContext.toEphemeralContextText());
        } catch (Throwable ignored) { }
        mInsertButton.setVisibility(View.GONE);

        resetBodyToRecordRow();
        if (mProgress != null) mProgress.setVisibility(View.GONE);
        if (mHintText != null) mHintText.setText(R.string.ime_tap_to_stop);
        mStatusText.setText(getString(R.string.ime_listening));
        mCancelButton.setVisibility(View.VISIBLE);
        startPulseAnimation();
        startRecording(new File(getFilesDir(), MarkerStore.AUTO_STOP).exists(), mSession.sessionId());
        scheduleSessionLimit();
        applyOverlayIconTints();
        clampPillToScreen();
    }

    private void stopRecordingSession() {
        cancelInactivityTimer();
        cancelSessionLimit();
        mSession.stop();

        tickBubble();
        leaveRestingState(false);
        mStatusText.setText(getString(R.string.floating_status_transcribing));

        updateStopButtonVisibility();
        if (mProgress != null) mProgress.setVisibility(View.VISIBLE);
        if (mHintText != null) mHintText.setText(idleHintRes());
        applyOverlayIconTints();
        stopPulseAnimation();
        AudioDeviceManager.releaseMicrophone(this);
        stopRecording();
        // The result is in flight: processing stays on the capsule in both
        // modes (OverlayBubbleMode.opensCardOnProcessing is false) — the
        // dimmed waveform plus the spinner in the right circle, with [X]
        // cancelling the pending result, like the Wispr Flow capsule. The
        // card opens later, on the final text, only if it needs review
        // (deliverFinalText). In expanded mode the card is already open.
        if (OverlayBubbleMode.opensCardOnProcessing(mBubbleMode) && !isPanelVisible()) {
            expandPanel();
        }
    }

    private void cancelCurrentTranscription() {
        mSession.invalidate();
        cancelSessionLimit();
        resetTranscriptionState();
        mTranscribedResult = null;
        try { cancelRecording(); } catch (Throwable ignored) { }
        AudioDeviceManager.releaseMicrophone(this);
        PostProcessor.cancelAllFor(this);
        stopPulseAnimation();
        applyOverlayIconTints();
        mInsertButton.setVisibility(View.GONE);
        resetIdleChrome(getString(R.string.floating_status_ready));
    }

    /** Returns the card chrome to its idle state after a session ends or fails. */
    private void resetTranscriptionState() {
        mSession.reset();
        mLastRawTranscript = null;
        mLastPartial = null;
        mSessionDictationContext = DictationContext.EMPTY;
    }

    private void resetIdleChrome(CharSequence status) {
        if (mCancelButton != null) mCancelButton.setVisibility(View.GONE);
        if (mProgress != null) mProgress.setVisibility(View.GONE);
        if (mHintText != null) mHintText.setText(idleHintRes());
        if (mStatusText != null) mStatusText.setText(status);
        resetBodyToRecordRow();
        scheduleInactivityTimer();
        mScope.apply();
    }

    private void startPulseAnimation() {
        stopPulseAnimation();

        if (!motionAllowed()) return;
        mPulseAnimator = ValueAnimator.ofFloat(1f, 1.08f);
        mPulseAnimator.setDuration(600);
        mPulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        mPulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        mPulseAnimator.addUpdateListener(a -> {
            float s = (float) a.getAnimatedValue();
            if (mRecordCircle != null) {
                mRecordCircle.setScaleX(s);
                mRecordCircle.setScaleY(s);
            }
        });
        mPulseAnimator.start();
    }

    private void stopPulseAnimation() {
        mPulseAnimator = cancelAnimator(mPulseAnimator);
        if (mRecordCircle != null) {
            mRecordCircle.setScaleX(1f);
            mRecordCircle.setScaleY(1f);
        }
    }

    private void hideForNow() {
        if (mIsDestroyed) return;
        mSnooze.snooze(System.currentTimeMillis());
        mScope.clearHold();

        if (mSession.isRecording() || mSession.isResultPending()) cancelCurrentTranscription();
        if (isPanelVisible()) collapsePanel();
        mScope.apply();

        refreshNotification();
    }

    private void leaveSnooze() {
        if (!mSnooze.leave()) return;
        refreshNotification();

        mScope.apply();
        // The returning pill re-derives its surface like every other
        // return path: hidden while idle, it comes back as the resting
        // square, never as the capsule row it may have been left in.
        updatePillGlyph();
    }

    private void scheduleSnoozeReturn(long delayMs) {
        if (mMainHandler == null) return;
        mMainHandler.removeCallbacks(mSnoozeReturnRunnable);
        mMainHandler.postDelayed(mSnoozeReturnRunnable, delayMs);
    }

    /** The card body holds only the record row since the transcript text
     * rendering was removed (2026-12-11): resetting the body means the
     * record row is back and the header stop is re-derived. */
    private void resetBodyToRecordRow() {
        if (mRecordRow != null) mRecordRow.setVisibility(View.VISIBLE);
        updateStopButtonVisibility();
    }

    /** Hides the body (the record row) while a delivery confirmation owns
     * the card; the header stop is re-derived for the hidden body. */
    private void hideBodyContent() {
        if (mRecordRow != null) mRecordRow.setVisibility(View.GONE);
        updateStopButtonVisibility();
    }

    /** The header stop is visible exactly while a session is recording.
     * Until 2026-12-11 it was gated on the body showing the live
     * transcript (the first partial hid the record row, the body's other
     * stop); with no transcript rendering, the record row stays on screen
     * for the whole session and the header stop simply mirrors the
     * recording state, so a stop surface is always visible in the open
     * card while dictating. */
    private void updateStopButtonVisibility() {
        if (mStopButton == null) return;
        mStopButton.setVisibility(mSession.isRecording() ? View.VISIBLE : View.GONE);
    }

    private void keepPanelAboveBottom() {
        if (mIsDestroyed || mParams == null || mPanelRoot == null
                || mWindowManager == null || mOverlayView == null) return;
        if (mPanelRoot.getVisibility() != View.VISIBLE) return;
        int panelHeight = mPanelRoot.getHeight();
        if (panelHeight <= 0) return;
        float density = getResources().getDisplayMetrics().density;
        int margin = (int) (16 * density);
        int[] bars = systemBarInsets();
        int bottomLimit = getRealScreenHeight() - bars[1] - mLastImeHeight - margin;
        int maxTop = Math.max(bars[0] + margin, bottomLimit - panelHeight);
        if (mParams.y <= maxTop) return;
        mParams.y = maxTop;
        updateWindowLayout();
    }

    private void updateWindowLayout() {
        if (mWindowManager == null || mOverlayView == null || mParams == null) return;
        try {
            mWindowManager.updateViewLayout(mOverlayView, mParams);
        } catch (Throwable t) {
            Log.w(TAG, "updateViewLayout failed", t);
        }
    }

    /**
     * Reloads the snippet cache on the shared marker-I/O lane when the
     * {@code snippets} file changed since the last load (a {@code stat}
     * per call, never a read on the UI thread). The dictation being
     * delivered right now still expands against the previous cache; an
     * edit made in the Snippets screen is picked up by the next dictation
     * at the latest — in practice the reload lands long before that.
     */
    private void refreshSnippetsAsync() {
        MarkerIo.executor().execute(() -> {
            File file = new File(getFilesDir(), MarkerStore.SNIPPETS);
            if (file.lastModified() == mSnippetsLoadedMtime) return;
            List<SnippetStore.Snippet> loaded = SnippetStore.load(getFilesDir());
            mSnippets = loaded;
            mSnippetsLoadedMtime = file.lastModified();
        });
    }

    private void deliverFinalText(String text) {
        // The final dictionary stage runs first, here, on the finished
        // text: every delivery path converges on this method (raw
        // transcript, post-processing success, post-processing error and
        // the cancel-retry of the raw transcript), so the dictionary is
        // the last word on every one of them, after any refinement.
        text = FinalDictionaryStage.apply(text);
        // Snippets expand exactly once, here, on the finished text:
        // expanding after the dictionary stage and any post-processing
        // keeps the saved text verbatim — neither a model nor the
        // corrector ever rewrites an expansion. insertPendingResult /
        // retryPillPaste re-deliver the stored mTranscribedResult
        // directly and never re-enter this method, so nothing can
        // expand twice.
        refreshSnippetsAsync();
        text = SnippetExpander.expand(text, mSnippets);
        // Wispr-style home (feat/wispr-home): the hook that feeds the
        // on-device dictation history from this surface, recording the
        // final (expanded) text. Runs on a background thread inside
        // DictationHistory.record, so this callback stays O(1).
        // The raw side of the entry is mLastRawTranscript: the transcript
        // exactly as onTextTranscribed received it from the engine —
        // before post-processing, the dictionary stage and the snippet
        // expansion above — and every path into this method (raw, refined,
        // error fallback, cancel-retry) belongs to that same transcript.
        DictationHistory.record(getApplicationContext(), text,
                DictationHistory.SURFACE_BUBBLE, DictationHistory.UNKNOWN_DURATION_MS,
                mLastRawTranscript);
        resetTranscriptionState();
        mTranscribedResult = text;
        if (mProgress != null) mProgress.setVisibility(View.GONE);
        if (mHintText != null) mHintText.setText(idleHintRes());
        if (mCancelButton != null) mCancelButton.setVisibility(View.GONE);

        OverlayDelivery.Kind delivery =
                FloatingDictationAccessibilityService.deliverText(this, text);
        if (delivery == OverlayDelivery.Kind.COPIED) {
            // The dictation landed on the clipboard because there was no
            // usable text field: it also lands in Notes, so the text
            // survives the next clipboard overwrite. The clipboard flow
            // itself (status, paste badge, pill) is untouched — this is
            // the same kind of side hook as the history record above, and
            // NotesStore.record does its I/O on its own thread.
            NotesStore.record(getApplicationContext(), text);
        }
        boolean cardVisible = isPanelVisible();
        if (!cardVisible && OverlayBubbleMode.opensCardOnFinalText(delivery)) {
            // Capsule-first: processing stayed on the pill, and the only
            // final text that still opens the card is one that landed
            // nowhere (FAILED) — an error that needs the card's
            // explanation and its Insert action, which the fall-through
            // below shows. A transcript that landed in the field confirms
            // on the pill, and one that was copied to the clipboard takes
            // the PILL_PASTE path below instead: no card, the pill back
            // to standby with its paste badge, like Wispr Flow.
            expandPanel();
            cardVisible = true;
        }
        OverlayDelivery.Action action = OverlayDelivery.afterAttempt(delivery, cardVisible);
        if (action == OverlayDelivery.Action.CONFIRM) {
            mTranscribedResult = null;
            mInsertButton.setVisibility(View.GONE);
            if (cardVisible) {
                showDeliveryConfirmation(R.string.floating_status_inserted);
            } else {
                // The pill confirms on the resting square, not on the
                // capsule row the session just left: derive the idle
                // surface first (updatePillGlyph repaints it), then swap
                // the check onto it.
                updatePillGlyph();
                showPillDeliveryConfirmation();
            }

            scheduleInactivityTimer();
            mScope.apply();
            return;
        }

        if (action == OverlayDelivery.Action.PILL_PASTE) {
            updatePillGlyph();
            scheduleInactivityTimer();
            mScope.apply();
            if (mBubbleRoot != null) {
                mBubbleRoot.announceForAccessibility(
                        getString(R.string.floating_bubble_paste));
            }
            return;
        }

        mStatusText.setText(deliveryStatusRes(OverlayDelivery.statusFor(delivery)));

        // The card shows no transcript text (2026-12-11); the result waits
        // in mTranscribedResult behind the Insert action. TalkBack still
        // hears the delivered text once, announced from the status line.
        if (mStatusText != null) mStatusText.announceForAccessibility(text);
        mInsertButton.setVisibility(View.VISIBLE);
        scheduleInactivityTimer();
        mScope.apply();

        updatePillGlyph();
    }

    private int deliveryStatusRes(OverlayDelivery.Status status) {
        if (status == OverlayDelivery.Status.INSERTED) return R.string.floating_status_inserted;
        if (status == OverlayDelivery.Status.COPIED) return R.string.floating_status_copied;
        return R.string.floating_status_ready;
    }

    private void showDeliveryConfirmation(@StringRes int statusRes) {
        cancelDeliveryConfirmation();

        if (mPanelRoot == null || mPanelRoot.getVisibility() != View.VISIBLE) return;
        hideBodyContent();
        mStatusText.setText(statusRes);
        if (mMainHandler != null) mMainHandler.postDelayed(mDeliveryConfirmRunnable, DELIVERY_CONFIRM_HOLD_MS);
    }

    private void showPillDeliveryConfirmation() {
        if (mIsDestroyed || mBubbleIcon == null) return;
        final int generation = ++mPillConfirmGeneration;
        mPillConfirmShowing = true;

        if (mBubbleProgress != null) mBubbleProgress.setVisibility(View.GONE);
        mBubbleIcon.setVisibility(View.VISIBLE);
        mBubbleIcon.setImageResource(R.drawable.ic_check_circle);
        ImageViewCompat.setImageTintList(mBubbleIcon, ColorStateList.valueOf(
                MaterialColors.getColor(mBubbleIcon,
                        com.google.android.material.R.attr.colorOnSurfaceInverse)));
        if (mBubbleRoot != null) {
            tickBubble(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? HapticFeedbackConstants.CONFIRM
                    : HapticFeedbackConstants.KEYBOARD_TAP);
            mBubbleRoot.announceForAccessibility(
                    getString(R.string.floating_status_inserted));
        }
        if (mMainHandler == null) return;
        if (mPillConfirmResetRunnable != null) mMainHandler.removeCallbacks(mPillConfirmResetRunnable);
        mPillConfirmResetRunnable = () -> {
            if (mIsDestroyed || generation != mPillConfirmGeneration) return;
            mPillConfirmResetRunnable = null;
            mPillConfirmShowing = false;

            applyOverlayIconTints();
        };
        mMainHandler.postDelayed(mPillConfirmResetRunnable, PILL_CONFIRM_HOLD_MS);
    }

    private void fadeOutDeliveryConfirmation() {
        if (mIsDestroyed || mOverlayView == null) return;

        if (mSession.isRecording()) return;

        if (isTouchExplorationEnabled()) {
            collapsePanel();
            return;
        }
        mOverlayView.animate()
                .alpha(0f)
                .setDuration(DELIVERY_CONFIRM_FADE_MS)
                .withEndAction(() -> {
                    if (mIsDestroyed || mOverlayView == null) return;
                    collapsePanel();
                    mOverlayView.animate().alpha(1f).setDuration(120).start();
                })
                .start();
    }

    private void cancelDeliveryConfirmation() {
        if (mMainHandler != null) mMainHandler.removeCallbacks(mDeliveryConfirmRunnable);

        if (mPillConfirmShowing) {
            mPillConfirmShowing = false;
            updatePillGlyph();
        }
    }

    private void insertPendingResult() {
        String text = mTranscribedResult;
        if (text == null || text.trim().isEmpty()) return;
        OverlayDelivery.Kind delivery =
                FloatingDictationAccessibilityService.deliverText(this, text);
        if (delivery != OverlayDelivery.Kind.FAILED) {
            mTranscribedResult = null;
            if (mInsertButton != null) mInsertButton.setVisibility(View.GONE);

            showDeliveryConfirmation(deliveryStatusRes(OverlayDelivery.statusFor(delivery)));
            return;
        }
        if (!copyTranscriptToClipboard(text)) {
            mTranscribedResult = text;
            if (mInsertButton != null) mInsertButton.setVisibility(View.VISIBLE);
            return;
        }
        collapsePanel();
    }

    private void retryPillPaste() {
        String text = mTranscribedResult;
        if (text == null || text.trim().isEmpty()) return;
        OverlayDelivery.Kind delivery =
                FloatingDictationAccessibilityService.deliverText(this, text);
        if (delivery == OverlayDelivery.Kind.INSERTED) {
            mTranscribedResult = null;
            updatePillGlyph();
            showPillDeliveryConfirmation();
            scheduleInactivityTimer();
            mScope.apply();
            return;
        }
        expandPanel();
        mStatusText.setText(deliveryStatusRes(OverlayDelivery.statusFor(delivery)));
        if (mInsertButton != null) mInsertButton.setVisibility(View.VISIBLE);
        updatePillGlyph();
    }

    private boolean copyTranscriptToClipboard(String text) {
        if (text == null || text.trim().isEmpty()) return false;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null) return false;
            cm.setPrimaryClip(ClipData.newPlainText(
                    getString(R.string.floating_service_name), text));
            UiNotify.shortToast(this, R.string.a11y_copied_to_clipboard);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Could not copy the transcript", t);
            return false;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_REFRESH_SCOPE.equals(intent.getAction())) {
            leaveSnooze();
            mScope.apply();
            anchorToCaret();
            returnToSavedSpot();
            return START_STICKY;
        }
        if (intent != null && ACTION_SHOW.equals(intent.getAction())) {
            leaveSnooze();
            mScope.show(true);
            anchorToCaret();
            returnToSavedSpot();
            return START_STICKY;
        }
        if (intent != null && ACTION_START.equals(intent.getAction())) {
            leaveSnooze();
            mScope.apply();
            anchorToCaret();
            returnToSavedSpot();
            return START_STICKY;
        }
        checkReapplyTheme();
        return START_STICKY;
    }

    private void checkReapplyTheme() {
        if (mIsDestroyed || mOverlayView == null) return;
        Context night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this));
        boolean currentNight = ThemePrefs.isNight(night);
        if (currentNight != mViewIsNight) reapplyTheme();
    }

    private void attachWindowInsetsListener() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mOverlayView != null) {
            mOverlayView.setOnApplyWindowInsetsListener((v, insets) -> {
                int imeHeight = insets.isVisible(WindowInsets.Type.ime())
                        ? insets.getInsets(WindowInsets.Type.ime()).bottom : 0;
                handleImeVisibility(imeHeight);
                return insets;
            });
            startImePoller();
        }
    }

    private void applyOverlayIconTints() {
        boolean isBt = AudioDeviceManager.shouldShowHeadsetIcon(this);
        int iconRes = OverlayTheming.bubbleIconRes(isBt);

        if (mBubbleWaveform != null) {
            mBubbleWaveform.setBarColor(MaterialColors.getColor(mBubbleWaveform,
                    com.google.android.material.R.attr.colorOnSurfaceInverse));
        }
        if (mPillCancel != null) {
            // The [X] sits on a tonal circle now, so its icon is
            // on-surface-variant, not the inverse colour of the old pill.
            ImageViewCompat.setImageTintList(mPillCancel, ColorStateList.valueOf(
                    MaterialColors.getColor(mPillCancel,
                            com.google.android.material.R.attr.colorOnSurfaceVariant)));
        }
        if (mPillConfirm != null) {
            ImageViewCompat.setImageTintList(mPillConfirm, ColorStateList.valueOf(
                    MaterialColors.getColor(mPillConfirm,
                            com.google.android.material.R.attr.colorOnPrimary)));
        }
        int waveAttr = OverlayTheming.waveColorAttr(mSession.isRecording());
        if (mPanelWaveform != null) mPanelWaveform.setBarColor(MaterialColors.getColor(mPanelWaveform, waveAttr));
        if (mStatusDot != null) {
            mStatusDot.setBackgroundTintList(ColorStateList.valueOf(
                    MaterialColors.getColor(mStatusDot, waveAttr)));
        }
        if (mCloseButton != null) {
            ImageViewCompat.setImageTintList(mCloseButton, ColorStateList.valueOf(
                    MaterialColors.getColor(mCloseButton,
                            com.google.android.material.R.attr.colorOnSurfaceVariant)));
        }
        if (mRecordCircle != null) {
            int circleAttr = OverlayTheming.recordCircleAttr(mSession.isRecording());
            mRecordCircle.setBackgroundTintList(ColorStateList.valueOf(
                    MaterialColors.getColor(mRecordCircle, circleAttr)));
        }
        if (mMicIcon != null) {
            mMicIcon.setImageResource(iconRes);
            int iconAttr = OverlayTheming.micIconAttr(mSession.isRecording());
            ImageViewCompat.setImageTintList(mMicIcon, ColorStateList.valueOf(
                    MaterialColors.getColor(mMicIcon, iconAttr)));
        }

        updatePillGlyph();
    }

    private boolean motionAllowed() {
        return !isTouchExplorationEnabled() && ValueAnimator.areAnimatorsEnabled();
    }

    /** Shows or hides one of the two end circles of the three-piece capsule,
     * with the 160 ms scale-in the single-piece capsule already had. The
     * view is the circle wrapper (background + elevation), not the icon
     * inside it, so the whole piece appears and disappears together. */
    private void revealPillAction(View action, boolean show) {
        if (action == null) return;
        boolean visible = action.getVisibility() == View.VISIBLE;
        if (show == visible) return;
        if (!show) {
            action.animate().cancel();
            action.setVisibility(View.GONE);
            action.setAlpha(1f);
            action.setScaleX(1f);
            action.setScaleY(1f);
            return;
        }
        action.setVisibility(View.VISIBLE);
        if (!motionAllowed()) {
            action.setAlpha(1f);
            action.setScaleX(1f);
            action.setScaleY(1f);
            return;
        }
        action.setAlpha(0f);
        action.setScaleX(0.6f);
        action.setScaleY(0.6f);
        action.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(160)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private void revealBubbleWaveform(boolean show) {
        if (mBubbleWaveform == null) return;
        if (!show) {
            mBubbleWaveform.animate().cancel();
            mBubbleWaveform.setVisibility(View.GONE);
            mBubbleWaveform.setAlpha(1f);
            mBubbleWaveform.setScaleY(1f);
            return;
        }
        if (mBubbleWaveform.getVisibility() == View.VISIBLE
                && mBubbleWaveform.getAlpha() > 0.99f) {
            return;
        }
        mBubbleWaveform.setVisibility(View.VISIBLE);
        if (!motionAllowed()) {
            mBubbleWaveform.setAlpha(1f);
            mBubbleWaveform.setScaleY(1f);
            return;
        }
        mBubbleWaveform.setAlpha(0f);
        mBubbleWaveform.setScaleY(0.6f);
        mBubbleWaveform.animate()
                .alpha(1f)
                .scaleY(1f)
                .setDuration(180)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    void updatePillGlyph() {
        if (mIsDestroyed || mBubbleIcon == null) return;

        if (mPillConfirmShowing) return;
        boolean cardOpen = mPanelRoot != null
                && mPanelRoot.getVisibility() == View.VISIBLE;
        boolean transcriptWaiting = !cardOpen && mTranscribedResult != null;
        boolean accessibilityMissing = !FloatingDictationAccessibilityService.isEnabled();
        // The idle pill is a brand surface, not a state surface: the Aura
        // mark owns it, and the states that used to replace the glyph are
        // corner badges instead — the error dot for a missing
        // accessibility service (OverlayPillPolicy.showsRestingBadge) and
        // the paste badge for a transcript waiting on the clipboard
        // (showsRestingPasteBadge), the standby-plus-copy look of the
        // Wispr Flow bubble. Idleness (OverlayPillPolicy.restingSurface),
        // not the docked mIsResting flag, picks the surface and the
        // glyph: the flag only arrives with the inactivity timer, and
        // while it was missing the idle pill wore the active capsule
        // row — the old bubble — and flipped between the two looks.
        // Active states keep the 1.0.7 precedence BUSY > MIC > PASTE >
        // WARNING untouched.
        boolean restSurface = OverlayPillPolicy.restingSurface(
                mSession.isRecording(), mSession.isResultPending(), cardOpen);
        if (restSurface != mSurfaceResting && !cardOpen) {
            // The painted surface disagrees with the state (service start,
            // a session just ended, a theme re-inflation, a snooze/scope
            // return): repaint through the single painters and push the
            // window layout. The sync re-enters this method, which then
            // finds the surface already matching and does not repaint.
            // Before the view is attached (setup, theme re-inflation) the
            // paint alone is enough: the window params are already
            // WRAP_CONTENT and the layout lands when the view is added.
            if (restSurface) paintRestingSurface();
            else paintCapsuleSurface();
            if (mOverlayView != null && mOverlayView.isAttachedToWindow()) {
                syncBubbleWindowWrap();
            }
        }
        OverlayPillPolicy.Glyph glyph = restSurface
                ? OverlayPillPolicy.restingGlyph()
                : OverlayPillPolicy.glyph(
                        mSession.isRecording(),
                        mSession.isResultPending(),
                        transcriptWaiting,
                        accessibilityMissing);
        boolean restingBadge = restSurface && OverlayPillPolicy.showsRestingBadge(
                accessibilityMissing);
        if (mRestingBadge != null) {
            mRestingBadge.setVisibility(restingBadge ? View.VISIBLE : View.GONE);
        }
        boolean pasteBadge = restSurface && OverlayPillPolicy.showsRestingPasteBadge(
                transcriptWaiting);
        if (mPasteBadge != null) {
            mPasteBadge.setVisibility(pasteBadge ? View.VISIBLE : View.GONE);
        }
        boolean busy = glyph == OverlayPillPolicy.Glyph.BUSY;
        // The waveform stays visible while processing, dimmed next to the
        // spinner (Wispr photo _8): the pill keeps its width and the faded
        // wave says "working" instead of the pill going quiet mid-session.
        // The spinner itself lives in the right circle now and is owned by
        // updatePillActions, not by this glyph switch.
        boolean wave = busy || glyph == OverlayPillPolicy.Glyph.MIC;
        mBubbleIcon.setVisibility(busy || wave ? View.GONE : View.VISIBLE);
        revealBubbleWaveform(wave);
        if (mBubbleWaveform != null) {
            // Cancel the reveal fade-in first: otherwise it keeps animating
            // the alpha back to 1f after this line sets the dimmed value.
            if (busy) mBubbleWaveform.animate().cancel();
            mBubbleWaveform.setAlpha(busy ? BUBBLE_WAVEFORM_PROCESSING_ALPHA : 1f);
        }
        if (!busy) {
            int iconRes;
            int tintAttr;
            switch (glyph) {
                case PASTE:
                    iconRes = R.drawable.ic_content_paste;
                    tintAttr = com.google.android.material.R.attr.colorOnSurfaceInverse;
                    break;
                case WARNING:
                    iconRes = R.drawable.ic_error;
                    tintAttr = androidx.appcompat.R.attr.colorError;
                    break;
                case MARK:
                    iconRes = R.drawable.ic_aura_mark;
                    tintAttr = com.google.android.material.R.attr.colorOnSurfaceInverse;
                    break;
                case MIC:
                default:
                    iconRes = AudioDeviceManager.shouldShowHeadsetIcon(this)
                            ? R.drawable.ic_headset : R.drawable.ic_mic;
                    tintAttr = com.google.android.material.R.attr.colorOnSurfaceInverse;
                    break;
            }
            mBubbleIcon.setImageResource(iconRes);
            ImageViewCompat.setImageTintList(mBubbleIcon, ColorStateList.valueOf(
                    MaterialColors.getColor(mBubbleIcon, tintAttr)));
        }
        updatePillActions();
        updatePillDescription(glyph, restSurface
                ? OverlayPillPolicy.restingAnnouncement(transcriptWaiting, accessibilityMissing)
                : null);
    }

    /** Drives the two end circles of the three-piece capsule from session
     * state (OverlayPillPolicy): the [X] circle while recording or while a
     * result is in flight, and the right circle as the [✓] while recording
     * or as the processing spinner in the same spot while the result is in
     * flight (Wispr photo _8). The gaps appear and disappear with their
     * circle, so the centre pill never sits against a hidden piece. The row
     * itself keeps no padding: the gaps are the only spacing. */
    private void updatePillActions() {
        boolean cancel = OverlayPillPolicy.showsCancel(
                mSession.isRecording(), mSession.isResultPending());
        OverlayPillPolicy.RightCircle right = OverlayPillPolicy.rightCircle(
                mSession.isRecording(), mSession.isResultPending());
        boolean rightVisible = right != OverlayPillPolicy.RightCircle.HIDDEN;
        revealPillAction(mPillCancelWrap, cancel);
        revealPillAction(mPillConfirmWrap, rightVisible);
        if (mPillConfirm != null) {
            mPillConfirm.setVisibility(right == OverlayPillPolicy.RightCircle.CONFIRM
                    ? View.VISIBLE : View.GONE);
        }
        if (mBubbleProgress != null) {
            mBubbleProgress.setVisibility(right == OverlayPillPolicy.RightCircle.SPINNER
                    ? View.VISIBLE : View.GONE);
        }
        if (mPillGapStart != null) mPillGapStart.setVisibility(cancel ? View.VISIBLE : View.GONE);
        if (mPillGapEnd != null) {
            mPillGapEnd.setVisibility(rightVisible ? View.VISIBLE : View.GONE);
        }
    }

    /** The capsule grows when the actions appear, so a pill docked at the right edge is pulled back. */
    private void clampPillToScreen() {
        if (mIsDestroyed || mIsResting || mParams == null || isAnchoredToField()) return;
        if (mBubbleRoot == null || mBubbleRoot.getVisibility() != View.VISIBLE) return;
        // A session must never start with the capsule under the
        // keyboard: whatever placement left the pill low (a saved spot
        // painted before the keyboard rose, a settle the avoidance
        // missed), the start lifts it above the keyboard — as a
        // displacement, so the close restore still applies.
        int bubbleHeight = mBubbleRoot.getHeight() > 0
                ? mBubbleRoot.getHeight() : pillWindowHeightPx();
        int targetY = displacedYForKeyboard(mParams.y, bubbleHeight);
        boolean yMoved = targetY != mParams.y;
        if (yMoved) {
            mParams.y = targetY;
            mBubbleY = targetY;
        }
        int maxX = Math.max(0, getRealScreenWidth() - measureBubbleWidth());
        if (mParams.x <= maxX && mParams.x >= 0) {
            if (yMoved) updateWindowLayout();
            return;
        }
        mParams.x = Math.max(0, Math.min(mParams.x, maxX));
        mBubbleX = mParams.x;
        updateWindowLayout();
        saveBubblePosition();
    }

    private void updatePillDescription(OverlayPillPolicy.Glyph glyph,
                                       OverlayPillPolicy.RestingAnnouncement announcement) {
        if (mBubbleRoot == null) return;
        @StringRes int res;
        switch (glyph) {
            case BUSY:
                res = R.string.floating_bubble_processing;
                break;
            case PASTE:
                res = R.string.floating_bubble_paste;
                break;
            case WARNING:
                res = R.string.floating_bubble_no_accessibility;
                break;
            case MARK:
                // The mark is silent about state, but its badges are not:
                // TalkBack announces what they show (OverlayPillPolicy
                // .restingAnnouncement) — a transcript waiting to be
                // pasted first, then the missing accessibility service,
                // exactly as the paste and warning glyphs used to.
                if (announcement == OverlayPillPolicy.RestingAnnouncement.PASTE) {
                    res = R.string.floating_bubble_paste;
                } else if (announcement
                        == OverlayPillPolicy.RestingAnnouncement.NO_ACCESSIBILITY) {
                    res = R.string.floating_bubble_no_accessibility;
                } else {
                    res = R.string.floating_bubble_description;
                }
                break;
            case MIC:
            default:
                res = R.string.floating_bubble_description;
                break;
        }
        mBubbleRoot.setContentDescription(getString(res));
    }

    private void onAccessibilityAvailabilityChanged() {
        if (mIsDestroyed) return;
        updatePillGlyph();
        if (mHintText != null && !mSession.isRecording() && !mSession.isResultPending()
                && mTranscribedResult == null) {
            mHintText.setText(idleHintRes());
        }
        mScope.apply();
    }

    @StringRes
    private int idleHintRes() {
        return FloatingDictationAccessibilityService.isEnabled()
                ? R.string.floating_hint_tap_or_hold
                : R.string.floating_hint_no_accessibility;
    }

    private void reapplyTheme() {
        if (mIsDestroyed || mOverlayView == null || mWindowManager == null) return;

        View oldRoot = mOverlayView;
        float currentAlpha = oldRoot.getAlpha();
        int currentX = mParams.x;
        int currentY = mParams.y;
        boolean wasResting = mIsResting;
        boolean wasScopeHidden = mScope.isHidden();

        cancelInactivityTimer();
        cancelAnimators();

        try {
            if (oldRoot.isAttachedToWindow()) mWindowManager.removeView(oldRoot);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to remove view during reapplyTheme", t);
        }

        mOverlayView = inflateThemedOverlay();
        bindOverlayViews();
        copyChrome(oldRoot, mOverlayView);
        mOverlayView.setAlpha(currentAlpha);
        mParams.x = currentX;
        mParams.y = currentY;
        mIsResting = wasResting;
        if (wasResting) applyRestingAppearance(mIsRestingLeft);

        mScope.setHidden(wasScopeHidden);
        if (wasScopeHidden) mOverlayView.setVisibility(View.GONE);

        setupGestureAndListeners();
        applyOverlayIconTints();
        updateStopButtonVisibility();
        applyWindowBlur(isPanelVisible());

        try {
            mWindowManager.addView(mOverlayView, mParams);
            attachWindowInsetsListener();
        } catch (Throwable t) {
            Log.e(TAG, "Failed to add view during reapplyTheme", t);
        }

        scheduleInactivityTimer();
    }

    private static final int[] CHROME_VIEW_IDS = {
            R.id.floating_panel_root, R.id.floating_status_text, R.id.floating_progress,
            R.id.floating_pp_toggle, R.id.floating_cancel_button, R.id.floating_hint,
            R.id.floating_record_row,
            R.id.floating_record_circle, R.id.floating_insert_button, R.id.floating_action_strip,
            R.id.floating_more_button, R.id.floating_mode_button,
    };

    /** Carries the transient chrome of the overlay across a theme re-inflation. */
    private static void copyChrome(View oldRoot, View newRoot) {
        for (int id : CHROME_VIEW_IDS) {
            View from = oldRoot.findViewById(id);
            View to = newRoot.findViewById(id);
            if (from == null || to == null) continue;
            to.setVisibility(from.getVisibility());
            if (from instanceof TextView && to instanceof TextView) {
                ((TextView) to).setText(((TextView) from).getText());
            }
            if (from instanceof CompoundButton && to instanceof CompoundButton) {
                ((CompoundButton) to).setChecked(((CompoundButton) from).isChecked());
            }
            if (id == R.id.floating_more_button) to.setRotation(from.getRotation());
        }
    }

    private boolean isPanelVisible() {
        return mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE;
    }

    @Override
    public void onDestroy() {
        sIsRunning = false;
        mIsDestroyed = true;

        mSnooze.clear();
        mSession.invalidate();
        mSessionDictationContext = DictationContext.EMPTY;
        FloatingDictationAccessibilityService.setFocusListener(null);
        FloatingDictationAccessibilityService.setCaretMoveListener(null);
        FloatingDictationAccessibilityService.setAvailabilityListener(null);
        if (mMainHandler != null) mMainHandler.removeCallbacks(mImePoller);
        mImePollerRunning = false;
        cancelInactivityTimer();
        cancelAnimators();
        if (mBubbleRoot != null) {
            mBubbleRoot.animate().cancel();
            mBubbleRoot.removeCallbacks(null);
        }
        stopPulseAnimation();
        mMainHandler.removeCallbacksAndMessages(null);

        if (mOverlayView != null && !isAnchoredToField()) saveBubblePosition();
        if (mPositionWriter != null) mPositionWriter.shutdown();
        if (mSession.isActive()) {
            mSession.reset();
            try { cancelRecording(); } catch (Throwable ignored) { }
            AudioDeviceManager.releaseMicrophone(this);
        }
        try { cleanupNative(); } catch (Throwable ignored) { }
        PostProcessor.cancelAllFor(this);
        if (mDismiss != null) mDismiss.destroy();
        if (mOverlayView != null && mWindowManager != null) {
            try {
                if (mOverlayView.isAttachedToWindow()) mWindowManager.removeView(mOverlayView);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to remove overlay view on destroy", t);
            }
        }
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (mIsDestroyed || mOverlayView == null || mParams == null) return;
        final int oldScreenWidth = mLastScreenWidth > 0 ? mLastScreenWidth : getRealScreenWidth();
        mMainHandler.post(() -> {
            if (mIsDestroyed || mOverlayView == null || mParams == null) return;
            checkReapplyTheme();
            int newScreenWidth = getRealScreenWidth();
            mLastScreenWidth = newScreenWidth;
            if (isPanelVisible()) {
                resizeWindow(true);
            } else {
                leaveRestingState(false);
                if (oldScreenWidth > 0 && oldScreenWidth != newScreenWidth) {
                    mParams.x = (int) ((long) mParams.x * newScreenWidth / oldScreenWidth);
                }
                snapToNearestEdge(null);
            }
        });
    }

    static int calculateNearestEdgeX(int currentX, int bubbleWidth, int screenWidth) {
        return OverlayWindowGeometry.calculateNearestEdgeX(currentX, bubbleWidth, screenWidth);
    }

    static int clampY(int y, int bubbleHeight, int screenHeight, int statusBarHeight) {
        return OverlayWindowGeometry.clampY(y, bubbleHeight, screenHeight, statusBarHeight);
    }

    static int calculateRestingX(boolean isLeft, int screenWidth, int restingWidth) {
        return OverlayWindowGeometry.calculateRestingX(isLeft, screenWidth, restingWidth);
    }

    static int calculateImeAvoidanceY(int currentY, int bubbleHeight, int screenHeight,
                                      int statusBarHeight, int imeHeight, int margin) {
        return OverlayWindowGeometry.calculateImeAvoidanceY(
                currentY, bubbleHeight, screenHeight, statusBarHeight, imeHeight, margin);
    }

    /** The breathing room every keyboard-aware placement keeps between
     * the bubble's bottom edge and the keyboard's top edge — the same
     * 16 dp the IME avoidance lift and the card use. */
    private int imeMarginPx() {
        return (int) (16 * getResources().getDisplayMetrics().density);
    }

    /** The best keyboard height known right now: the last height the
     * insets listener reported, or the live WindowManager metrics
     * (API 30+), whichever is taller. Querying the metrics heals a
     * stale {@link #mLastImeHeight} on discrete placements (a focus
     * loss can report the keyboard gone while it is still up). Zero
     * when no keyboard signal exists at all (API 26–29 without
     * accessibility): placements then behave exactly as before. */
    private int knownImeHeight() {
        return Math.max(mLastImeHeight, currentImeHeight());
    }

    private int clampYForKeyboard(int y, int bubbleHeight, int imeHeight) {
        return OverlayWindowGeometry.clampYAboveKeyboard(y, bubbleHeight,
                getRealScreenHeight(), systemBarInsets()[0], imeHeight, imeMarginPx());
    }

    /** The Y a placement may paint while the keyboard is up: the target
     * clamped above the keyboard. When the clamp bites, the
     * undisplaced target is remembered in {@link #mPreImeY} so closing
     * the keyboard slides the bubble back to it through the usual
     * restore — a keyboard displacement never rewrites the user's
     * saved spot, and the bubble returns to it without a jump cut. */
    private int displacedYForKeyboard(int targetY, int bubbleHeight) {
        int imeHeight = knownImeHeight();
        if (imeHeight <= 0) return targetY;
        int clamped = clampYForKeyboard(targetY, bubbleHeight, imeHeight);
        if (clamped != targetY && mPreImeY < 0) mPreImeY = targetY;
        return clamped;
    }

    private void applyRestingAppearance(boolean isLeft) {
        mIsResting = true;
        mIsRestingLeft = isLeft;
        paintRestingSurface();
        syncBubbleWindowWrap();
    }

    private void applyPillAppearance() {
        mIsResting = false;
        paintCapsuleSurface();
        syncBubbleWindowWrap();
    }

    /** Paints only the resting square's visuals (surface, size, padding,
     * icon size, root size) and records it in {@link #mSurfaceResting}.
     * The single painter of the resting look: {@link
     * #applyRestingAppearance} calls it for the docked rest, and {@link
     * #updatePillGlyph()} calls it the moment the pill goes idle on any
     * other path, so background, glyph and size always change together
     * and the idle pill is the same bubble everywhere. */
    private void paintRestingSurface() {
        float density = getResources().getDisplayMetrics().density;
        int iconSize = (int) (26 * density);

        // The centre piece becomes a 56x56 dp rounded square (row height
        // and surface swap together) carrying the Aura mark, and its
        // content loses its padding, so resting always reads as the same
        // brand square even when it shows the paste glyph instead.
        setBubbleCenterWidth((int) (RESTING_PILL_WIDTH_DP * density));
        setBubbleContentHeight((int) (RESTING_PILL_HEIGHT_DP * density));
        if (mBubbleCenter != null) {
            mBubbleCenter.setBackgroundResource(R.drawable.bg_resting_pill);
        }
        if (mBubbleCenterContent != null) mBubbleCenterContent.setPadding(0, 0, 0, 0);
        setBubbleIconSize(iconSize);
        // The window is wider and taller than the 56 dp resting square: the
        // shadow margin on both sides keeps the centre piece's elevation
        // shadow visible instead of clipped at the window edge.
        setBubbleRootSize(restingWindowWidthPx(), restingWindowHeightPx());
        mSurfaceResting = true;
    }

    /** Paints only the active capsule row's visuals and records it in
     * {@link #mSurfaceResting}. Counterpart of {@link
     * #paintRestingSurface()}: the row is a session surface, never an
     * idle one. */
    private void paintCapsuleSurface() {
        float density = getResources().getDisplayMetrics().density;
        int pillPadding = (int) (14 * density);
        int normalIconSize = (int) (18 * density);

        if (mBubbleWaveform != null) mBubbleWaveform.setVisibility(View.VISIBLE);
        setBubbleCenterWidth(ViewGroup.LayoutParams.WRAP_CONTENT);
        setBubbleContentHeight((int) (PILL_ROW_HEIGHT_DP * density));
        if (mBubbleCenter != null) {
            mBubbleCenter.setBackgroundResource(R.drawable.bg_dictation_pill);
        }
        if (mBubbleCenterContent != null) {
            mBubbleCenterContent.setPadding(pillPadding, 0, pillPadding, 0);
        }
        if (mBubbleIcon != null) {
            mBubbleIcon.setTranslationX(0f);
            mBubbleIcon.setScaleX(1f);
            mBubbleIcon.setScaleY(1f);
        }
        setBubbleIconSize(normalIconSize);
        // The row defines its own size (48 dp row + 8 dp shadow margin on
        // every side), so the root wraps it instead of forcing a height.
        setBubbleRootSize(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mSurfaceResting = false;
    }

    /** Window width of the resting pill in pixels: the 56 dp pill plus the
     * shadow margin on both sides. Docking uses the window width, not the
     * pill width, so the piece sits 8 dp inside the edge with its shadow
     * fully visible on either side. */
    private int restingWindowWidthPx() {
        float density = getResources().getDisplayMetrics().density;
        return OverlayWindowGeometry.windowWidthForRow(
                (int) (RESTING_PILL_WIDTH_DP * density),
                (int) (PILL_SHADOW_MARGIN_DP * density));
    }

    /** Window height of the resting square in pixels: the 56 dp resting
     * piece plus the shadow margin above and below. */
    private int restingWindowHeightPx() {
        float density = getResources().getDisplayMetrics().density;
        return (int) ((RESTING_PILL_HEIGHT_DP + 2 * PILL_SHADOW_MARGIN_DP) * density);
    }

    /** Window height of the active pill in pixels: the 48 dp row plus the
     * shadow margin above and below. Height fallbacks for the capsule use
     * this, not the resting height: the resting square is taller (56 dp)
     * than the row it replaces. */
    private int pillWindowHeightPx() {
        float density = getResources().getDisplayMetrics().density;
        return (int) ((PILL_ROW_HEIGHT_DP + 2 * PILL_SHADOW_MARGIN_DP) * density);
    }

    private void setBubbleContentHeight(int height) {
        if (mBubbleContent == null) return;
        ViewGroup.LayoutParams contentLp = mBubbleContent.getLayoutParams();
        if (contentLp == null) return;
        contentLp.height = height;
        mBubbleContent.setLayoutParams(contentLp);
    }

    private void setBubbleCenterWidth(int width) {
        if (mBubbleCenter == null) return;
        ViewGroup.LayoutParams centerLp = mBubbleCenter.getLayoutParams();
        if (centerLp == null) return;
        centerLp.width = width;
        mBubbleCenter.setLayoutParams(centerLp);
    }

    private void setBubbleIconSize(int size) {
        if (mBubbleIcon == null) return;
        ViewGroup.LayoutParams iconLp = mBubbleIcon.getLayoutParams();
        if (iconLp == null) return;
        iconLp.width = size;
        iconLp.height = size;
        mBubbleIcon.setLayoutParams(iconLp);
    }

    private void setBubbleRootSize(int width, int height) {
        if (mBubbleRoot == null) return;
        ViewGroup.LayoutParams rootLp = mBubbleRoot.getLayoutParams();
        if (rootLp != null) {
            rootLp.width = width;
            rootLp.height = height;
            mBubbleRoot.setLayoutParams(rootLp);
        }
        mBubbleRoot.setAlpha(1.0f);
    }

    private void syncBubbleWindowWrap() {
        if (mParams != null && mWindowManager != null && mOverlayView != null) {
            mParams.width = WindowManager.LayoutParams.WRAP_CONTENT;
            mParams.height = WindowManager.LayoutParams.WRAP_CONTENT;
            updateWindowLayout();
        }
        updatePillGlyph();
    }

    /** Starts the no-accessibility keyboard poll, once. The poll is
     * the primary keyboard sensor: this window's own insets listener
     * cannot be relied on, because the platform may never dispatch
     * IME insets to a non-focusable overlay at all (device-verified
     * on the Nothing Phone 3a, whose overlay window's fit types
     * exclude the IME: the listener stayed silent through a whole
     * show/hide cycle while the metrics tracked the keyboard
     * exactly). Where the listener does fire it stays as a fast path;
     * the poll's readings agree with it or are dropped as unchanged. */
    private void startImePoller() {
        if (mImePollerRunning || mMainHandler == null) return;
        mImePollerRunning = true;
        mMainHandler.postDelayed(mImePoller, IME_POLL_INTERVAL_MS);
    }

    /** One poll tick. Without accessibility the WindowManager metrics
     * are the keyboard truth, so a change against the cached height
     * goes through the same path the insets listener feeds. With
     * accessibility enabled, focus events are the truth and the poll
     * stays out of the way. */
    private void pollImeHeight() {
        if (FloatingDictationAccessibilityService.isEnabled()) return;
        int imeHeight = currentImeHeight();
        if (imeHeight != mLastImeHeight) handleImeVisibility(imeHeight);
    }

    private void handleImeVisibility(int imeHeight) {
        if (mIsDestroyed || mWindowManager == null || mOverlayView == null || mParams == null) return;
        if (Math.abs(mLastImeHeight - imeHeight) < 15 && (imeHeight == 0 || mLastImeHeight > 0)) return;
        boolean keyboardOpened = mLastImeHeight == 0 && imeHeight > 0;
        boolean keyboardClosed = mLastImeHeight > 0 && imeHeight == 0;
        if (keyboardClosed && !FloatingDictationAccessibilityService.isEnabled()
                && currentImeHeight() > 0) {
            // Without accessibility this window's own insets are the
            // only keyboard sensor, and they can report the IME gone
            // while it is still up: the keyboard belongs to the app
            // underneath, and the platform can redispatch a zero to a
            // non-focusable overlay that is not its input target
            // (observed on One UI). The WindowManager metrics still
            // see the keyboard raised, so the zero is spurious: keep
            // the cached height and ignore the event whole — no hide
            // is scheduled and no placement reacts to a close that did
            // not happen. A genuine close corroborates as zero too
            // and takes the normal path below. With accessibility
            // enabled, focus events are the truth and this query stays
            // out of the way, exactly as before.
            return;
        }
        mLastImeHeight = imeHeight;
        if (keyboardOpened) confirmFieldFocusOnKeyboardOpen();
        if (!FloatingDictationAccessibilityService.isEnabled()) {
            // Without accessibility there are no focus events, so the
            // keyboard itself is the scope signal (OverlayScopePolicy):
            // opening it shows the bubble over the field being typed
            // into, closing it steps the bubble aside — with the same
            // hide delay the focus-loss path uses, so a keyboard that
            // comes straight back never flickers the pill. With
            // accessibility enabled this block stays out of the way:
            // focus events drive the scope there, as before.
            if (keyboardOpened) mScope.apply();
            else if (keyboardClosed) mScope.scheduleHide();
        }

        boolean isPanelOpen = isPanelVisible();
        if (isPanelOpen) {
            // The card keeps its own bottom rule. A pre-keyboard spot is
            // only meaningful while the keyboard is up, though: if it
            // closed behind the card, drop the pending restore instead
            // of letting it fire stale on a later open/close cycle (the
            // pill's spot on collapse comes from mBubbleX/mBubbleY).
            if (keyboardClosed) mPreImeY = -1;
            keepPanelAboveBottom();
            return;
        }

        float density = getResources().getDisplayMetrics().density;
        int bubbleHeight = (mBubbleRoot != null && mBubbleRoot.getHeight() > 0)
                ? mBubbleRoot.getHeight() : pillWindowHeightPx();
        int screenHeight = getRealScreenHeight();
        int statusBar = systemBarInsets()[0];
        int margin = (int) (16 * density);

        if (imeHeight > 0) {
            int baseY = currentMoveTargetY();
            int targetY = calculateImeAvoidanceY(baseY, bubbleHeight, screenHeight, statusBar, imeHeight, margin);
            if (targetY != mParams.y) {
                if (mPreImeY < 0) mPreImeY = baseY;
                animateToY(targetY);
            }
        } else {
            if (mPreImeY >= 0) {
                int restoreY = mPreImeY;
                mPreImeY = -1;
                animateToY(restoreY);
            }
        }
    }

    private void confirmFieldFocusOnKeyboardOpen() {
        if (mIsDestroyed) return;
        Boolean focused = FloatingDictationAccessibilityService.probeInputFieldFocused();
        if (focused == null || !focused) return;
        mScope.setFieldFocused(true);
        mScope.markStateKnown();
        leaveSnooze();
        mScope.cancelHide();
        mScope.apply();
        if (mIsResting) leaveRestingState(false);
        anchorToCaret();
    }

    private void animateToY(int targetY) {
        animateMoveTo(currentMoveTargetX(), targetY, null);
    }

    private int currentMoveTargetX() {
        if (mMoveTargetValid) return mMoveTargetX;
        return mParams != null ? mParams.x : 0;
    }

    private int currentMoveTargetY() {
        if (mMoveTargetValid) return mMoveTargetY;
        return mParams != null ? mParams.y : 0;
    }

    private void animateMoveTo(int targetX, int targetY, Runnable onEnd) {
        if (!canMoveWindow()) return;
        if (targetX == currentMoveTargetX() && targetY == currentMoveTargetY()) {
            if (onEnd != null) onEnd.run();
            return;
        }
        cancelAnimators();
        final int startX = mParams.x;
        final int startY = mParams.y;
        mMoveTargetX = targetX;
        mMoveTargetY = targetY;
        mMoveTargetValid = true;
        mMoveAnimator = ValueAnimator.ofFloat(0f, 1f);
        mMoveAnimator.setDuration(ANCHOR_MOVE_MS);
        mMoveAnimator.setInterpolator(new DecelerateInterpolator());
        mMoveAnimator.addUpdateListener(anim -> {
            if (!canMoveWindow()) return;
            float progress = (float) anim.getAnimatedValue();
            int x = Math.round(startX + (targetX - startX) * progress);
            int y = Math.round(startY + (targetY - startY) * progress);
            mParams.x = x;
            mParams.y = y;
            if (mPanelRoot == null || mPanelRoot.getVisibility() != View.VISIBLE) {
                mBubbleX = x;
                mBubbleY = y;
            }
            updateWindowLayout();
        });
        mMoveAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean mCanceled = false;

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                mCanceled = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (mCanceled || mIsDestroyed) return;
                if (mMoveAnimator != animation) return;
                mMoveAnimator = null;
                mMoveTargetValid = false;
                mParams.x = targetX;
                mParams.y = targetY;
                mBubbleX = targetX;
                mBubbleY = targetY;
                updateWindowLayout();
                if (onEnd != null) onEnd.run();
            }
        });
        mMoveAnimator.start();
    }

    void scheduleInactivityTimer() {
        cancelInactivityTimer();
        if (mIsDestroyed || mSession.isRecording() || mSession.isResultPending() || mIsResting) return;

        if (mScope.isHidden()) return;
        if (isPanelVisible()) return;
        if (mMainHandler != null) mMainHandler.postDelayed(mInactivityRunnable, INACTIVITY_REST_DELAY_MS);
    }

    void cancelInactivityTimer() {
        if (mMainHandler != null && mInactivityRunnable != null) mMainHandler.removeCallbacks(mInactivityRunnable);
    }

    void cancelAnimators() {
        mSnapAnimator = cancelAnimator(mSnapAnimator);
        mDockAnimator = cancelAnimator(mDockAnimator);
        cancelMoveAnimator();
    }

    private static ValueAnimator cancelAnimator(ValueAnimator animator) {
        if (animator != null) animator.cancel();
        return null;
    }

    private void cancelMoveAnimator() {
        mMoveAnimator = cancelAnimator(mMoveAnimator);
        mMoveTargetValid = false;
    }

    private boolean canMoveWindow() {
        return !mIsDestroyed && mWindowManager != null && mOverlayView != null && mParams != null;
    }

    private int currentBubbleWidth() {
        return (mBubbleRoot != null && mBubbleRoot.getWidth() > 0)
                ? mBubbleRoot.getWidth() : measureBubbleWidth();
    }

    private ValueAnimator animateBubbleX(int startX, int targetX, long durationMs,
                                         android.view.animation.Interpolator interpolator,
                                         Runnable onFinished) {
        ValueAnimator animator = ValueAnimator.ofInt(startX, targetX);
        animator.setDuration(durationMs);
        animator.setInterpolator(interpolator);
        animator.addUpdateListener(animation -> {
            if (!canMoveWindow()) return;
            int value = (int) animation.getAnimatedValue();
            mParams.x = value;
            mBubbleX = value;
            updateWindowLayout();
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean canceled = false;

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                canceled = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (mIsDestroyed || canceled) return;
                mParams.x = targetX;
                mBubbleX = targetX;
                if (onFinished != null) onFinished.run();
            }
        });
        animator.start();
        return animator;
    }

    private void snapToNearestEdge(Runnable onEnd) {
        if (!canMoveWindow()) return;
        cancelAnimators();

        float density = getResources().getDisplayMetrics().density;
        int bubbleHeight = (mBubbleRoot != null && mBubbleRoot.getHeight() > 0)
                ? mBubbleRoot.getHeight() : pillWindowHeightPx();
        int screenWidth = getRealScreenWidth();
        int startX = mParams.x;
        int targetX = calculateNearestEdgeX(startX, currentBubbleWidth(), screenWidth);
        // The snap finalises a position, so it answers to the keyboard
        // too: a release (or a rotation settle) with the keyboard up
        // never parks the bubble behind it.
        int targetY = clampYForKeyboard(mParams.y, bubbleHeight, knownImeHeight());
        mParams.y = targetY;
        mBubbleY = targetY;

        if (startX == targetX) {
            mParams.x = targetX;
            mBubbleX = targetX;
            saveBubblePosition();
            updateWindowLayout();
            // A released pill is idle: it lands wearing the resting
            // square immediately, not 2.5 s later with the timer.
            updatePillGlyph();
            if (onEnd != null) onEnd.run();
            scheduleInactivityTimer();
            return;
        }
        mSnapAnimator = animateBubbleX(startX, targetX, 300,
                new android.view.animation.OvershootInterpolator(0.8f), () -> {
                    tickBubble();
                    saveBubblePosition();
                    updatePillGlyph();
                    if (onEnd != null) onEnd.run();
                    scheduleInactivityTimer();
                });
    }

    private void enterRestingState() {
        if (mIsDestroyed || mSession.isRecording() || mSession.isResultPending() || mIsResting) return;
        if (isPanelVisible() || mWindowManager == null || mOverlayView == null || mParams == null) return;
        cancelInactivityTimer();

        if (!isAnchoredToField()) {
            int edgeX = calculateNearestEdgeX(mParams.x, currentBubbleWidth(), getRealScreenWidth());
            if (mParams.x != edgeX) {
                snapToNearestEdge(this::shrinkToRestingState);
                return;
            }
        }
        shrinkToRestingState();
    }

    private void shrinkToRestingState() {
        if (mIsDestroyed || mSession.isRecording() || mSession.isResultPending() || mIsResting) return;
        if (isPanelVisible()) return;
        if (!canMoveWindow()) return;
        cancelAnimators();

        int bubbleWidth = currentBubbleWidth();
        int screenWidth = getRealScreenWidth();
        int restingWidth = restingWindowWidthPx();
        boolean anchored = isAnchoredToField();
        boolean isLeft;
        int targetX;
        if (anchored) {
            targetX = mParams.x;
            isLeft = mParams.x + bubbleWidth / 2 < screenWidth / 2;
        } else {
            isLeft = calculateNearestEdgeX(mParams.x, bubbleWidth, screenWidth) == 0;
            targetX = calculateRestingX(isLeft, screenWidth, restingWidth);
        }
        mIsRestingInPlace = anchored;
        mParams.x = targetX;
        mBubbleX = targetX;
        applyRestingAppearance(isLeft);
        if (!anchored) saveBubblePosition();
    }

    private void leaveRestingState(boolean animateX) {
        cancelInactivityTimer();
        boolean wasResting = mIsResting;
        boolean wasRestingInPlace = mIsRestingInPlace;
        mIsRestingInPlace = false;
        applyPillAppearance();
        if (!wasResting) return;
        cancelAnimators();
        if (wasRestingInPlace || !canMoveWindow()) return;

        int targetX = calculateNearestEdgeX(mParams.x, currentBubbleWidth(), getRealScreenWidth());
        if (animateX && mParams.x != targetX) {
            mDockAnimator = animateBubbleX(mParams.x, targetX, 200,
                    new android.view.animation.DecelerateInterpolator(), this::saveBubblePosition);
        } else {
            mParams.x = targetX;
            mBubbleX = targetX;
            saveBubblePosition();
            updateWindowLayout();
        }
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        Log.w(TAG, "Foreground service timeout triggered (type=" + fgsType + ", startId=" + startId + ")");
        stopSelf(startId);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private native void initNative(FloatingOverlayService service);
    private native void cleanupNative();
    private native void setEphemeralContext(String context);
    private native void startRecording(boolean autoStop, int sessionId);
    private native void stopRecording();
    private native void cancelRecording();

    private void postForSession(int sessionId, Runnable body) {
        if (sessionId != mSession.sessionId()) return;
        mMainHandler.post(() -> {
            if (sessionId != mSession.sessionId() || mIsDestroyed) return;
            body.run();
        });
    }

    public void onAutoStop(int sessionId) {
        postForSession(sessionId, () -> {
            if (mSession.isRecording()) stopRecordingSession();
        });
    }

    public void onStatusUpdate(String status) {
        onStatusUpdate(status, mSession.sessionId());
    }

    public void onStatusUpdate(String status, int sessionId) {
        postForSession(sessionId, () -> {
            mLastStatus = status != null ? status : "";
            if (mLastStatus.startsWith("Error")) {
                if (NativeSessionPolicy.shouldCancelOnTerminalError(
                        mLastStatus, mSession.isRecording(), mSession.isResultPending())) {
                    mSession.invalidate();
                    try { cancelRecording(); } catch (Throwable ignored) { }
                }
                boolean wasRecording = mSession.isRecording();
                mSession.reset();
                cancelSessionLimit();
                if (wasRecording) AudioDeviceManager.releaseMicrophone(FloatingOverlayService.this);
                stopPulseAnimation();
                applyOverlayIconTints();
                // mLastStatus is the raw engine "Error: ..." string: the
                // card shows the localised problem line, the raw text
                // goes to the log.
                Log.w(TAG, "Engine reported a problem: " + mLastStatus);
                resetIdleChrome(getString(R.string.floating_status_problem));
            }
        });
    }

    public void onAudioLevel(float level, int sessionId) {
        if (sessionId != mSession.sessionId()) return;
        mMainHandler.post(() -> {
            if (sessionId == mSession.sessionId() && !mIsDestroyed) {
                if (mBubbleWaveform != null) mBubbleWaveform.setLevel(level);
                if (mPanelWaveform != null) mPanelWaveform.setLevel(level);
            }
        });
    }

    public void onPartialText(String text, int sessionId) {
        postForSession(sessionId, () -> {
            if (!mSession.isRecording() || text == null || text.trim().isEmpty()) return;
            // Only the engine ever produces a partial, and only a streaming
            // model (Nemotron 3.5) does — a non-streaming model (Parakeet V3)
            // never reaches this callback, so nothing here can fake one.
            // The partial is recorded as session data only: the floating
            // card renders no transcript text (2026-12-11), so there is
            // nothing to paint here, in compact or expanded mode alike.
            mLastPartial = text;
        });
    }

    private boolean mSuppressPpToggle;

    private void syncPostProcessToggle() {
        final android.widget.CompoundButton toggle = mPpToggle;
        if (toggle == null) return;
        final SettingsManager sm = new SettingsManager(this);
        sm.readPostProcessEnabled(mMainHandler::post, enabled -> {
            if (toggle != mPpToggle || mIsDestroyed) return;
            mSuppressPpToggle = true;
            try {
                toggle.setChecked(enabled);
            } finally {
                mSuppressPpToggle = false;
            }
            toggle.setEnabled(true);
        });
    }

    /**
     * A dictation that IS the scratch command ("borra eso" / "scratch
     * that", detected natively by {@link AsrEngineBridge#isScratchCommand}
     * against the same command table the cleanup uses). The command
     * itself is never delivered, refined or recorded in the history;
     * instead the accessibility service takes back the insertion it
     * made for the previous dictation — the deterministic cleanup can
     * only scratch inside one text, so reaching the delivery before it
     * is this surface's job, through the service that pasted it and
     * remembers exactly what it pasted. A result still waiting on the
     * card (its delivery failed or went to the clipboard, so nothing
     * was inserted anywhere) is discarded the same way: it, too, is
     * the last dictation.
     */
    private void handleScratchCommand() {
        FloatingDictationAccessibilityService.scratchLastInsertion();
        if (mTranscribedResult != null) {
            mTranscribedResult = null;
            if (mInsertButton != null) mInsertButton.setVisibility(View.GONE);
        }
        resetTranscriptionState();
        resetIdleChrome(getString(R.string.floating_status_deleted));
        if (mBubbleRoot != null) {
            mBubbleRoot.announceForAccessibility(
                    getString(R.string.floating_status_deleted));
        }
    }

    public void onTextTranscribed(String text, int sessionId) {
        postForSession(sessionId, () -> {
            if (text == null || text.trim().isEmpty()) {
                resetTranscriptionState();
                resetIdleChrome(getString(R.string.floating_status_ready));
                return;
            }

            SettingsManager settings = new SettingsManager(this);
            if (settings.isDictationCleanupEnabled()
                    && AsrEngineBridge.isScratchCommand(text)) {
                // A dictation that IS the scratch command is handled
                // here, before any post-processing: nothing is refined,
                // delivered or recorded — the command takes back this
                // surface's previous delivery instead (see
                // handleScratchCommand).
                handleScratchCommand();
                return;
            }

            mLastRawTranscript = text;
            final DictationContext dictationContext = mSessionDictationContext;

            if (settings.isPostProcessSwitchedOn()) {
                mLastStatus = "Processing...";
                if (mStatusText != null) mStatusText.setText(getString(R.string.ime_refining));
                if (mProgress != null) mProgress.setVisibility(View.VISIBLE);
                if (mCancelButton != null) mCancelButton.setVisibility(View.VISIBLE);
                final int processingSessionId = sessionId;
                new PostProcessor(settings, mMainHandler,
                        () -> processingSessionId == mSession.sessionId() && !mIsDestroyed,
                        this)
                        .process(text, dictationContext, new PostProcessor.PostProcessCallback() {
                            @Override
                            public void onSuccess(String refinedText) {
                                if (processingSessionId != mSession.sessionId()) return;
                                String result = refinedText != null && !refinedText.trim().isEmpty()
                                        ? refinedText : text;
                                deliverFinalText(result);
                            }

                            @Override
                            public void onError(String error) {
                                if (processingSessionId != mSession.sessionId()) return;
                                deliverFinalText(text);
                            }
                        });
            } else {
                deliverFinalText(text);
            }
        });
    }
}
