package dev.notune.transcribe;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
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
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;

import androidx.annotation.StringRes;
import androidx.core.app.NotificationCompat;
import androidx.core.widget.ImageViewCompat;

import java.io.File;

public class FloatingOverlayService extends Service {
    private static final String TAG = "FloatingOverlayService";
    private static final String CHANNEL_ID = "floating_dictation_channel";
    private static final int NOTIFICATION_ID = 404;
    private static final int SETUP_ERROR_NOTIFICATION_ID = 405;
    public static final String ACTION_START = "dev.notune.transcribe.action.START_FLOATING";
    public static final String ACTION_STOP = "dev.notune.transcribe.action.STOP_FLOATING";

    public static final String ACTION_REFRESH_SCOPE =
            "dev.notune.transcribe.action.REFRESH_FLOATING_SCOPE";

    public static final String ACTION_SHOW =
            "dev.notune.transcribe.action.SHOW_FLOATING";
    private static final String BUBBLE_POS_MARKER = "floating_bubble_pos";
    private static final String SNOOZE_MARKER = "floating_snoozed";

    static {
        try {
            System.loadLibrary("c++_shared");
            System.loadLibrary("android_transcribe_app");
            AsrEngineBridge.markNativeLoaded();
        } catch (Throwable t) {
            try {
                Log.e(TAG, "Failed to load native libraries", t);
            } catch (Throwable ignored) {}
        }
    }

    private WindowManager mWindowManager;
    private View mOverlayView;
    private WindowManager.LayoutParams mParams;
    private boolean mViewIsNight;
    private View mBubbleRoot;
    private View mBubbleContent;
    private WaveformView mBubbleWaveform;
    private WaveformView mPanelWaveform;
    private View mStatusDot;
    private ImageView mMoreButton;
    private View mActionStrip;
    private View mPanelRoot;
    private View mRecordCircle;
    private ValueAnimator mPulseAnimator;
    private TextView mStatusText;
    private ProgressBar mProgress;
    private MaterialSwitch mPpToggle;
    private Button mCancelButton;
    private ImageView mCloseButton;
    private ScrollView mPartialScroll;
    private TextView mPartialText;
    private View mRecordRow;
    private ImageView mBubbleIcon;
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
    private View mDismissTargetView;
    private View mDismissCircle;
    private WindowManager.LayoutParams mDismissParams;
    private boolean mIsDismissTargetAttached = false;
    private boolean mIsHoveringDismiss = false;
    private static final long INACTIVITY_REST_DELAY_MS = 2500L;
    private static final long ANCHOR_MOVE_MS = 200L;
    private static final long CARET_ANCHOR_DELAY_MS = 120L;
    public static final int RESTING_PILL_WIDTH_DP = 56;
    private static final int MAX_BODY_LINES = 6;
    private static final long DELIVERY_CONFIRM_HOLD_MS = 700L;
    private static final long DELIVERY_CONFIRM_FADE_MS = 180L;
    private static final long PILL_CONFIRM_HOLD_MS = 1100L;
    private static final long HOLD_TO_TALK_DELAY_MS = 200L;
    private static final long SESSION_WARNING_DISPLAY_MS = 4000L;
    private static final int BLUR_BEHIND_RADIUS_DP = 24;
    private static final int CARD_ALPHA_WITH_BLUR = 184;
    private static final int CARD_ALPHA_SCRIM = 224;
    private ValueAnimator mSnapAnimator;
    private ValueAnimator mDockAnimator;
    private ValueAnimator mMoveAnimator;
    private int mMoveTargetX;
    private int mMoveTargetY;
    private boolean mMoveTargetValid = false;
    private boolean mIsResting = false;
    private boolean mIsRestingLeft = false;
    private boolean mIsRestingInPlace = false;
    private int mPreImeY = -1;
    private int mLastImeHeight = 0;
    private boolean mHoldArmed = false;
    private boolean mHoldRecording = false;
    private final Runnable mHoldStartRunnable = this::beginHoldRecording;
    private final Runnable mSessionWarningRunnable = this::showSessionLimitWarning;
    private final Runnable mSessionStopRunnable = this::stopAtSessionLimit;
    private final Runnable mSessionWarningClearRunnable = this::clearSessionLimitWarning;
    private static final long SCOPE_TOUCH_HOLD_MS = 2500L;
    private long mScopeHoldUntil = 0L;
    private final Runnable mScopeHoldRecheckRunnable = this::applyScopeVisibility;
    private static volatile boolean sIsRunning = false;
    private static final long SCOPE_HIDE_DELAY_MS = OverlayScopePolicy.HIDE_DELAY_MS;
    private static final long SCOPE_FADE_MS = 160L;
    private final Runnable mScopeHideRunnable = this::applyScopeVisibility;
    private final Runnable mCaretAnchorRunnable = this::anchorToCaret;
    private boolean mScopeHidden = false;
    private boolean mTextFieldFocused = false;
    private boolean mScopeStateKnown = false;
    private boolean mScopeSeedRetried = false;
    private boolean mSnoozed = false;

    public static boolean isRunning() {
        return sIsRunning;
    }

    private final Runnable mInactivityRunnable = this::enterRestingState;
    private final Runnable mSnoozeReturnRunnable = this::leaveSnooze;
    private final Runnable mDeliveryConfirmRunnable = this::fadeOutDeliveryConfirmation;
    private int mLastScreenWidth = 0;
    private Handler mMainHandler;
    private boolean mIsRecording = false;
    private boolean mResultPending = false;
    private volatile int mCurrentSessionId = 0;
    private String mLastStatus = "Ready";
    private String mLastRawTranscript = null;
    private DictationContext mSessionDictationContext = DictationContext.EMPTY;
    private String mTranscribedResult = null;
    private volatile boolean mIsDestroyed = false;

    @Override
    public void onCreate() {
        super.onCreate();
        mMainHandler = new Handler(Looper.getMainLooper());
        mWindowManager = (WindowManager) getSystemService(WINDOW_SERVICE);

        mSnoozed = restoreSnooze();

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "RECORD_AUDIO not granted; refusing to start floating service");
            notifySetupError(
                    getString(R.string.floating_service_name),
                    getString(R.string.floating_need_mic_body));
            stopSelf();
            return;
        }

        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "Overlay permission missing; refusing to start floating service");
            notifySetupError(
                    getString(R.string.floating_overlay_permission_title),
                    getString(R.string.floating_overlay_permission_msg));
            stopSelf();
            return;
        }

        try {
            initNative(this);
        } catch (Throwable t) {
            Log.e(TAG, "Error in initNative", t);
            notifySetupError(
                    getString(R.string.floating_service_name),
                    getString(R.string.floating_start_failed_body));
            stopSelf();
            return;
        }

        try {
            createNotificationChannel();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIFICATION_ID, buildNotification());
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to start foreground service", t);
            notifySetupError(
                    getString(R.string.floating_service_name),
                    getString(R.string.floating_start_failed_body));
            stopSelf();
            return;
        }

        try {
            setupOverlayView();
            SettingsManager sm = new SettingsManager(this);
            AudioDeviceManager.prewarmMicrophone(this, sm.getMicMode());
            sIsRunning = true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to attach overlay view", t);
            notifySetupError(
                    getString(R.string.floating_service_name),
                    getString(R.string.floating_start_failed_body));
            stopSelf();
        }
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.floating_service_name),
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription(getString(R.string.floating_service_description));
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent stopIntent = new Intent(this, FloatingOverlayService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                this,
                2,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent showIntent = new Intent(this, FloatingOverlayService.class);
        showIntent.setAction(ACTION_SHOW);
        PendingIntent showPi = PendingIntent.getService(
                this,
                3,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.floating_service_name))

                .setContentText(getString(mSnoozed
                        ? R.string.floating_notification_hidden_body
                        : R.string.floating_service_description))
                .setSmallIcon(R.drawable.ic_mic)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setContentIntent(showPi);

        if (mSnoozed) {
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
            if (nm != null) {
                nm.notify(NOTIFICATION_ID, buildNotification());
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not update the floating notification", t);
        }
    }

    private void notifySetupError(String title, String body) {
        try {
            createNotificationChannel();
            Intent contentIntent = new Intent(this, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(
                    this,
                    0,
                    contentIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new NotificationCompat.Builder(this, CHANNEL_ID)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                    .setSmallIcon(R.drawable.ic_mic)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.notify(SETUP_ERROR_NOTIFICATION_ID, n);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to show setup error notification", t);
        }
    }

    private void setupOverlayView() {
        Context night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this));
        mViewIsNight = ThemePrefs.isNight(night);
        Context themed = new android.view.ContextThemeWrapper(night, R.style.AppTheme);

        mOverlayView = LayoutInflater.from(themed).inflate(R.layout.overlay_floating_dictation, null);

        mBubbleRoot = mOverlayView.findViewById(R.id.floating_bubble_root);
        mBubbleContent = mOverlayView.findViewById(R.id.floating_bubble_content);
        mBubbleWaveform = mOverlayView.findViewById(R.id.floating_bubble_waveform);
        mPanelWaveform = mOverlayView.findViewById(R.id.floating_panel_waveform);
        mStatusDot = mOverlayView.findViewById(R.id.floating_status_dot);
        mMoreButton = mOverlayView.findViewById(R.id.floating_more_button);
        mActionStrip = mOverlayView.findViewById(R.id.floating_action_strip);
        mPanelRoot = mOverlayView.findViewById(R.id.floating_panel_root);

        mStatusText = mOverlayView.findViewById(R.id.floating_status_text);
        mProgress = mOverlayView.findViewById(R.id.floating_progress);
        mPpToggle = mOverlayView.findViewById(R.id.floating_pp_toggle);
        mCancelButton = mOverlayView.findViewById(R.id.floating_cancel_button);
        mCloseButton = mOverlayView.findViewById(R.id.floating_close_button);
        mPartialScroll = mOverlayView.findViewById(R.id.floating_partial_scroll);
        mPartialText = mOverlayView.findViewById(R.id.floating_partial_text);

        mRecordRow = mOverlayView.findViewById(R.id.floating_record_row);
        mRecordCircle = mOverlayView.findViewById(R.id.floating_record_circle);
        mBubbleIcon = mOverlayView.findViewById(R.id.floating_bubble_icon);
        mMicIcon = mOverlayView.findViewById(R.id.floating_mic_icon);
        mInsertButton = mOverlayView.findViewById(R.id.floating_insert_button);
        mHintText = mOverlayView.findViewById(R.id.floating_hint);
        mStopButton = mOverlayView.findViewById(R.id.floating_stop_button);
        mBubbleProgress = mOverlayView.findViewById(R.id.floating_bubble_progress);
        int layoutFlag = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

        mParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        mParams.gravity = Gravity.TOP | Gravity.START;
        loadBubblePosition();
        mParams.x = mBubbleX;
        mParams.y = mBubbleY;
        float startupDensity = getResources().getDisplayMetrics().density;
        int startupRestingWidth = (int) (RESTING_PILL_WIDTH_DP * startupDensity);
        int startupScreenWidth = getRealScreenWidth();

        if (mBubbleX <= 0) {
            mParams.x = calculateRestingX(true, startupScreenWidth, startupRestingWidth);
            mBubbleX = mParams.x;
            applyRestingAppearance(true);
        } else if (mBubbleX >= startupScreenWidth - startupRestingWidth) {
            mParams.x = calculateRestingX(false, startupScreenWidth, startupRestingWidth);
            mBubbleX = mParams.x;
            applyRestingAppearance(false);
        }

        setupGestureAndListeners();
        applyOverlayIconTints();
        mWindowManager.addView(mOverlayView, mParams);
        mLastScreenWidth = getRealScreenWidth();
        attachWindowInsetsListener();
        FloatingDictationAccessibilityService.setFocusListener(isEditableFocused -> {
            if (mMainHandler == null) return;
            mMainHandler.post(() -> {
                if (mIsDestroyed) return;
                onTextFieldFocusChanged(isEditableFocused);
            });
        });
        FloatingDictationAccessibilityService.setCaretMoveListener(this::onCaretMoved);

        FloatingDictationAccessibilityService.setAvailabilityListener(available -> {
            if (mMainHandler == null) return;
            mMainHandler.post(() -> {
                if (mIsDestroyed) return;
                onAccessibilityAvailabilityChanged();
            });
        });
        seedScopeFromCurrentFocus();
        scheduleInactivityTimer();
    }

    private void seedScopeFromCurrentFocus() {
        Boolean fieldFocused = FloatingDictationAccessibilityService.probeInputFieldFocused();
        if (fieldFocused == null && !mScopeSeedRetried && mMainHandler != null) {
            mScopeSeedRetried = true;
            mMainHandler.postDelayed(this::seedScopeFromCurrentFocus, 700L);
            return;
        }
        if (fieldFocused != null) {
            mTextFieldFocused = fieldFocused;
        }
        mScopeStateKnown = true;

        applyScopeVisibility(false);
        if (mTextFieldFocused) {
            anchorToCaret();
        }
    }

    private void onTextFieldFocusChanged(boolean focused) {
        mTextFieldFocused = focused;
        mScopeStateKnown = true;
        if (focused) {
            leaveSnooze();
            cancelScopeHide();
            applyScopeVisibility();
            if (mIsResting && isAnchoredToField()) {
                leaveRestingState(false);
            }
            anchorToCaret();
            int imeHeight = currentImeHeight();
            if (imeHeight <= 0) {
                imeHeight = (int) (getRealScreenHeight() * 0.35f);
            }
            handleImeVisibility(imeHeight);
            return;
        }
        handleImeVisibility(0);
        scheduleScopeHide();

        returnToSavedSpot();
    }

    private int currentImeHeight() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || mWindowManager == null) return 0;
        try {
            return mWindowManager.getCurrentWindowMetrics()
                    .getWindowInsets().getInsets(WindowInsets.Type.ime()).bottom;
        } catch (Throwable t) {
            return 0;
        }
    }

    private void scheduleScopeHide() {
        if (mMainHandler == null) return;
        mMainHandler.removeCallbacks(mScopeHideRunnable);
        mMainHandler.postDelayed(mScopeHideRunnable, SCOPE_HIDE_DELAY_MS);
    }

    private void cancelScopeHide() {
        if (mMainHandler != null) {
            mMainHandler.removeCallbacks(mScopeHideRunnable);
        }
    }

    private boolean isSessionActive() {
        return mIsRecording
                || mResultPending
                || mTranscribedResult != null
                || (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE);
    }

    private boolean isFieldScopeEnabled() {
        try {
            return new SettingsManager(this).isFloatingFieldScopeEnabled();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void applyScopeVisibility() {
        applyScopeVisibility(true);
    }

    private void applyScopeVisibility(boolean animate) {
        if (mIsDestroyed || mOverlayView == null) return;
        boolean show = !OverlayScopePolicy.shouldHideForSnooze(mSnoozed, isSessionActive())
                && OverlayScopePolicy.shouldShow(
                isFieldScopeEnabled(),
                FloatingDictationAccessibilityService.isEnabled(),
                mScopeStateKnown,
                isSessionActive(),

                mTextFieldFocused || mLastImeHeight > 0);
        if (!show && isScopeHoldActive()) {
            scheduleScopeHoldRecheck();
            return;
        }
        setScopeVisible(show, animate);
    }

    private void noteScopeTouch() {
        mScopeHoldUntil = SystemClock.elapsedRealtime() + SCOPE_TOUCH_HOLD_MS;
        cancelScopeHide();
    }

    private boolean isScopeHoldActive() {
        return SystemClock.elapsedRealtime() < mScopeHoldUntil;
    }

    private void scheduleScopeHoldRecheck() {
        if (mMainHandler == null) return;
        long delay = Math.max(0L, mScopeHoldUntil - SystemClock.elapsedRealtime());
        mMainHandler.removeCallbacks(mScopeHoldRecheckRunnable);
        mMainHandler.postDelayed(mScopeHoldRecheckRunnable, delay + 50L);
    }

    private void setScopeVisible(boolean visible, boolean animate) {
        if (mIsDestroyed || mOverlayView == null) return;
        if (visible == !mScopeHidden) return;

        mOverlayView.animate().cancel();
        if (!animate) {
            if (visible) {
                mScopeHidden = false;
                mOverlayView.setVisibility(View.VISIBLE);
                mOverlayView.setAlpha(1f);
                scheduleInactivityTimer();
            } else {
                cancelScopeHide();
                cancelInactivityTimer();
                cancelAnimators();
                mScopeHidden = true;
                mOverlayView.setVisibility(View.GONE);
                mOverlayView.setAlpha(1f);
            }
            return;
        }
        if (visible) {
            mScopeHidden = false;
            mOverlayView.setVisibility(View.VISIBLE);
            mOverlayView.setAlpha(0f);
            mOverlayView.animate()
                    .alpha(1f)
                    .setDuration(SCOPE_FADE_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            scheduleInactivityTimer();
        } else {
            cancelScopeHide();
            cancelInactivityTimer();
            cancelAnimators();
            mScopeHidden = true;
            mOverlayView.animate()
                    .alpha(0f)
                    .setDuration(SCOPE_FADE_MS)
                    .setInterpolator(new AccelerateInterpolator())
                    .withEndAction(this::finishScopeHide)
                    .start();
        }
    }

    private void finishScopeHide() {
        if (mIsDestroyed || mOverlayView == null) return;

        if (!mScopeHidden) {
            mOverlayView.setAlpha(1f);
            return;
        }
        mOverlayView.setVisibility(View.GONE);
        mOverlayView.setAlpha(1f);
    }

    private boolean isAnchoredToField() {
        return mTextFieldFocused;
    }

    private boolean anchorToCaret() {
        if (mIsDestroyed || mParams == null || mOverlayView == null
                || mWindowManager == null) return false;
        if (mIsResting) return false;
        if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) return false;
        if (!isAnchoredToField()) return false;
        FloatingDictationAccessibilityService.CaretAnchor anchor =
                FloatingDictationAccessibilityService.probeCaretAnchor();
        if (anchor == null) return false;
        float density = getResources().getDisplayMetrics().density;
        int pillWidth = (mBubbleRoot != null && mBubbleRoot.getWidth() > 0)
                ? mBubbleRoot.getWidth() : measureBubbleWidth();
        int pillHeight = (mBubbleRoot != null && mBubbleRoot.getHeight() > 0)
                ? mBubbleRoot.getHeight() : (int) (48 * density);
        int[] bars = systemBarInsets();
        int[] offsets = OverlayAnchorPolicy.offsets(
                anchor.x, anchor.top, anchor.bottom, anchor.exact,
                pillWidth, pillHeight,
                getRealScreenWidth(), getRealScreenHeight(),
                bars[0], bars[1], (int) (OverlayAnchorPolicy.GAP_DP * density));
        if (offsets[0] == currentMoveTargetX() && offsets[1] == currentMoveTargetY()) return true;
        mPreImeY = -1;

        animateMoveTo(offsets[0], offsets[1], null);
        return true;
    }

    private void onCaretMoved() {
        if (mIsDestroyed || mMainHandler == null) return;
        if (!isAnchoredToField()) return;
        if (mIsRecording || mResultPending) return;
        if (mIsResting) return;
        mMainHandler.removeCallbacks(mCaretAnchorRunnable);
        mMainHandler.postDelayed(mCaretAnchorRunnable, CARET_ANCHOR_DELAY_MS);
    }

    private void returnToSavedSpot() {
        if (mIsDestroyed || mParams == null || mOverlayView == null
                || mWindowManager == null) return;
        if (mTextFieldFocused || isFieldScopeEnabled()) return;
        if (mSnoozed || mScopeHidden || isSessionActive()) return;
        int[] spot = savedSpot();
        if (spot == null) return;
        if (spot[0] == currentMoveTargetX() && spot[1] == currentMoveTargetY()) return;
        animateMoveTo(spot[0], spot[1], null);
    }

    private void setupGestureAndListeners() {
        mBubbleRoot.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float initialTouchX, initialTouchY;
            private boolean isClick = false;
            private boolean mHasStartedDrag = false;
            private boolean mWasRestingOnDown = false;
            private boolean mWasRestingInPlaceOnDown = false;
            private int mSessionIdOnDown = 0;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (mIsDestroyed) {
                    return true;
                }
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        noteScopeTouch();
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
                        mSessionIdOnDown = mCurrentSessionId;

                        armHoldToTalk();
                        if (mBubbleRoot != null) {
                            mBubbleRoot.setAlpha(1.0f);
                        }
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        noteScopeTouch();
                        int dx = (int) (event.getRawX() - initialTouchX);
                        int dy = (int) (event.getRawY() - initialTouchY);
                        if (!mHasStartedDrag && (Math.abs(dx) > 10 || Math.abs(dy) > 10)) {
                            mHasStartedDrag = true;
                            isClick = false;

                            cancelHoldToTalk();
                            mPreImeY = -1;
                            leaveRestingState(false);
                            if (mWasRestingOnDown && !mWasRestingInPlaceOnDown) {
                                float density = getResources().getDisplayMetrics().density;
                                int fullWidth = Math.max((int) (48 * density), measureBubbleWidth());
                                initialX = mIsRestingLeft ? 0 : Math.max(0, getRealScreenWidth() - fullWidth);
                            }
                            showDismissTarget();
                            if (v != null) {
                                try {
                                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                                } catch (Throwable ignored) {}
                            }
                        }
                        if (mHasStartedDrag) {
                            mParams.x = initialX + dx;
                            mParams.y = initialY + dy;
                            mBubbleX = mParams.x;
                            mBubbleY = mParams.y;
                            if (mWindowManager != null && mOverlayView != null) {
                                try {
                                    mWindowManager.updateViewLayout(mOverlayView, mParams);
                                } catch (Throwable t) {
                                    Log.w(TAG, "updateViewLayout failed during drag", t);
                                }
                            }
                            updateDismissTargetHover(event.getRawX(), event.getRawY());
                        }
                        return true;
                    case MotionEvent.ACTION_UP:

                        v.performClick();

                        cancelHoldToTalk();
                        boolean wasHoldRecording = mHoldRecording;
                        if (wasHoldRecording) finishHoldRecording();

                        boolean sessionRanDuringGesture =
                                mCurrentSessionId != mSessionIdOnDown;
                        boolean dismissRequested = mIsHoveringDismiss;
                        hideDismissTarget();
                        if (dismissRequested) {
                            hideForNow();
                        } else if (wasHoldRecording) {
                            snapToNearestEdge(null);
                        } else if (isClick) {
                            if (mWasRestingOnDown && !sessionRanDuringGesture) {
                                onRestingPillTap();
                            } else if (!mWasRestingOnDown) {
                                onPillTap();
                            } else {
                                snapToNearestEdge(null);
                            }
                        } else {
                            snapToNearestEdge(null);
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        cancelHoldToTalk();
                        if (mHoldRecording) finishHoldRecording();
                        hideDismissTarget();
                        snapToNearestEdge(null);
                        return true;
                }
                return false;
            }
        });

        mCloseButton.setOnClickListener(v -> collapsePanel());

        if (mMoreButton != null) {
            mMoreButton.setOnClickListener(v -> {
                boolean expanded = mActionStrip == null
                        || mActionStrip.getVisibility() != View.VISIBLE;
                setActionStripExpanded(expanded);
            });
        }

        if (mPpToggle != null) {
            mPpToggle.setEnabled(false);
            mPpToggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (mSuppressPpToggle) return;
                final SettingsManager sm = new SettingsManager(FloatingOverlayService.this);
                if (!isChecked) {
                    sm.setPostProcessEnabledAsync(false);
                    if (!mIsRecording && mStatusText != null
                            && getString(R.string.ime_refining).equals(mStatusText.getText().toString())) {
                        mCurrentSessionId++;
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
                        Toast.makeText(FloatingOverlayService.this,
                                guidanceRes, Toast.LENGTH_LONG).show();
                        return;
                    }
                    sm.setPostProcessEnabledAsync(true);
                });
            });
            syncPostProcessToggle();
        }

        mCancelButton.setOnClickListener(v -> cancelCurrentTranscription());

        mRecordRow.setOnClickListener(v -> {
            if (mIsRecording) {
                stopRecordingSession();
            } else {
                startRecordingSession();
            }
        });

        if (mPartialText != null) {
            mPartialText.setOnLongClickListener(v -> {
                String text = mTranscribedResult;
                if (text == null || text.trim().isEmpty()) return false;
                return copyTranscriptToClipboard(text);
            });
        }

        if (mStopButton != null) {
            mStopButton.setOnClickListener(v -> {
                if (mIsRecording) stopRecordingSession();
            });
        }

        mInsertButton.setOnClickListener(v -> insertPendingResult());
    }

    private void setupDismissTargetView() {
        Context night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this));
        Context themed = new android.view.ContextThemeWrapper(night, R.style.AppTheme);

        mDismissTargetView = LayoutInflater.from(themed).inflate(R.layout.overlay_dismiss_target, null);
        mDismissCircle = mDismissTargetView.findViewById(R.id.dismiss_target_circle);

        float density = getResources().getDisplayMetrics().density;
        int layoutFlag = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

        mDismissParams = new WindowManager.LayoutParams(
                (int) (72 * density),
                (int) (72 * density),
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        mDismissParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        mDismissParams.y = systemBarInsets()[1] + (int) (36 * density);
    }

    private void showDismissTarget() {
        if (mWindowManager == null || mIsDestroyed) return;
        if (mDismissTargetView == null) {
            setupDismissTargetView();
        }
        if (mDismissTargetView != null && !mIsDismissTargetAttached) {
            try {
                mDismissTargetView.setAlpha(0f);
                mDismissTargetView.setScaleX(0.6f);
                mDismissTargetView.setScaleY(0.6f);
                mWindowManager.addView(mDismissTargetView, mDismissParams);
                mIsDismissTargetAttached = true;
                mDismissTargetView.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(180)
                        .start();
            } catch (Throwable t) {
                Log.w(TAG, "Failed to show dismiss target overlay", t);
            }
        }
        setDismissHoverState(false);
    }

    private void updateDismissTargetHover(float rawX, float rawY) {
        if (!mIsDismissTargetAttached || mDismissTargetView == null || mDismissParams == null) return;
        float density = getResources().getDisplayMetrics().density;

        int screenWidth = getRealScreenWidth();
        int screenHeight = getRealScreenHeight();
        float targetCenterX = screenWidth / 2f;
        float targetCenterY = screenHeight - mDismissParams.y - (36 * density);

        float bubbleCenterX = mParams.x + (32 * density);
        float bubbleCenterY = mParams.y + (32 * density);

        double bubbleDist = Math.hypot(bubbleCenterX - targetCenterX, bubbleCenterY - targetCenterY);
        double touchDist = Math.hypot(rawX - targetCenterX, rawY - targetCenterY);
        float threshold = 100 * density;
        boolean hovering = bubbleDist < threshold || touchDist < threshold;

        if (hovering != mIsHoveringDismiss) {
            setDismissHoverState(hovering);
            if (hovering && mBubbleRoot != null) {
                try {
                    mBubbleRoot.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                } catch (Throwable ignored) {}
            }
        }
    }

    private void setDismissHoverState(boolean hovering) {
        mIsHoveringDismiss = hovering;
        if (mDismissCircle != null) {
            mDismissCircle.setBackgroundResource(
                    hovering ? R.drawable.bg_dismiss_circle_hover : R.drawable.bg_dismiss_circle);
            if (isTouchExplorationEnabled()) {
                mDismissCircle.setScaleX(1f);
                mDismissCircle.setScaleY(1f);
            } else if (hovering) {
                mDismissCircle.animate().scaleX(1.25f).scaleY(1.25f).setDuration(120).start();
            } else {
                mDismissCircle.animate().scaleX(1.0f).scaleY(1.0f).setDuration(120).start();
            }
        }
    }

    private void hideDismissTarget() {
        if (mWindowManager != null && mDismissTargetView != null && mIsDismissTargetAttached) {
            mDismissTargetView.animate()
                    .alpha(0f)
                    .scaleX(0.6f)
                    .scaleY(0.6f)
                    .setDuration(150)
                    .withEndAction(() -> {
                        if (mIsDismissTargetAttached && mWindowManager != null && mDismissTargetView != null) {
                            try {
                                mWindowManager.removeView(mDismissTargetView);
                            } catch (Throwable t) {
                                Log.w(TAG, "Failed to remove dismiss target view", t);
                            }
                            mIsDismissTargetAttached = false;
                        }
                    })
                    .start();
        }
        mIsHoveringDismiss = false;
    }

    private void onRestingPillTap() {
        if (mIsDestroyed) return;
        if (mResultPending) {
            expandPanel();
            return;
        }
        if (mTranscribedResult != null) {
            retryPillPaste();
            return;
        }
        expandPanel();
        startRecordingSession();
    }

    private void onPillTap() {
        if (mIsDestroyed) return;
        if (mResultPending) {
            expandPanel();
            return;
        }
        if (mTranscribedResult != null) {
            retryPillPaste();
            return;
        }
        togglePanel();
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

        if (!mIsRecording && !mResultPending && mTranscribedResult == null
                && mStatusText != null) {
            mStatusText.setText(R.string.floating_status_ready);
        }

        if (mActionStrip != null) mActionStrip.setVisibility(View.GONE);
        if (mMoreButton != null) mMoreButton.setRotation(0f);
        mBubbleRoot.setVisibility(View.GONE);
        mPanelRoot.setVisibility(View.VISIBLE);
        if (mPpToggle != null) {
            syncPostProcessToggle();
        }

        resizeWindow(true);

        updatePillGlyph();
    }

    private void collapsePanel() {
        mPanelRoot.setVisibility(View.GONE);
        mBubbleRoot.setVisibility(View.VISIBLE);

        clearPartialText();
        mTranscribedResult = null;
        if (mInsertButton != null) mInsertButton.setVisibility(View.GONE);
        resizeWindow(false);

        if (!mSnoozed && !mScopeHidden && anchorToCaret()) {
            scheduleInactivityTimer();
        } else {
            snapToNearestEdge(null);
        }

        applyScopeVisibility();

        updatePillGlyph();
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
        if (mWindowManager == null || mOverlayView == null || mParams == null) {
            return;
        }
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
                        ? mBubbleRoot.getHeight() : (int) (48 * density);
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
        applyCardSurfaceAlpha(expanded ? (blur ? CARD_ALPHA_WITH_BLUR : CARD_ALPHA_SCRIM) : 255);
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

    private boolean isTouchExplorationEnabled() {
        try {
            AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
            return am != null && am.isTouchExplorationEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    private int getRealScreenHeight() {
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
            int heightSpec = View.MeasureSpec.makeMeasureSpec(
                    (int) (48 * density), View.MeasureSpec.EXACTLY);
            mBubbleRoot.measure(widthSpec, heightSpec);
            int measured = mBubbleRoot.getMeasuredWidth();
            return measured > 0 ? measured : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private void loadBubblePosition() {
        int[] spot = savedSpot();
        if (spot == null) return;
        mBubbleX = spot[0];
        mBubbleY = spot[1];
    }

    private int[] savedSpot() {
        String saved = MarkerFileHelper.readString(this, BUBBLE_POS_MARKER, null);
        if (saved == null || saved.isEmpty()) return null;
        int comma = saved.indexOf(',');
        if (comma <= 0) return null;
        try {
            int x = Integer.parseInt(saved.substring(0, comma).trim());
            int y = Integer.parseInt(saved.substring(comma + 1).trim());
            float density = getResources().getDisplayMetrics().density;
            int restingWidth = (int) (RESTING_PILL_WIDTH_DP * density);
            int screenWidth = getRealScreenWidth();
            int screenHeight = getRealScreenHeight();
            int maxY = Math.max(0, screenHeight - (int) (48 * density));

            if (x <= 0 || x >= screenWidth - restingWidth) {
                x = calculateRestingX(x <= 0, screenWidth, restingWidth);
            } else {
                x = Math.max(0,
                        Math.min(x, Math.max(0, screenWidth - measureBubbleWidth())));
            }
            return new int[]{x, Math.max(0, Math.min(y, maxY))};
        } catch (NumberFormatException e) {
            Log.w(TAG, "Invalid saved bubble position", e);
            return null;
        }
    }

    private void saveBubblePosition() {
        MarkerFileHelper.writeString(this, BUBBLE_POS_MARKER, mBubbleX + "," + mBubbleY);
    }

    private int[] systemBarInsets() {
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
            View anchor = mOverlayView != null ? mOverlayView : mDismissTargetView;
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

    private int getRealScreenWidth() {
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
        if (mIsDestroyed || mIsRecording || mResultPending || mMainHandler == null) return;

        if (isTouchExplorationEnabled()) return;
        mHoldArmed = true;
        mMainHandler.removeCallbacks(mHoldStartRunnable);
        mMainHandler.postDelayed(mHoldStartRunnable, HOLD_TO_TALK_DELAY_MS);
    }

    private void cancelHoldToTalk() {
        mHoldArmed = false;
        if (mMainHandler != null) {
            mMainHandler.removeCallbacks(mHoldStartRunnable);
        }
    }

    private void beginHoldRecording() {
        if (!mHoldArmed || mIsDestroyed || mIsRecording || mResultPending) {
            mHoldArmed = false;
            return;
        }
        mHoldArmed = false;
        mHoldRecording = true;

        startRecordingSession();
    }

    private void finishHoldRecording() {
        if (!mHoldRecording) return;
        mHoldRecording = false;
        if (mIsRecording) {
            stopRecordingSession();
        }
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
        if (mIsDestroyed || !mIsRecording) return;
        if (mStatusText != null) {
            mStatusText.setText(R.string.floating_session_limit_warning);
        }
        if (mMainHandler != null) {
            mMainHandler.removeCallbacks(mSessionWarningClearRunnable);
            mMainHandler.postDelayed(mSessionWarningClearRunnable,
                    SESSION_WARNING_DISPLAY_MS);
        }
    }

    private void clearSessionLimitWarning() {
        if (mIsDestroyed || !mIsRecording || mStatusText == null) return;
        mStatusText.setText(R.string.ime_listening);
    }

    private void stopAtSessionLimit() {
        if (mIsDestroyed || !mIsRecording) return;
        mHoldRecording = false;
        stopRecordingSession();
    }

    private void tickBubble() {
        if (mBubbleRoot == null) return;
        try {
            mBubbleRoot.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        } catch (Throwable ignored) {}
    }

    private void startRecordingSession() {
        if (mResultPending) {
            if (mPanelRoot == null || mPanelRoot.getVisibility() != View.VISIBLE) {
                expandPanel();
            }
            return;
        }
        cancelInactivityTimer();
        cancelDeliveryConfirmation();
        SettingsManager sm = new SettingsManager(this);
        if (!AudioDeviceManager.acquireMicrophone(this, sm.getMicMode())) {
            mHoldRecording = false;
            leaveRestingState(false);
            if (mStatusText != null) mStatusText.setText(getString(R.string.mic_bluetooth_unavailable));
            return;
        }
        leaveRestingState(false);
        mIsRecording = true;

        tickBubble();
        mResultPending = false;
        mLastRawTranscript = null;
        mTranscribedResult = null;

        mSessionDictationContext =
                FloatingDictationAccessibilityService.captureActiveContextSnapshot();
        try {
            setEphemeralContext(mSessionDictationContext.toEphemeralContextText());
        } catch (Throwable ignored) { }
        mInsertButton.setVisibility(View.GONE);

        clearPartialText();
        if (mProgress != null) mProgress.setVisibility(View.GONE);
        if (mHintText != null) mHintText.setText(R.string.ime_tap_to_stop);
        mStatusText.setText(getString(R.string.ime_listening));
        mCancelButton.setVisibility(View.VISIBLE);
        startPulseAnimation();
        startRecording(new File(getFilesDir(), "auto_stop").exists(), ++mCurrentSessionId);
        scheduleSessionLimit();
        applyOverlayIconTints();
    }

    private void stopRecordingSession() {
        cancelInactivityTimer();
        cancelSessionLimit();
        mHoldRecording = false;

        tickBubble();
        leaveRestingState(false);
        mIsRecording = false;
        mResultPending = true;
        mStatusText.setText(getString(R.string.floating_status_transcribing));

        updateStopButtonVisibility();
        if (mProgress != null) mProgress.setVisibility(View.VISIBLE);
        if (mHintText != null) mHintText.setText(idleHintRes());
        applyOverlayIconTints();
        stopPulseAnimation();
        AudioDeviceManager.releaseMicrophone(this);
        stopRecording();
    }

    private void cancelCurrentTranscription() {
        mCurrentSessionId++;
        cancelSessionLimit();
        mHoldRecording = false;
        mIsRecording = false;
        mResultPending = false;
        mLastRawTranscript = null;
        mSessionDictationContext = DictationContext.EMPTY;
        mTranscribedResult = null;
        try { cancelRecording(); } catch (Throwable ignored) { }
        AudioDeviceManager.releaseMicrophone(this);
        PostProcessor.cancelAllFor(this);
        stopPulseAnimation();
        applyOverlayIconTints();
        if (mProgress != null) mProgress.setVisibility(View.GONE);
        if (mHintText != null) mHintText.setText(idleHintRes());
        mStatusText.setText(getString(R.string.floating_status_ready));
        mCancelButton.setVisibility(View.GONE);
        mInsertButton.setVisibility(View.GONE);
        clearPartialText();
        scheduleInactivityTimer();
        applyScopeVisibility();
    }

    private void startPulseAnimation() {
        stopPulseAnimation();

        if (isTouchExplorationEnabled()) return;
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
        if (mPulseAnimator != null) {
            mPulseAnimator.cancel();
            mPulseAnimator = null;
        }
        if (mRecordCircle != null) {
            mRecordCircle.setScaleX(1f);
            mRecordCircle.setScaleY(1f);
        }
    }

    private void hideForNow() {
        if (mIsDestroyed) return;
        mSnoozed = true;

        MarkerFileHelper.writeString(this, SNOOZE_MARKER,
                OverlayPillPolicy.snoozeMarker(System.currentTimeMillis()));
        scheduleSnoozeReturn(OverlayPillPolicy.SNOOZE_MS);
        mScopeHoldUntil = 0L;

        if (mIsRecording || mResultPending) {
            cancelCurrentTranscription();
        }
        if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) {
            collapsePanel();
        }
        applyScopeVisibility();

        refreshNotification();
    }

    private void leaveSnooze() {
        if (!mSnoozed) return;
        mSnoozed = false;
        if (mMainHandler != null) {
            mMainHandler.removeCallbacks(mSnoozeReturnRunnable);
        }
        MarkerFileHelper.writeString(this, SNOOZE_MARKER, null);
        refreshNotification();

        applyScopeVisibility();
    }

    private boolean restoreSnooze() {
        String marker = MarkerFileHelper.readString(this, SNOOZE_MARKER, null);
        long remaining = OverlayPillPolicy.snoozeRemaining(
                marker, System.currentTimeMillis());
        if (remaining < 0L) return false;
        if (remaining == 0L) {
            MarkerFileHelper.writeString(this, SNOOZE_MARKER, null);
            return false;
        }
        scheduleSnoozeReturn(remaining);
        return true;
    }

    private void scheduleSnoozeReturn(long delayMs) {
        if (mMainHandler == null) return;
        mMainHandler.removeCallbacks(mSnoozeReturnRunnable);
        mMainHandler.postDelayed(mSnoozeReturnRunnable, delayMs);
    }

    private void clearPartialText() {
        if (mPartialText != null) mPartialText.setText("");
        if (mPartialScroll != null) {
            mPartialScroll.setVisibility(View.GONE);

            ViewGroup.LayoutParams lp = mPartialScroll.getLayoutParams();
            if (lp != null && lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                mPartialScroll.setLayoutParams(lp);
            }
        }

        if (mRecordRow != null) mRecordRow.setVisibility(View.VISIBLE);
        updateStopButtonVisibility();
    }

    private void hideBodyContent() {
        if (mPartialText != null) mPartialText.setText("");
        if (mPartialScroll != null) mPartialScroll.setVisibility(View.GONE);
        if (mRecordRow != null) mRecordRow.setVisibility(View.GONE);
        updateStopButtonVisibility();
    }

    private void updateStopButtonVisibility() {
        if (mStopButton == null) return;
        boolean bodyShowsTranscript = mPartialScroll != null
                && mPartialScroll.getVisibility() == View.VISIBLE;
        mStopButton.setVisibility(mIsRecording && bodyShowsTranscript
                ? View.VISIBLE : View.GONE);
    }

    private void showBodyText(String text, boolean pinToNewest) {
        if (mPartialText == null || mPartialScroll == null) return;

        boolean needsLayout = mPartialScroll.getWidth() <= 0;
        mPartialText.setText(text);

        if (mRecordRow != null) mRecordRow.setVisibility(View.GONE);
        mPartialScroll.setVisibility(View.VISIBLE);

        updateStopButtonVisibility();
        resizeBodyToText();
        if (needsLayout) {
            mPartialScroll.post(this::resizeBodyToText);
        }
        if (pinToNewest) {
            mPartialScroll.post(() -> mPartialScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    private void resizeBodyToText() {
        if (mPartialText == null || mPartialScroll == null) return;
        int width = mPartialScroll.getWidth() - mPartialScroll.getPaddingLeft()
                - mPartialScroll.getPaddingRight();

        if (width <= 0) return;
        try {
            mPartialText.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            android.text.Layout layout = mPartialText.getLayout();
            if (layout == null || layout.getLineCount() <= 0) return;

            int lineHeight = layout.getLineBottom(0) - layout.getLineTop(0);
            int targetHeight = Math.min(layout.getHeight(),
                    MAX_BODY_LINES * Math.max(1, lineHeight));
            ViewGroup.LayoutParams lp = mPartialScroll.getLayoutParams();
            if (lp == null || lp.height == targetHeight) return;
            lp.height = targetHeight;
            mPartialScroll.setLayoutParams(lp);
            mPartialScroll.post(this::keepPanelAboveBottom);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to size the card body", t);
        }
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
        try {
            mWindowManager.updateViewLayout(mOverlayView, mParams);
        } catch (Throwable t) {
            Log.w(TAG, "updateViewLayout failed while keeping the card on screen", t);
        }
    }

    private void deliverFinalText(String text) {
        mResultPending = false;
        mLastRawTranscript = null;
        mSessionDictationContext = DictationContext.EMPTY;
        mTranscribedResult = text;
        if (mProgress != null) mProgress.setVisibility(View.GONE);
        if (mHintText != null) mHintText.setText(idleHintRes());
        if (mCancelButton != null) mCancelButton.setVisibility(View.GONE);

        FloatingDictationAccessibilityService.Delivery delivery =
                FloatingDictationAccessibilityService.deliverText(this, text);
        if (delivery == FloatingDictationAccessibilityService.Delivery.INSERTED) {
            mTranscribedResult = null;
            mInsertButton.setVisibility(View.GONE);
            if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) {
                showDeliveryConfirmation(R.string.floating_status_inserted);
            } else {
                showPillDeliveryConfirmation();
            }

            scheduleInactivityTimer();
            applyScopeVisibility();
            return;
        }

        if (mPanelRoot == null || mPanelRoot.getVisibility() != View.VISIBLE) {
            updatePillGlyph();
            scheduleInactivityTimer();
            applyScopeVisibility();
            if (mBubbleRoot != null) {
                mBubbleRoot.announceForAccessibility(
                        getString(R.string.floating_bubble_paste));
            }
            return;
        }

        mStatusText.setText(delivery == FloatingDictationAccessibilityService.Delivery.COPIED
                ? R.string.floating_status_copied
                : R.string.floating_status_ready);
        showBodyText(text, false);

        if (mPartialText != null) {
            mPartialText.announceForAccessibility(text);
        }
        mInsertButton.setVisibility(View.VISIBLE);
        scheduleInactivityTimer();
        applyScopeVisibility();

        updatePillGlyph();
    }

    private void showDeliveryConfirmation(@StringRes int statusRes) {
        cancelDeliveryConfirmation();

        if (mPanelRoot == null || mPanelRoot.getVisibility() != View.VISIBLE) return;
        hideBodyContent();
        mStatusText.setText(statusRes);
        if (mMainHandler != null) {
            mMainHandler.postDelayed(mDeliveryConfirmRunnable, DELIVERY_CONFIRM_HOLD_MS);
        }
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
                        com.google.android.material.R.attr.colorOnPrimary)));
        if (mBubbleRoot != null) {
            try {
                mBubbleRoot.performHapticFeedback(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                        ? HapticFeedbackConstants.CONFIRM
                        : HapticFeedbackConstants.KEYBOARD_TAP);
            } catch (Throwable ignored) {}

            mBubbleRoot.announceForAccessibility(
                    getString(R.string.floating_status_inserted));
        }
        if (mMainHandler == null) return;
        if (mPillConfirmResetRunnable != null) {
            mMainHandler.removeCallbacks(mPillConfirmResetRunnable);
        }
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

        if (mIsRecording) return;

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
        if (mMainHandler != null) {
            mMainHandler.removeCallbacks(mDeliveryConfirmRunnable);
        }

        if (mPillConfirmShowing) {
            mPillConfirmShowing = false;
            updatePillGlyph();
        }
    }

    private void insertPendingResult() {
        String text = mTranscribedResult;
        if (text == null || text.trim().isEmpty()) return;
        FloatingDictationAccessibilityService.Delivery delivery =
                FloatingDictationAccessibilityService.deliverText(this, text);
        if (delivery != FloatingDictationAccessibilityService.Delivery.FAILED) {
            mTranscribedResult = null;
            if (mInsertButton != null) mInsertButton.setVisibility(View.GONE);

            showDeliveryConfirmation(delivery
                    == FloatingDictationAccessibilityService.Delivery.INSERTED
                    ? R.string.floating_status_inserted
                    : R.string.floating_status_copied);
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
        FloatingDictationAccessibilityService.Delivery delivery =
                FloatingDictationAccessibilityService.deliverText(this, text);
        if (delivery == FloatingDictationAccessibilityService.Delivery.INSERTED) {
            mTranscribedResult = null;
            showPillDeliveryConfirmation();
            scheduleInactivityTimer();
            applyScopeVisibility();
            return;
        }
        expandPanel();
        mStatusText.setText(delivery == FloatingDictationAccessibilityService.Delivery.COPIED
                ? R.string.floating_status_copied
                : R.string.floating_status_ready);
        showBodyText(text, false);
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
            Toast.makeText(this, R.string.a11y_copied_to_clipboard, Toast.LENGTH_SHORT).show();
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
            applyScopeVisibility();
            anchorToCaret();
            returnToSavedSpot();
            return START_STICKY;
        }
        if (intent != null && ACTION_SHOW.equals(intent.getAction())) {
            leaveSnooze();
            setScopeVisible(true, true);
            anchorToCaret();
            returnToSavedSpot();
            return START_STICKY;
        }
        if (intent != null && ACTION_START.equals(intent.getAction())) {
            leaveSnooze();
            applyScopeVisibility();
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
        if (currentNight != mViewIsNight) {
            reapplyTheme();
        }
    }

    private void attachWindowInsetsListener() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mOverlayView != null) {
            mOverlayView.setOnApplyWindowInsetsListener((v, insets) -> {
                int imeHeight = insets.getInsets(WindowInsets.Type.ime()).bottom;
                handleImeVisibility(imeHeight);
                return insets;
            });
        }
    }

    private void applyOverlayIconTints() {
        boolean isBt = AudioDeviceManager.shouldShowHeadsetIcon(this);
        int iconRes = isBt ? R.drawable.ic_headset : R.drawable.ic_mic;

        if (mBubbleWaveform != null) {
            mBubbleWaveform.setBarColor(MaterialColors.getColor(mBubbleWaveform,
                    com.google.android.material.R.attr.colorOnPrimary));
        }
        int waveAttr = mIsRecording
                ? androidx.appcompat.R.attr.colorPrimary
                : com.google.android.material.R.attr.colorOnSurfaceVariant;
        if (mPanelWaveform != null) {
            mPanelWaveform.setBarColor(MaterialColors.getColor(mPanelWaveform, waveAttr));
        }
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
            int circleAttr = mIsRecording
                    ? androidx.appcompat.R.attr.colorError
                    : com.google.android.material.R.attr.colorPrimaryContainer;
            mRecordCircle.setBackgroundTintList(ColorStateList.valueOf(
                    MaterialColors.getColor(mRecordCircle, circleAttr)));
        }
        if (mMicIcon != null) {
            mMicIcon.setImageResource(iconRes);
            int iconAttr = mIsRecording
                    ? com.google.android.material.R.attr.colorOnError
                    : com.google.android.material.R.attr.colorOnPrimaryContainer;
            ImageViewCompat.setImageTintList(mMicIcon, ColorStateList.valueOf(
                    MaterialColors.getColor(mMicIcon, iconAttr)));
        }

        updatePillGlyph();
    }

    private void updatePillGlyph() {
        if (mIsDestroyed || mBubbleIcon == null) return;

        if (mPillConfirmShowing) return;
        boolean cardOpen = mPanelRoot != null
                && mPanelRoot.getVisibility() == View.VISIBLE;
        OverlayPillPolicy.Glyph glyph = OverlayPillPolicy.glyph(
                mIsRecording,
                mResultPending,
                !cardOpen && mTranscribedResult != null,
                !FloatingDictationAccessibilityService.isEnabled());
        boolean busy = glyph == OverlayPillPolicy.Glyph.BUSY;
        if (mBubbleProgress != null) {
            mBubbleProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        }
        mBubbleIcon.setVisibility(busy ? View.GONE : View.VISIBLE);
        if (mBubbleWaveform != null) {
            mBubbleWaveform.setVisibility(busy || mIsResting
                    ? View.GONE : View.VISIBLE);
        }
        if (!busy) {
            int iconRes;
            int tintAttr;
            switch (glyph) {
                case PASTE:
                    iconRes = R.drawable.ic_content_paste;
                    tintAttr = com.google.android.material.R.attr.colorOnPrimary;
                    break;
                case WARNING:
                    iconRes = R.drawable.ic_error;
                    tintAttr = androidx.appcompat.R.attr.colorError;
                    break;
                case MIC:
                default:
                    iconRes = AudioDeviceManager.shouldShowHeadsetIcon(this)
                            ? R.drawable.ic_headset : R.drawable.ic_mic;
                    tintAttr = com.google.android.material.R.attr.colorOnPrimary;
                    break;
            }
            mBubbleIcon.setImageResource(iconRes);
            ImageViewCompat.setImageTintList(mBubbleIcon, ColorStateList.valueOf(
                    MaterialColors.getColor(mBubbleIcon, tintAttr)));
        }
        updatePillDescription(glyph);
    }

    private void updatePillDescription(OverlayPillPolicy.Glyph glyph) {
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
        if (mHintText != null && !mIsRecording && !mResultPending
                && mTranscribedResult == null) {
            mHintText.setText(idleHintRes());
        }
        applyScopeVisibility();
    }

    @StringRes
    private int idleHintRes() {
        return FloatingDictationAccessibilityService.isEnabled()
                ? R.string.floating_hint_tap_or_hold
                : R.string.floating_hint_no_accessibility;
    }

    private void reapplyTheme() {
        if (mIsDestroyed || mOverlayView == null || mWindowManager == null) return;

        boolean isPanelVisible = (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE);
        CharSequence statusText = (mStatusText != null) ? mStatusText.getText() : null;
        int progressVis = (mProgress != null) ? mProgress.getVisibility() : View.GONE;
        boolean ppChecked = (mPpToggle != null) ? mPpToggle.isChecked() : false;
        int cancelVis = (mCancelButton != null) ? mCancelButton.getVisibility() : View.GONE;
        CharSequence hintText = (mHintText != null) ? mHintText.getText() : null;
        CharSequence partialText = (mPartialText != null) ? mPartialText.getText() : null;
        int partialScrollVis = (mPartialScroll != null) ? mPartialScroll.getVisibility() : View.GONE;
        int recordRowVis = (mRecordRow != null) ? mRecordRow.getVisibility() : View.VISIBLE;
        boolean isRecordCircleVis = (mRecordCircle != null && mRecordCircle.getVisibility() == View.VISIBLE);
        boolean isInsertVis = (mInsertButton != null && mInsertButton.getVisibility() == View.VISIBLE);
        boolean isActionStripVis = (mActionStrip != null
                && mActionStrip.getVisibility() == View.VISIBLE);
        float currentAlpha = mOverlayView.getAlpha();
        int currentX = mParams.x;
        int currentY = mParams.y;
        boolean wasResting = mIsResting;
        boolean wasScopeHidden = mScopeHidden;

        cancelInactivityTimer();
        cancelAnimators();

        try {
            if (mOverlayView.isAttachedToWindow()) {
                mWindowManager.removeView(mOverlayView);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to remove view during reapplyTheme", t);
        }

        Context night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this));
        mViewIsNight = ThemePrefs.isNight(night);
        Context themed = new android.view.ContextThemeWrapper(night, R.style.AppTheme);

        mOverlayView = LayoutInflater.from(themed).inflate(R.layout.overlay_floating_dictation, null);

        mBubbleRoot = mOverlayView.findViewById(R.id.floating_bubble_root);
        mBubbleContent = mOverlayView.findViewById(R.id.floating_bubble_content);
        mBubbleWaveform = mOverlayView.findViewById(R.id.floating_bubble_waveform);
        mPanelWaveform = mOverlayView.findViewById(R.id.floating_panel_waveform);
        mStatusDot = mOverlayView.findViewById(R.id.floating_status_dot);
        mMoreButton = mOverlayView.findViewById(R.id.floating_more_button);
        mActionStrip = mOverlayView.findViewById(R.id.floating_action_strip);
        mPanelRoot = mOverlayView.findViewById(R.id.floating_panel_root);

        mStatusText = mOverlayView.findViewById(R.id.floating_status_text);
        mProgress = mOverlayView.findViewById(R.id.floating_progress);
        mPpToggle = mOverlayView.findViewById(R.id.floating_pp_toggle);
        mCancelButton = mOverlayView.findViewById(R.id.floating_cancel_button);
        mCloseButton = mOverlayView.findViewById(R.id.floating_close_button);
        mPartialScroll = mOverlayView.findViewById(R.id.floating_partial_scroll);
        mPartialText = mOverlayView.findViewById(R.id.floating_partial_text);

        mRecordRow = mOverlayView.findViewById(R.id.floating_record_row);
        mRecordCircle = mOverlayView.findViewById(R.id.floating_record_circle);
        mBubbleIcon = mOverlayView.findViewById(R.id.floating_bubble_icon);
        mMicIcon = mOverlayView.findViewById(R.id.floating_mic_icon);
        mInsertButton = mOverlayView.findViewById(R.id.floating_insert_button);
        mHintText = mOverlayView.findViewById(R.id.floating_hint);
        mStopButton = mOverlayView.findViewById(R.id.floating_stop_button);
        mBubbleProgress = mOverlayView.findViewById(R.id.floating_bubble_progress);

        if (mPanelRoot != null) {
            mPanelRoot.setVisibility(isPanelVisible ? View.VISIBLE : View.GONE);
        }
        if (mStatusText != null && statusText != null) {
            mStatusText.setText(statusText);
        }
        if (mProgress != null) {
            mProgress.setVisibility(progressVis);
        }
        if (mPpToggle != null) {
            mPpToggle.setChecked(ppChecked);
        }
        if (mCancelButton != null) {
            mCancelButton.setVisibility(cancelVis);
        }
        if (mHintText != null && hintText != null) {
            mHintText.setText(hintText);
        }
        if (mPartialText != null && partialText != null) {
            mPartialText.setText(partialText);
        }
        if (mPartialScroll != null) {
            mPartialScroll.setVisibility(partialScrollVis);
        }
        if (mRecordRow != null) {
            mRecordRow.setVisibility(recordRowVis);
        }
        if (mRecordCircle != null) {
            mRecordCircle.setVisibility(isRecordCircleVis ? View.VISIBLE : View.GONE);
        }
        if (mInsertButton != null) {
            mInsertButton.setVisibility(isInsertVis ? View.VISIBLE : View.GONE);
        }
        if (mActionStrip != null) {
            mActionStrip.setVisibility(isActionStripVis ? View.VISIBLE : View.GONE);
        }
        if (mMoreButton != null) {
            mMoreButton.setRotation(isActionStripVis ? 180f : 0f);
        }
        mOverlayView.setAlpha(currentAlpha);
        mParams.x = currentX;
        mParams.y = currentY;
        mIsResting = wasResting;
        if (wasResting) {
            applyRestingAppearance(mIsRestingLeft);
        }

        mScopeHidden = wasScopeHidden;
        if (mScopeHidden) {
            mOverlayView.setVisibility(View.GONE);
        }

        setupGestureAndListeners();
        applyOverlayIconTints();

        updateStopButtonVisibility();

        applyWindowBlur(isPanelVisible);

        try {
            mWindowManager.addView(mOverlayView, mParams);
            attachWindowInsetsListener();
        } catch (Throwable t) {
            Log.e(TAG, "Failed to add view during reapplyTheme", t);
        }

        scheduleInactivityTimer();
    }

    @Override
    public void onDestroy() {
        sIsRunning = false;
        mIsDestroyed = true;

        MarkerFileHelper.writeString(this, SNOOZE_MARKER, null);
        mCurrentSessionId++;
        mSessionDictationContext = DictationContext.EMPTY;
        FloatingDictationAccessibilityService.setFocusListener(null);
        FloatingDictationAccessibilityService.setCaretMoveListener(null);
        FloatingDictationAccessibilityService.setAvailabilityListener(null);
        cancelInactivityTimer();
        cancelAnimators();
        if (mBubbleRoot != null) {
            mBubbleRoot.animate().cancel();
            mBubbleRoot.removeCallbacks(null);
        }
        stopPulseAnimation();
        mMainHandler.removeCallbacksAndMessages(null);

        if (mOverlayView != null && !isAnchoredToField()) {
            saveBubblePosition();
        }
        if (mIsRecording || mResultPending) {
            mIsRecording = false;
            mResultPending = false;
            try { cancelRecording(); } catch (Throwable ignored) { }
            AudioDeviceManager.releaseMicrophone(this);
        }
        try { cleanupNative(); } catch (Throwable ignored) { }
        PostProcessor.cancelAllFor(this);
        if (mIsDismissTargetAttached && mWindowManager != null && mDismissTargetView != null) {
            try {
                if (mDismissTargetView.isAttachedToWindow()) {
                    mWindowManager.removeView(mDismissTargetView);
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed to remove dismiss target view on destroy", t);
            }
            mIsDismissTargetAttached = false;
        }
        if (mOverlayView != null && mWindowManager != null) {
            try {
                if (mOverlayView.isAttachedToWindow()) {
                    mWindowManager.removeView(mOverlayView);
                }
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
            if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) {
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
        int centerX = currentX + bubbleWidth / 2;
        if (centerX < screenWidth / 2) {
            return 0;
        } else {
            return Math.max(0, screenWidth - bubbleWidth);
        }
    }

    static int clampY(int y, int bubbleHeight, int screenHeight, int statusBarHeight) {
        int maxY = Math.max(0, screenHeight - bubbleHeight);
        int effectiveStatusBar = Math.min(statusBarHeight, maxY);
        return Math.max(effectiveStatusBar, Math.min(y, maxY));
    }

    static int calculateRestingX(boolean isLeft, int screenWidth, int restingWidth) {
        return isLeft ? 0 : Math.max(0, screenWidth - restingWidth);
    }

    static int calculateImeAvoidanceY(int currentY, int bubbleHeight, int screenHeight, int statusBarHeight, int imeHeight, int margin) {
        if (imeHeight <= 0) {
            return currentY;
        }
        int imeTop = screenHeight - imeHeight;
        int bubbleBottom = currentY + bubbleHeight;
        if (bubbleBottom > imeTop) {
            int targetY = imeTop - bubbleHeight - margin;
            return Math.max(statusBarHeight, targetY);
        }
        return currentY;
    }

    private void applyRestingAppearance(boolean isLeft) {
        mIsResting = true;
        mIsRestingLeft = isLeft;
        float density = getResources().getDisplayMetrics().density;
        int restingWidth = (int) (RESTING_PILL_WIDTH_DP * density);
        int restingHeight = (int) (48 * density);
        int iconSize = (int) (18 * density);

        if (mBubbleWaveform != null) {
            mBubbleWaveform.setVisibility(View.GONE);
        }

        if (mBubbleContent != null) {
            mBubbleContent.setPadding(0, 0, 0, 0);
        }
        if (mBubbleIcon != null) {
            ViewGroup.LayoutParams iconLp = mBubbleIcon.getLayoutParams();
            if (iconLp != null) {
                iconLp.width = iconSize;
                iconLp.height = iconSize;
                mBubbleIcon.setLayoutParams(iconLp);
            }
        }
        if (mBubbleRoot != null) {
            ViewGroup.LayoutParams rootLp = mBubbleRoot.getLayoutParams();
            if (rootLp != null) {
                rootLp.width = restingWidth;
                rootLp.height = restingHeight;
                mBubbleRoot.setLayoutParams(rootLp);
            }
            mBubbleRoot.setAlpha(1.0f);
        }
        if (mParams != null && mWindowManager != null && mOverlayView != null) {
            mParams.width = WindowManager.LayoutParams.WRAP_CONTENT;
            mParams.height = WindowManager.LayoutParams.WRAP_CONTENT;
            try {
                mWindowManager.updateViewLayout(mOverlayView, mParams);
            } catch (Throwable ignored) {}
        }

        updatePillGlyph();
    }

    private void applyPillAppearance() {
        mIsResting = false;
        float density = getResources().getDisplayMetrics().density;
        int pillPadding = (int) (14 * density);
        int normalRootHeight = (int) (48 * density);
        int normalIconSize = (int) (18 * density);

        if (mBubbleWaveform != null) {
            mBubbleWaveform.setVisibility(View.VISIBLE);
        }
        if (mBubbleContent != null) {
            mBubbleContent.setPadding(pillPadding, 0, pillPadding, 0);
        }
        if (mBubbleIcon != null) {
            mBubbleIcon.setTranslationX(0f);
            mBubbleIcon.setScaleX(1f);
            mBubbleIcon.setScaleY(1f);
            ViewGroup.LayoutParams iconLp = mBubbleIcon.getLayoutParams();
            if (iconLp != null) {
                iconLp.width = normalIconSize;
                iconLp.height = normalIconSize;
                mBubbleIcon.setLayoutParams(iconLp);
            }
        }
        if (mBubbleRoot != null) {
            ViewGroup.LayoutParams rootLp = mBubbleRoot.getLayoutParams();
            if (rootLp != null) {
                rootLp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                rootLp.height = normalRootHeight;
                mBubbleRoot.setLayoutParams(rootLp);
            }
            mBubbleRoot.setAlpha(1.0f);
        }
        if (mParams != null && mWindowManager != null && mOverlayView != null) {
            mParams.width = WindowManager.LayoutParams.WRAP_CONTENT;
            mParams.height = WindowManager.LayoutParams.WRAP_CONTENT;
            try {
                mWindowManager.updateViewLayout(mOverlayView, mParams);
            } catch (Throwable ignored) {}
        }

        updatePillGlyph();
    }

    private void handleImeVisibility(int imeHeight) {
        if (mIsDestroyed || mWindowManager == null || mOverlayView == null || mParams == null) return;
        if (Math.abs(mLastImeHeight - imeHeight) < 15 && (imeHeight == 0 || mLastImeHeight > 0)) return;
        boolean keyboardOpened = mLastImeHeight == 0 && imeHeight > 0;
        mLastImeHeight = imeHeight;
        if (keyboardOpened) {
            confirmFieldFocusOnKeyboardOpen();
        }

        boolean isPanelOpen = (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE);
        if (isPanelOpen) {
            keepPanelAboveBottom();
            return;
        }

        float density = getResources().getDisplayMetrics().density;
        int bubbleHeight = (mBubbleRoot != null && mBubbleRoot.getHeight() > 0)
                ? mBubbleRoot.getHeight() : (int) (48 * density);
        int screenHeight = getRealScreenHeight();
        int statusBar = systemBarInsets()[0];
        int margin = (int) (16 * density);

        if (imeHeight > 0) {
            int baseY = currentMoveTargetY();
            int targetY = calculateImeAvoidanceY(baseY, bubbleHeight, screenHeight, statusBar, imeHeight, margin);
            if (targetY != mParams.y) {
                if (mPreImeY < 0) {
                    mPreImeY = baseY;
                }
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
        mTextFieldFocused = true;
        mScopeStateKnown = true;
        leaveSnooze();
        cancelScopeHide();
        applyScopeVisibility();
        if (mIsResting) {
            leaveRestingState(false);
        }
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
        if (mIsDestroyed || mParams == null || mWindowManager == null
                || mOverlayView == null) return;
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
            if (mIsDestroyed || mWindowManager == null || mOverlayView == null
                    || mParams == null) return;
            float progress = (float) anim.getAnimatedValue();
            int x = Math.round(startX + (targetX - startX) * progress);
            int y = Math.round(startY + (targetY - startY) * progress);
            mParams.x = x;
            mParams.y = y;
            if (mPanelRoot == null || mPanelRoot.getVisibility() != View.VISIBLE) {
                mBubbleX = x;
                mBubbleY = y;
            }
            try {
                mWindowManager.updateViewLayout(mOverlayView, mParams);
            } catch (Throwable ignored) {}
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
                try {
                    mWindowManager.updateViewLayout(mOverlayView, mParams);
                } catch (Throwable ignored) {}
                if (onEnd != null) onEnd.run();
            }
        });
        mMoveAnimator.start();
    }

    private void scheduleInactivityTimer() {
        cancelInactivityTimer();
        if (mIsDestroyed || mIsRecording || mResultPending || mIsResting) return;

        if (mScopeHidden) return;
        if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) return;
        if (mMainHandler != null) {
            mMainHandler.postDelayed(mInactivityRunnable, INACTIVITY_REST_DELAY_MS);
        }
    }

    private void cancelInactivityTimer() {
        if (mMainHandler != null && mInactivityRunnable != null) {
            mMainHandler.removeCallbacks(mInactivityRunnable);
        }
    }

    private void cancelAnimators() {
        if (mSnapAnimator != null) {
            mSnapAnimator.cancel();
            mSnapAnimator = null;
        }
        if (mDockAnimator != null) {
            mDockAnimator.cancel();
            mDockAnimator = null;
        }
        cancelMoveAnimator();
    }

    private void cancelMoveAnimator() {
        if (mMoveAnimator != null) {
            mMoveAnimator.cancel();
            mMoveAnimator = null;
        }
        mMoveTargetValid = false;
    }

    private void snapToNearestEdge(Runnable onEnd) {
        if (mIsDestroyed || mWindowManager == null || mOverlayView == null || mParams == null) {
            return;
        }
        cancelAnimators();

        float density = getResources().getDisplayMetrics().density;
        int bubbleWidth = (mBubbleRoot != null && mBubbleRoot.getWidth() > 0)
                ? mBubbleRoot.getWidth() : measureBubbleWidth();
        int bubbleHeight = (mBubbleRoot != null && mBubbleRoot.getHeight() > 0)
                ? mBubbleRoot.getHeight() : (int) (48 * density);

        int screenWidth = getRealScreenWidth();
        int screenHeight = getRealScreenHeight();
        int statusBar = systemBarInsets()[0];
        int startX = mParams.x;
        int targetX = calculateNearestEdgeX(startX, bubbleWidth, screenWidth);
        int startY = mParams.y;
        int targetY = clampY(startY, bubbleHeight, screenHeight, statusBar);
        mParams.y = targetY;
        mBubbleY = targetY;

        if (startX == targetX) {
            mParams.x = targetX;
            mBubbleX = targetX;
            saveBubblePosition();
            try {
                mWindowManager.updateViewLayout(mOverlayView, mParams);
            } catch (Throwable t) {
                Log.w(TAG, "updateViewLayout failed in snapToNearestEdge", t);
            }
            if (onEnd != null) onEnd.run();
            scheduleInactivityTimer();
            return;
        }

        mSnapAnimator = ValueAnimator.ofInt(startX, targetX);
        mSnapAnimator.setDuration(300);
        mSnapAnimator.setInterpolator(new android.view.animation.OvershootInterpolator(0.8f));
        mSnapAnimator.addUpdateListener(animation -> {
            if (mIsDestroyed || mWindowManager == null || mOverlayView == null || mParams == null) {
                return;
            }
            int val = (int) animation.getAnimatedValue();
            mParams.x = val;
            mBubbleX = val;
            try {
                mWindowManager.updateViewLayout(mOverlayView, mParams);
            } catch (Throwable t) {
                Log.w(TAG, "updateViewLayout failed during snap animation", t);
            }
        });
        mSnapAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean mCanceled = false;

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                mCanceled = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (mIsDestroyed || mCanceled) return;
                mParams.x = targetX;
                mBubbleX = targetX;
                if (mBubbleRoot != null) {
                    try {
                        mBubbleRoot.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    } catch (Throwable ignored) {}
                }
                saveBubblePosition();
                if (onEnd != null) onEnd.run();
                scheduleInactivityTimer();
            }
        });
        mSnapAnimator.start();
    }

    private void enterRestingState() {
        if (mIsDestroyed || mIsRecording || mResultPending || mIsResting) return;
        if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) return;
        if (mWindowManager == null || mOverlayView == null || mParams == null) return;
        cancelInactivityTimer();

        if (!isAnchoredToField()) {
            int bubbleWidth = (mBubbleRoot != null && mBubbleRoot.getWidth() > 0)
                    ? mBubbleRoot.getWidth() : measureBubbleWidth();
            int edgeX = calculateNearestEdgeX(mParams.x, bubbleWidth, getRealScreenWidth());
            if (mParams.x != edgeX) {
                snapToNearestEdge(this::shrinkToRestingState);
                return;
            }
        }
        shrinkToRestingState();
    }

    private void shrinkToRestingState() {
        if (mIsDestroyed || mIsRecording || mResultPending || mIsResting) return;
        if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) return;
        if (mWindowManager == null || mOverlayView == null || mParams == null) return;
        cancelAnimators();

        float density = getResources().getDisplayMetrics().density;
        int bubbleWidth = (mBubbleRoot != null && mBubbleRoot.getWidth() > 0)
                ? mBubbleRoot.getWidth() : measureBubbleWidth();
        int screenWidth = getRealScreenWidth();
        int restingWidth = (int) (RESTING_PILL_WIDTH_DP * density);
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
        if (!anchored) {
            saveBubblePosition();
        }
    }

    private void leaveRestingState(boolean animateX) {
        cancelInactivityTimer();
        boolean wasResting = mIsResting;
        boolean wasRestingInPlace = mIsRestingInPlace;
        mIsRestingInPlace = false;
        applyPillAppearance();
        if (!wasResting) return;

        cancelAnimators();

        if (wasRestingInPlace) return;

        if (mIsDestroyed || mWindowManager == null || mOverlayView == null || mParams == null) return;

        float density = getResources().getDisplayMetrics().density;
        int bubbleWidth = (mBubbleRoot != null && mBubbleRoot.getWidth() > 0)
                ? mBubbleRoot.getWidth() : measureBubbleWidth();
        int screenWidth = getRealScreenWidth();

        int targetX = calculateNearestEdgeX(mParams.x, bubbleWidth, screenWidth);
        if (animateX && mParams.x != targetX) {
            int startX = mParams.x;
            mDockAnimator = ValueAnimator.ofInt(startX, targetX);
            mDockAnimator.setDuration(200);
            mDockAnimator.setInterpolator(new android.view.animation.DecelerateInterpolator());
            mDockAnimator.addUpdateListener(anim -> {
                if (mIsDestroyed || mWindowManager == null || mOverlayView == null || mParams == null) return;
                int xVal = (int) anim.getAnimatedValue();
                mParams.x = xVal;
                mBubbleX = xVal;
                try {
                    mWindowManager.updateViewLayout(mOverlayView, mParams);
                } catch (Throwable ignored) {}
            });
            mDockAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
                private boolean mCanceled = false;

                @Override
                public void onAnimationCancel(android.animation.Animator animation) {
                    mCanceled = true;
                }

                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    if (mIsDestroyed || mCanceled) return;
                    mParams.x = targetX;
                    mBubbleX = targetX;
                    saveBubblePosition();
                }
            });
            mDockAnimator.start();
        } else {
            mParams.x = targetX;
            mBubbleX = targetX;
            saveBubblePosition();
            try {
                mWindowManager.updateViewLayout(mOverlayView, mParams);
            } catch (Throwable ignored) {}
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

    public void onAutoStop(int sessionId) {
        if (sessionId != mCurrentSessionId) return;
        mMainHandler.post(() -> {
            if (sessionId != mCurrentSessionId || mIsDestroyed) return;
            if (mIsRecording) {
                stopRecordingSession();
            }
        });
    }

    public void onStatusUpdate(String status) {
        onStatusUpdate(status, mCurrentSessionId);
    }

    public void onStatusUpdate(String status, int sessionId) {
        if (sessionId != mCurrentSessionId) return;
        mMainHandler.post(() -> {
            if (sessionId != mCurrentSessionId || mIsDestroyed) return;
            mLastStatus = status != null ? status : "";
            if (mLastStatus.startsWith("Error")) {
                if (NativeSessionPolicy.shouldCancelOnTerminalError(
                        mLastStatus, mIsRecording, mResultPending)) {
                    mCurrentSessionId++;
                    try { cancelRecording(); } catch (Throwable ignored) { }
                }
                mResultPending = false;
                cancelSessionLimit();
                mHoldRecording = false;
                if (mIsRecording) {
                    mIsRecording = false;
                    AudioDeviceManager.releaseMicrophone(FloatingOverlayService.this);
                }
                stopPulseAnimation();
                applyOverlayIconTints();
                if (mCancelButton != null) mCancelButton.setVisibility(View.GONE);
                if (mProgress != null) mProgress.setVisibility(View.GONE);
                if (mHintText != null) mHintText.setText(idleHintRes());
                if (mStatusText != null) mStatusText.setText(mLastStatus);

                clearPartialText();
                scheduleInactivityTimer();
                applyScopeVisibility();
            }
        });
    }

    public void onAudioLevel(float level, int sessionId) {
        if (sessionId != mCurrentSessionId) return;
        mMainHandler.post(() -> {
            if (sessionId == mCurrentSessionId && !mIsDestroyed) {
                if (mBubbleWaveform != null) mBubbleWaveform.setLevel(level);
                if (mPanelWaveform != null) mPanelWaveform.setLevel(level);
            }
        });
    }

    public void onPartialText(String text, int sessionId) {
        if (sessionId != mCurrentSessionId) return;
        mMainHandler.post(() -> {
            if (sessionId != mCurrentSessionId || mIsDestroyed) return;
            if (mIsRecording && text != null && !text.trim().isEmpty()) {
                showBodyText(text, true);
            }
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

    public void onTextTranscribed(String text, int sessionId) {
        if (sessionId != mCurrentSessionId) return;
        mMainHandler.post(() -> {
            if (sessionId != mCurrentSessionId || mIsDestroyed) return;
            if (text == null || text.trim().isEmpty()) {
                mResultPending = false;
                mLastRawTranscript = null;
                mSessionDictationContext = DictationContext.EMPTY;
                if (mCancelButton != null) mCancelButton.setVisibility(View.GONE);
                if (mProgress != null) mProgress.setVisibility(View.GONE);
                if (mHintText != null) mHintText.setText(idleHintRes());
                if (mStatusText != null) mStatusText.setText(getString(R.string.floating_status_ready));

                clearPartialText();
                scheduleInactivityTimer();
                applyScopeVisibility();
                return;
            }

            mLastRawTranscript = text;
            final DictationContext dictationContext = mSessionDictationContext;
            SettingsManager settings = new SettingsManager(this);

            if (settings.isPostProcessSwitchedOn()) {
                mLastStatus = "Processing...";
                if (mStatusText != null) mStatusText.setText(getString(R.string.ime_refining));
                if (mProgress != null) mProgress.setVisibility(View.VISIBLE);
                if (mCancelButton != null) mCancelButton.setVisibility(View.VISIBLE);
                final int processingSessionId = sessionId;
                new PostProcessor(settings, mMainHandler,
                        () -> processingSessionId == mCurrentSessionId && !mIsDestroyed,
                        this)
                        .process(text, dictationContext, new PostProcessor.PostProcessCallback() {
                            @Override
                            public void onSuccess(String refinedText) {
                                if (processingSessionId != mCurrentSessionId) return;
                                String result = refinedText != null && !refinedText.trim().isEmpty()
                                        ? refinedText : text;
                                deliverFinalText(result);
                            }

                            @Override
                            public void onError(String error) {
                                if (processingSessionId != mCurrentSessionId) return;
                                deliverFinalText(text);
                            }
                        });
            } else {
                deliverFinalText(text);
            }
        });
    }
}
