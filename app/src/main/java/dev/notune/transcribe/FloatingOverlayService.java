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

/**
 * Foreground service managing the floating dictation bubble overlay (Whisperflow style).
 * Displays a draggable floating bubble icon on screen, which expands into a dictation control
 * panel for speech recognition, AI Fix post-processing toggle, real-time partial hypothesis display,
 * and direct insertion into active text fields via Accessibility.
 *
 * Crash-hardening (2026-08-12): the service must NEVER crash on startup. A crash here used to
 * produce a restart loop ("crash constantes"): with START_STICKY the system restarts a service
 * that crashed in onCreate, which crashed again. The two classic startup failures are
 * (a) startForeground() with the manifest's "microphone" FGS type while RECORD_AUDIO is not
 * granted (SecurityException), and (b) WindowManager.addView() while the overlay permission is
 * missing/revoked (BadTokenException/SecurityException). Both are now checked up-front and every
 * fallible setup step is wrapped, degrading to a graceful stopSelf() + guidance notification
 * instead of an uncaught exception.
 */
public class FloatingOverlayService extends Service {

    private static final String TAG = "FloatingOverlayService";
    private static final String CHANNEL_ID = "floating_dictation_channel";
    private static final int NOTIFICATION_ID = 404;
    private static final int SETUP_ERROR_NOTIFICATION_ID = 405;

    public static final String ACTION_START = "dev.notune.transcribe.action.START_FLOATING";
    public static final String ACTION_STOP = "dev.notune.transcribe.action.STOP_FLOATING";
    /** Re-evaluates the text-field scope after the user flips its switch. */
    public static final String ACTION_REFRESH_SCOPE =
            "dev.notune.transcribe.action.REFRESH_FLOATING_SCOPE";
    /** Brings a snoozed pill back on screen from the notification shade. */
    public static final String ACTION_SHOW =
            "dev.notune.transcribe.action.SHOW_FLOATING";

    // Marker file in filesDir() holding the bubble position as "x,y", so the
    // bubble comes back where the user left it across service restarts.
    private static final String BUBBLE_POS_MARKER = "floating_bubble_pos";

    // Marker file in filesDir() holding the epoch-millisecond deadline of a
    // snooze, so a service the system restarted (START_STICKY after a
    // low-memory kill) does not bring the control back over the screen the
    // user just cleared it from, and the pause still ends on its own after
    // OverlayPillPolicy.SNOOZE_MS. An explicit start, the notification's
    // Show action and a stopped service all drop it (see
    // hideForNow/leaveSnooze).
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

    // Subtle "listening" pulse on the record circles while a session is
    // active (same feel as the IME's pulsing mic glow). One reused animator.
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
    /**
     * Stop target in the card header. The live transcript takes the record
     * row's slot as soon as words arrive, so without it the card would have no
     * visible control that ends the session; see
     * {@link #updateStopButtonVisibility()}.
     */
    private ImageView mStopButton;

    /**
     * Owns the pill's post-delivery check glyph: a new delivery or a session
     * start replaces it, so only the reset of the current generation may put
     * the mic back.
     */
    private Runnable mPillConfirmResetRunnable;
    private int mPillConfirmGeneration;

    /**
     * True while the pill shows the delivery check glyph: the glyph derived
     * from the session state must not overwrite it halfway through the
     * confirmation.
     */
    private boolean mPillConfirmShowing = false;

    /**
     * Spinner in the collapsed pill while a transcript is refined, and its
     * substitute for the mic glyph (see {@link OverlayPillPolicy}): the card is
     * closed, so the pill is the only place where that state can show.
     */
    private ProgressBar mBubbleProgress;

    // Bubble position (window offset) kept while the panel is expanded, so the
    // bubble returns exactly where the user left it after collapsing.
    private int mBubbleX = 20;
    private int mBubbleY = 200;

    // Drag-to-hide target view overlay at bottom center of screen
    private View mDismissTargetView;
    private View mDismissCircle;
    private WindowManager.LayoutParams mDismissParams;
    private boolean mIsDismissTargetAttached = false;
    private boolean mIsHoveringDismiss = false;

    // Idle time before the pill shrinks to its compact resting state. The
    // resting state is a small icon-only pill that stays fully visible, not the
    // 14 dp edge handle it used to dock into: a sliver is hard to hit, and the
    // redesign exists to stop hiding the control.
    private static final long INACTIVITY_REST_DELAY_MS = 2500L;
    /**
     * Duration of a caret anchor slide. Short enough that the pill has caught
     * up before the user starts a dictation in the new field, long enough that
     * the eye can follow it across the screen instead of seeing a flicker.
     */
    private static final long ANCHOR_MOVE_MS = 200L;
    /**
     * How long a caret move waits before the anchor follows it. Typing emits
     * one selection change per keystroke, and each anchor costs a binder
     * round trip into the field plus a window relayout: this coalesces a burst
     * of keystrokes into one move without the pill lagging behind the cursor.
     */
    private static final long CARET_ANCHOR_DELAY_MS = 120L;
    /** Width of the compact resting pill (48 dp tall, icon only). */
    public static final int RESTING_PILL_WIDTH_DP = 56;
    /** Live transcript lines in the card body before it starts scrolling. */
    private static final int MAX_BODY_LINES = 6;
    /** How long the "Inserted" confirmation holds before the card fades out. */
    private static final long DELIVERY_CONFIRM_HOLD_MS = 700L;
    /** Fade-out of the card after the confirmation (brief S5: 180 ms). */
    private static final long DELIVERY_CONFIRM_FADE_MS = 180L;
    /**
     * How long the pill keeps its check glyph after a delivery that never
     * opened the card. Slightly longer than the card's confirmation because
     * there is no fade to carry the eye away from a 56 dp control.
     */
    private static final long PILL_CONFIRM_HOLD_MS = 1100L;
    /**
     * Press-and-hold on the pill before it records push-to-talk. Below this
     * the gesture stays the tap that opens the card, so a quick tap never
     * leaves a recording running behind the user's finger.
     */
    private static final long HOLD_TO_TALK_DELAY_MS = 200L;
    /** How long the last-minute warning holds the header before "Listening…". */
    private static final long SESSION_WARNING_DISPLAY_MS = 4000L;
    /** Cross-window blur radius behind the expanded card (API 31+). */
    private static final int BLUR_BEHIND_RADIUS_DP = 24;
    /** Card surface alpha while the platform is blurring behind it. */
    private static final int CARD_ALPHA_WITH_BLUR = 184;
    /** Card surface alpha when the platform cannot blur (~88 % scrim). */
    private static final int CARD_ALPHA_SCRIM = 224;
    private ValueAnimator mSnapAnimator;
    private ValueAnimator mDockAnimator;
    /**
     * The one animator that moves the pill on both axes (caret anchor, IME
     * avoidance). A single animator owns the position: two of them writing
     * {@link #mParams} at once would fight over x and y.
     */
    private ValueAnimator mMoveAnimator;
    /** Where a running move is headed, i.e. the pill's real target x. */
    private int mMoveTargetX;
    /** Where a running move is headed, i.e. the pill's real target y. */
    private int mMoveTargetY;
    /** True while {@link #mMoveTargetX} / {@link #mMoveTargetY} are a target. */
    private boolean mMoveTargetValid = false;
    private boolean mIsResting = false;
    private boolean mIsRestingLeft = false;
    /**
     * The compact pill is resting where it was anchored, next to the caret,
     * instead of docked to an edge: expanding or dragging it must then not
     * slide it away from the field it serves.
     */
    private boolean mIsRestingInPlace = false;
    private int mPreImeY = -1;
    private int mLastImeHeight = 0;

    /** A finger is down and may still turn into a push-to-talk hold. */
    private boolean mHoldArmed = false;
    /** This recording was started by holding the pill, so the release submits. */
    private boolean mHoldRecording = false;
    private final Runnable mHoldStartRunnable = this::beginHoldRecording;
    /** Five-minute session ceiling; see {@link DictationSessionLimit}. */
    private final Runnable mSessionWarningRunnable = this::showSessionLimitWarning;
    private final Runnable mSessionStopRunnable = this::stopAtSessionLimit;
    private final Runnable mSessionWarningClearRunnable = this::clearSessionLimitWarning;
    /**
     * How long a touch on the control holds the scope back. The pill is small
     * and a finger takes a moment to reach it: the scope must never fade it
     * away from under that finger.
     */
    private static final long SCOPE_TOUCH_HOLD_MS = 2500L;
    private long mScopeHoldUntil = 0L;
    private final Runnable mScopeHoldRecheckRunnable = this::applyScopeVisibility;
    private static volatile boolean sIsRunning = false;

    // Text-field scope (see OverlayScopePolicy): the pill is only on screen
    // while another app's text field has input focus. Kept as a visibility
    // change on the attached window, never as a service stop, so appearing
    // again is instant and a session is never interrupted.
    private static final long SCOPE_HIDE_DELAY_MS = OverlayScopePolicy.HIDE_DELAY_MS;
    /**
     * How long the pill takes to fade when the scope shows or hides it. Short
     * enough to feel immediate, long enough that the pill does not pop in and
     * out when the user moves between fields.
     */
    private static final long SCOPE_FADE_MS = 160L;
    private final Runnable mScopeHideRunnable = this::applyScopeVisibility;
    /** Re-reads the caret after a burst of selection changes; see {@link #onCaretMoved()}. */
    private final Runnable mCaretAnchorRunnable = this::anchorToCaret;
    private boolean mScopeHidden = false;
    private boolean mTextFieldFocused = false;
    private boolean mScopeStateKnown = false;
    /** The start-up focus read is retried once; see {@link #seedScopeFromCurrentFocus}. */
    private boolean mScopeSeedRetried = false;

    /**
     * The user dragged the pill onto the hide target: the control is off screen
     * for now, but the service keeps running, so a text field (or the
     * notification's Show action) brings it straight back without asking for
     * the overlay permission again. Deliberately not a stop; stopping is the
     * notification's Stop action.
     */
    private boolean mSnoozed = false;

    public static boolean isRunning() {
        return sIsRunning;
    }

    private final Runnable mInactivityRunnable = this::enterRestingState;
    /** Ends a snooze on its own once the fixed window has passed. */
    private final Runnable mSnoozeReturnRunnable = this::leaveSnooze;
    /** Collapses the card once the "Inserted" confirmation has been shown. */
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
        // "Not now" outlives the process: a service the system restarts has
        // to come back the way the user left it instead of dropping the pill
        // on top of the app they were reading, and it ends by itself once the
        // fixed window has passed (see OverlayPillPolicy.snoozeRemaining).
        mSnoozed = restoreSnooze();

        // The manifest declares foregroundServiceType="microphone", so
        // startForeground() REQUIRES RECORD_AUDIO on API 31+. Without the
        // check below, startForeground() throws SecurityException, onCreate
        // crashes, and START_STICKY restarts the service into a crash loop.
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "RECORD_AUDIO not granted; refusing to start floating service");
            notifySetupError(
                    getString(R.string.floating_service_name),
                    getString(R.string.floating_need_mic_body));
            stopSelf();
            return;
        }

        // addView() on a TYPE_APPLICATION_OVERLAY window throws
        // BadTokenException/SecurityException without the overlay permission.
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
            // A dead native bridge means every later recording call would throw
            // UnsatisfiedLinkError mid-use. Fail fast and gracefully instead of
            // running a service that can only crash later.
            Log.e(TAG, "Error in initNative", t);
            notifySetupError(
                    getString(R.string.floating_service_name),
                    getString(R.string.floating_start_failed_body));
            stopSelf();
            return;
        }

        try {
            createNotificationChannel();
            // ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE only exists from API 30
            // (R): on API 26-29 the two-arg startForeground() is the correct call
            // (the microphone FGS type is not defined on those releases). Passing
            // the type bit to an API-29 platform would not match the manifest's
            // declared type mask and can throw IllegalArgumentException.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIFICATION_ID, buildNotification());
            }
        } catch (Throwable t) {
            // SecurityException (FGS type enforcement), MissingForegroundServiceTypeException,
            // or any other unexpected failure must never crash the process into a restart loop.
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
            // WindowManager.addView() failing (e.g. permission revoked between the check and
            // the add) is a setup failure, not a crash.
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
        // "Stop" action lets the user dismiss the floating bubble from the
        // notification shade without opening the app.
        Intent stopIntent = new Intent(this, FloatingOverlayService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                this,
                2,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        // Tapping the notification, and the "Show" action while the pill is
        // snoozed, ask for the control back. A snoozed pill is hidden on
        // purpose, so the shade is the one place that can always undo it, even
        // on a screen no text field is focused on.
        Intent showIntent = new Intent(this, FloatingOverlayService.class);
        showIntent.setAction(ACTION_SHOW);
        PendingIntent showPi = PendingIntent.getService(
                this,
                3,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.floating_service_name))
                // While snoozed the notification is the only surface left, so
                // it says how to get the pill back instead of repeating the
                // generic service description.
                .setContentText(getString(mSnoozed
                        ? R.string.floating_notification_hidden_body
                        : R.string.floating_service_description))
                .setSmallIcon(R.drawable.ic_mic)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setContentIntent(showPi);
        // App-owned glyph instead of a framework drawable: Android's framework
        // icons are not themed, are not guaranteed to exist across OEM builds,
        // and make the notification look like a system message rather than a
        // product one.
        if (mSnoozed) {
            builder.addAction(R.drawable.ic_mic,
                    getString(R.string.floating_notification_show), showPi);
        }
        return builder.addAction(R.drawable.ic_close,
                        getString(R.string.floating_notification_stop), stopPi)
                .build();
    }

    /**
     * Rebuilds the ongoing notification after the snooze state changed, so the
     * shade offers how to bring the pill back (and stops offering an action
     * that no longer applies). Never throws: a notification update failure
     * must not take the overlay down with it.
     */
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

    /**
     * Shows a non-foreground guidance notification when the service cannot start
     * (missing permission, overlay attach failure). Tapping it reopens the main
     * activity so the user can grant what is missing. Never throws.
     */
    /**
     * Posts the "this service could not start" notification.
     *
     * <p>The title is passed in rather than hard-coded to the service name: the
     * overlay-permission failure is a case where the *reason* is the actionable
     * part, and a bare service name gives the user nothing to act on.
     */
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
        // Root = null on purpose (lint's InflateParams suggestion does not apply):
        // this view is attached by WindowManager, which is not a ViewGroup. Its
        // WindowManager.LayoutParams are built explicitly below, so the root
        // layout's own layout_* attributes are intentionally ignored.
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
        // A saved position at an edge means the overlay was last left resting
        // there, so it comes back in the compact state instead of full size.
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
        // Accessibility access can be revoked (or granted) while this window
        // stays on screen, and that is not a focus event: without this the
        // pill would keep promising to insert text it can only copy.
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

    /**
     * Puts the scope in the state the screen is in right now instead of
     * waiting for the next focus change: a pill switched on from our settings
     * must not hang over the home screen until the user happens to tap a
     * field. When the focus cannot be read yet (the accessibility service
     * connects a moment later) the read is retried once, and the service
     * reports the field as soon as it is up.
     */
    private void seedScopeFromCurrentFocus() {
        Boolean fieldFocused = FloatingDictationAccessibilityService.probeInputFieldFocused();
        if (fieldFocused == null && !mScopeSeedRetried && mMainHandler != null) {
            // The accessibility service can connect a moment after the window
            // appears, with no window list to read yet. Ask once more shortly
            // after instead of waiting for the next focus change.
            mScopeSeedRetried = true;
            mMainHandler.postDelayed(this::seedScopeFromCurrentFocus, 700L);
            return;
        }
        if (fieldFocused != null) {
            mTextFieldFocused = fieldFocused;
        }
        mScopeStateKnown = true;
        // Applied at once rather than faded: the window was just added, and a
        // fade-out on the first frame would flash the pill before it leaves.
        applyScopeVisibility(false);
        if (mTextFieldFocused) {
            // The service starts while a field is already focused: the pill
            // belongs next to that field's caret, not at the saved spot.
            anchorToCaret();
        }
    }

    /**
     * A text field in another app gained or lost input focus. This one
     * callback drives two things: the pill lifts above the keyboard, and the
     * text-field scope shows or hides the bubble (see
     * {@link OverlayScopePolicy}).
     */
    private void onTextFieldFocusChanged(boolean focused) {
        mTextFieldFocused = focused;
        mScopeStateKnown = true;
        if (focused) {
            // A field is where the control is wanted: a snooze asked for
            // exactly that moment, so it ends here.
            leaveSnooze();
            cancelScopeHide();
            applyScopeVisibility();
            if (mIsResting && isAnchoredToField()) {
                // A new field is a fresh dictation: the compact pill comes
                // back to full size, and the anchor then moves it next to
                // the new caret instead of leaving it where the previous
                // field's caret was.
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
        // With the field scope off the pill stays on screen: it slides back to
        // the spot the user placed it at instead of hovering where this
        // field's caret happened to be.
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

    /**
     * Delays the hide after the field lost focus: several apps tear the field
     * down and rebuild it when the keyboard opens (the window switches first
     * and the field reports focus a moment later), so hiding on the first
     * event would flicker the pill away exactly when the user starts typing.
     */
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

    /** True while dictating or handing the result off: the bubble must stay. */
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
            // A settings read must never strand or hide the control: fall
            // back to the previous always-visible behaviour.
            return false;
        }
    }

    /**
     * Applies the current decision right away (no debounce): when the field
     * gains focus, when a session ends, when the user flips the switch and
     * after a theme reapply.
     */
    private void applyScopeVisibility() {
        applyScopeVisibility(true);
    }

    /**
     * Applies the current decision right away.
     *
     * @param animate whether the change fades; the first decision after the
     *                window is added is applied at once so the pill does not
     *                flash before it leaves the screen
     */
    private void applyScopeVisibility(boolean animate) {
        if (mIsDestroyed || mOverlayView == null) return;
        boolean show = !OverlayScopePolicy.shouldHideForSnooze(mSnoozed, isSessionActive())
                && OverlayScopePolicy.shouldShow(
                isFieldScopeEnabled(),
                FloatingDictationAccessibilityService.isEnabled(),
                mScopeStateKnown,
                isSessionActive(),
                // The keyboard is up: the user is typing into the field it
                // serves, so the control is wanted even when the field's own
                // focus event has not arrived (some apps report the toolbar
                // instead) or has already been dropped. The inset listener
                // keeps this fresh while the window is on screen, and the
                // value is only consulted to decide whether to show.
                mTextFieldFocused || mLastImeHeight > 0);
        if (!show && isScopeHoldActive()) {
            // A finger is on (or just left) the control: wait for the hold to
            // expire instead of taking the pill away as the user reaches for
            // it, and re-decide then.
            scheduleScopeHoldRecheck();
            return;
        }
        setScopeVisible(show, animate);
    }

    /** The user touched the control: keep it on screen while the finger is there. */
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

    /**
     * Shows or hides the overlay window without touching the session. Hiding
     * is a visibility change on the attached window, not a service stop: the
     * foreground service keeps running so the pill reappears instantly, and an
     * active session never hides (see {@link #isSessionActive()}).
     */
    private void setScopeVisible(boolean visible, boolean animate) {
        if (mIsDestroyed || mOverlayView == null) return;
        if (visible == !mScopeHidden) return;
        // A fade in either direction may still be running (the user moved
        // straight from one field into another): restart from the state the
        // window is actually in instead of stacking animations.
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

    /**
     * Ends a scope fade-out: the window leaves the screen but the service and
     * the attached view stay, so the pill can come back without a window add.
     * The alpha is restored so the next appearance fades in rather than
     * popping back at full opacity.
     */
    private void finishScopeHide() {
        if (mIsDestroyed || mOverlayView == null) return;
        // The field came back while the fade ran; the show path already
        // cancelled this animation.
        if (!mScopeHidden) {
            mOverlayView.setAlpha(1f);
            return;
        }
        mOverlayView.setVisibility(View.GONE);
        mOverlayView.setAlpha(1f);
    }

    /**
     * True while a usable field holds input focus: the pill then follows that
     * field's caret instead of the position it was saved at.
     *
     * <p>The field scope and the anchor answer different questions. The scope
     * decides *whether* the pill is on screen (it fades it out over the home
     * screen and brings it back on the next field), while the anchor decides
     * *where* the pill sits. A control that belongs next to the caret while
     * the scope is on belongs there with the scope off too: that mode only
     * keeps the pill visible over every app as well, and it must not turn a
     * dictation control into a widget that has to be hunted for after each
     * focus change. With the scope off the pill therefore still follows the
     * caret, and {@link #returnToSavedSpot()} brings it back to the spot the
     * user chose once no field is focused.
     */
    private boolean isAnchoredToField() {
        return mTextFieldFocused;
    }

    /**
     * Puts the pill next to the caret of the focused field instead of at the
     * saved screen position.
     *
     * <p>A fixed spot is where a desktop widget lives, not a dictation
     * control: after a focus change the pill can be far from the field it
     * serves, and the user has to find it before every session. The pill
     * therefore hangs from the caret's line (see {@link OverlayAnchorPolicy}),
     * the same way Wispr Flow's control does, and comes back there the next
     * time a field is focused. A drag still wins until the next focus change,
     * because moving the control by hand is an explicit request for that spot.
     *
     * <p>Skipped while the pill is resting (the compact pill is deliberately
     * small and out of the way) and while the card is open (the card has its
     * own placement).
     *
     * <p>The move is a slide, not a jump: a teleport between two fields
     * reads as a flicker, and the eye loses the control it was just using.
     *
     * @return true when the pill was handed to the field's caret (the move
     *     is either already there or started), and false when nothing was
     *     anchored: no focused field, no readable caret, or the card is open
     *     with its own placement
     */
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
        // The IME that is about to open must not "restore" the old spot: the
        // pre-IME position belongs to the anchored one, not to where the pill
        // was before the field took focus.
        mPreImeY = -1;
        // A snap or an IME animation from the previous field is cancelled by
        // the move itself, so the anchor replaces it instead of stacking on
        // top of it.
        animateMoveTo(offsets[0], offsets[1], null);
        return true;
    }

    /**
     * The caret moved inside the field that has focus (a keystroke, an arrow
     * key, a tap), so the pill belongs next to the new position instead of
     * where the caret was when the field took focus.
     *
     * <p>Coalesced through {@link #CARET_ANCHOR_DELAY_MS}: a burst of
     * keystrokes becomes one move, and the pill still trails the cursor
     * closely enough to read as attached to it. Skipped while recording and
     * while a result is pending (the pill is a target under the user's finger
     * or the card's anchor), while the card is open (it has its own
     * placement) and while the pill is resting (the compact pill is out of the
     * way on purpose); {@link #anchorToCaret()} applies the rest of the
     * rules.
     */
    private void onCaretMoved() {
        if (mIsDestroyed || mMainHandler == null) return;
        if (!isAnchoredToField()) return;
        if (mIsRecording || mResultPending) return;
        if (mIsResting) return;
        mMainHandler.removeCallbacks(mCaretAnchorRunnable);
        mMainHandler.postDelayed(mCaretAnchorRunnable, CARET_ANCHOR_DELAY_MS);
    }

    /**
     * Slides the pill back to the spot the user put it at once no field holds
     * focus.
     *
     * <p>With the field scope off the pill is on screen over every app, so
     * leaving a field cannot leave the control hovering wherever that field's
     * caret happened to be: the saved spot is the one the user chose, and it
     * is the one {@link #loadBubblePosition()} restores at start-up. With the
     * scope on the pill is fading out instead and there is nothing to return
     * to.
     */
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
        // Drag bubble vs tap to toggle panel.
        // Dragging displays a hide target ("X") at the bottom of the screen.
        // Releasing the bubble over it hides the pill for now (see
        // hideForNow): the service keeps running and the next text field, the
        // field-scope switch or the notification brings it back. Stopping the
        // overlay is the notification's Stop action.
        // Holding the pill is push-to-talk; a drag owns the gesture instead.
        mBubbleRoot.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float initialTouchX, initialTouchY;
            private boolean isClick = false;
            private boolean mHasStartedDrag = false;
            private boolean mWasRestingOnDown = false;
            /** The pill was resting next to the caret, not against an edge. */
            private boolean mWasRestingInPlaceOnDown = false;
            /** Session id when the finger went down, to spot a session that
             *  already ran and ended inside the same gesture (auto-stop, cap). */
            private int mSessionIdOnDown = 0;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                // The service may be torn down while a drag gesture is in flight;
                // never touch the window manager after destruction.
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
                        // Holding the pill is push-to-talk; the arm is dropped
                        // the moment the gesture becomes a drag or a release.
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
                            // Dragging owns the gesture: a hold must not start
                            // recording halfway through a reposition.
                            cancelHoldToTalk();
                            mPreImeY = -1;
                            leaveRestingState(false);
                            if (mWasRestingOnDown && !mWasRestingInPlaceOnDown) {
                                // A pill resting against an edge is pulled
                                // back to that edge before the drag, because
                                // the compact pill only covered its inner
                                // half. One that rested next to the caret
                                // keeps its offset instead: jumping it to
                                // an edge would teleport it under the
                                // finger that is dragging it.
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
                            // Keep the bubble position in sync for the panel expand/collapse
                            // window resize (dragging only happens on the bubble itself).
                            mBubbleX = mParams.x;
                            mBubbleY = mParams.y;
                            if (mWindowManager != null && mOverlayView != null) {
                                try {
                                    mWindowManager.updateViewLayout(mOverlayView, mParams);
                                } catch (Throwable t) {
                                    // View may already be detached (service stopping); ignore.
                                    Log.w(TAG, "updateViewLayout failed during drag", t);
                                }
                            }
                            updateDismissTargetHover(event.getRawX(), event.getRawY());
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        // Report the tap as a click: this custom onTouch handler
                        // replaces the framework's click dispatch, so without
                        // this an accessibility service receives no click event
                        // from the bubble (ClickableViewAccessibility).
                        v.performClick();
                        // The finger left the pill: a hold that never armed is
                        // cancelled, and a push-to-talk recording is submitted
                        // right here instead of waiting for a second tap.
                        cancelHoldToTalk();
                        boolean wasHoldRecording = mHoldRecording;
                        if (wasHoldRecording) finishHoldRecording();
                        // A push-to-talk session may also have ended on its own
                        // inside this gesture (silence auto-stop, five-minute
                        // cap). The release must then neither submit again nor
                        // start a fresh session from the resting pill.
                        boolean sessionRanDuringGesture =
                                mCurrentSessionId != mSessionIdOnDown;
                        boolean dismissRequested = mIsHoveringDismiss;
                        hideDismissTarget();
                        if (dismissRequested) {
                            hideForNow();
                        } else if (wasHoldRecording) {
                            snapToNearestEdge(null);
                        } else if (isClick) {
                            // The tap is answered from the state, never
                            // swallowed: a transcript in flight opens the
                            // card that shows it, and a transcript on the
                            // clipboard is pasted from the pill (see
                            // OverlayPillPolicy and retryPillPaste).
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
            // Starts disabled and off: whether AI fix is on *and usable* comes from
            // an ordered credential read on the lane (syncPostProcessToggle), never
            // from storage or AndroidKeyStore I/O on this (UI) thread.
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
                // Turning it on needs a usable credential: ask the lane, then
                // persist only if the answer is yes.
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

        // The card body does NOT stop the session on tap: Wispr Flow's bubble
        // body never stops either, and the header's 48 dp stop control is the
        // one stop surface while the transcript streams. The body therefore
        // stays readable and selectable without ending the session.

        // Long-press copies the finished transcript: the fallback when neither
        // accessibility insertion nor the Insert button can deliver it.
        if (mPartialText != null) {
            mPartialText.setOnLongClickListener(v -> {
                String text = mTranscribedResult;
                if (text == null || text.trim().isEmpty()) return false;
                return copyTranscriptToClipboard(text);
            });
        }

        // While words stream in they replace the record row, so the header's
        // stop control is the one tap target that ends the session without
        // having to guess that the transcript itself stops it.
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
        // Root = null on purpose; see setupOverlayView().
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
                // The colour change already marks the hover; the scale transform
                // is skipped like every other one under touch exploration.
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

    /**
     * A tap on the resting pill, which is the one-tap way into a new session.
     *
     * <p>The tap is answered from the session state, never swallowed: a
     * transcript that is still in flight opens the card that shows it (spinner
     * and Cancel) instead of starting a session over it, and a transcript on
     * the clipboard is pasted instead (see {@link #retryPillPaste()}).
     */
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

    /**
     * A tap on the full pill while the card is closed: the ordinary
     * expand/collapse, answered from the same state as
     * {@link #onRestingPillTap()}.
     */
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
        // The card's header opens on the state the card is actually in. The
        // idle placeholder talks about the bubble, which this card replaces
        // while it is open, and a leftover "Inserted" / error line from the
        // previous session would read as if it had just happened.
        if (!mIsRecording && !mResultPending && mTranscribedResult == null
                && mStatusText != null) {
            mStatusText.setText(R.string.floating_status_ready);
        }
        // Open with the minimal card: the action strip only shows on demand.
        if (mActionStrip != null) mActionStrip.setVisibility(View.GONE);
        if (mMoreButton != null) mMoreButton.setRotation(0f);
        mBubbleRoot.setVisibility(View.GONE);
        mPanelRoot.setVisibility(View.VISIBLE);
        if (mPpToggle != null) {
            syncPostProcessToggle();
        }
        // Full-width panel, IME style: stretch the window to near-screen width
        // and anchor it below the status bar, centered horizontally.
        resizeWindow(true);
        // The card is open now, so the pill no longer carries the paste or the
        // warning: the state decides instead of a stale glyph.
        updatePillGlyph();
    }

    private void collapsePanel() {
        mPanelRoot.setVisibility(View.GONE);
        mBubbleRoot.setVisibility(View.VISIBLE);
        // Back to the small draggable pill at the saved position, then let it
        // settle into the compact resting state on its own: collapsing is what
        // used to leave the full pill on screen until the next gesture.
        clearPartialText();
        // The body just lost the transcript, so a result waiting for Insert is
        // no longer reachable: drop it, or it would keep the bubble pinned on
        // screen for the text-field scope (see isSessionActive).
        mTranscribedResult = null;
        if (mInsertButton != null) mInsertButton.setVisibility(View.GONE);
        resizeWindow(false);
        // Closing the card hands the pill back to the field it serves: the
        // card was parked at its own placement, so sliding the pill to an
        // edge would leave it away from the caret the delivered text just
        // moved. The edge snap stays the fallback for a collapse with no
        // field focused (or a clipboard fallback, which ends in a toast).
        // A pill on its way off the screen is not handed anywhere: sliding it
        // under a fade would only move a window nobody sees.
        if (!mSnoozed && !mScopeHidden && anchorToCaret()) {
            // The anchored pill has no edge to settle against, so it needs the
            // idle timer to shrink into the compact resting state here.
            scheduleInactivityTimer();
        } else {
            snapToNearestEdge(null);
        }
        // Closing the card ends the only reason the bubble had to stay
        // visible without a focused field.
        applyScopeVisibility();
        // The transcript that was waiting for Insert is gone with the card, so
        // the pill goes back to the glyph its state asks for.
        updatePillGlyph();
    }

    /**
     * Opens or closes the compact action strip behind the header chevron. The
     * window height stays wrap_content, so the card simply grows downward and
     * the window does not need to be re-anchored (re-anchoring would jump the
     * card back towards the pill's centre on every toggle). The chevron rotates
     * to show the state instead of swapping icons.
     */
    private void setActionStripExpanded(boolean expanded) {
        if (mActionStrip == null) return;
        mActionStrip.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (mMoreButton != null) {
            // Under touch exploration the chevron jumps to its final angle: the
            // rotation is decoration, and nothing may move under the reader's
            // finger.
            if (isTouchExplorationEnabled()) {
                mMoreButton.setRotation(expanded ? 180f : 0f);
            } else {
                mMoreButton.animate().rotation(expanded ? 180f : 0f).setDuration(200).start();
            }
        }
    }

    /**
     * Switches the overlay window between the small bubble (wrap content at the
     * dragged position) and the full-width dictation panel (near-screen width,
     * top-anchored). Only the width/gravity/offset change; height stays wrap.
     */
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

                // Cap the card instead of stretching it across a tablet or a
                // landscape phone: the transcript stays readable and the
                // overlay stops looking like an app window.
                int panelWidth = Math.min(screenWidth - margin * 2, (int) (420 * density));
                panelWidth = Math.max(panelWidth, (int) (280 * density));
                int panelHeight = measurePanelHeight(panelWidth);

                // Open the panel as close as possible to where the bubble is
                // instead of always pinning it under the status bar: the panel's
                // vertical center lines up with the bubble's center. The result
                // is clamped so the whole panel stays on screen.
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
            // Blur and surface translucency belong to the expanded card only;
            // the pill is a tonal primary surface and stays opaque.
            applyWindowBlur(expanded);
            mWindowManager.updateViewLayout(mOverlayView, mParams);
        } catch (Throwable t) {
            // Never crash on a cosmetic resize failure; the panel still shows
            // with its previous size.
            Log.w(TAG, "resizeWindow failed", t);
        }
    }

    /**
     * Background treatment for the expanded card: cross-window blur where the
     * platform supports it and the user has not turned it off, a translucent
     * scrim everywhere else. The pill never blurs — a blurred 48 dp primary
     * surface buys nothing for the GPU cost.
     *
     * <p>Guarded by {@link WindowManager#isCrossWindowBlurEnabled()} because
     * "supported" is not "on": blur can be disabled system-wide (accessibility
     * settings, battery saver, developer options), and requesting it in that
     * state leaves us with a translucent card over unblurred content.
     */
    private void applyWindowBlur(boolean expanded) {
        if (mParams == null) return;
        boolean blur = expanded && isCrossWindowBlurAvailable();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (blur) {
                float density = getResources().getDisplayMetrics().density;
                mParams.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                mParams.setBlurBehindRadius((int) (BLUR_BEHIND_RADIUS_DP * density));
                // Deliberately no setBlurAutoUpdate(false): that method is
                // @hide in the platform and absent from the public SDK, so
                // calling it does not compile (it failed the 1.0.5 unit-test
                // gate on compileDebugJavaWithJavac). The default auto-update
                // stays in effect; only the transcript redraws this window.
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

    /**
     * Sets the card surface opacity without swapping drawables: the theme's
     * surface role supplies the colour, and the drawable's own fill alpha gives
     * the translucency. 255 is the opaque Phase A look (and what the hidden
     * card keeps while collapsed).
     */
    private void applyCardSurfaceAlpha(int alpha) {
        if (mPanelRoot == null) return;
        Drawable background = mPanelRoot.getBackground();
        if (background == null) return;
        background.mutate().setAlpha(alpha);
    }

    /**
     * True while a screen reader is exploring by touch. Under that mode every
     * transform the brief lists (scale pulse, chevron rotation, fade) is
     * replaced by its resting state, so nothing moves under the reader's finger
     * and no information is carried only by an animation.
     */
    private boolean isTouchExplorationEnabled() {
        try {
            AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
            return am != null && am.isTouchExplorationEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Full-screen height in overlay coordinates. The overlay window uses
     * FLAG_LAYOUT_IN_SCREEN, so this includes status bar and nav bar areas.
     */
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

    /**
     * Measures the expanded panel at the target width so its height is known
     * before clamping the panel position on screen. Falls back to a safe
     * estimate if the view cannot be measured.
     */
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

    /**
     * Measures the collapsed pill at its natural size, so the saved position
     * and the drag bounds know how much of the screen it covers. Falls back to
     * a safe estimate when the view cannot be measured.
     */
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

    /**
     * Restores the bubble position saved in the marker file, clamped to the
     * current screen so a position saved on a different screen size (e.g.
     * after rotation) can never leave the bubble off-screen.
     */
    private void loadBubblePosition() {
        int[] spot = savedSpot();
        if (spot == null) return;
        mBubbleX = spot[0];
        mBubbleY = spot[1];
    }

    /**
     * The saved spot the user put the pill at, clamped to the current screen,
     * or {@code null} when nothing usable was saved.
     */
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
            // A position at either edge is a saved resting pill; anything else
            // is a full pill, clamped by its own real width because the old
            // square-bubble clamp (screen - handle) would let a wider pill come
            // back half off-screen after a rotation.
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

    /**
     * The status-bar (index 0) and navigation-bar (index 1) insets, in overlay
     * coordinates.
     *
     * <p>These come from real window insets, not from the platform's internal
     * {@code @android:dimen/status_bar_height} and
     * {@code @android:dimen/navigation_bar_height}. That approach was wrong in
     * three ways: those ids are not public API (absent on some OEM builds, which
     * is why the old code carried a {@code > 0} guard), resolving them is a
     * resource-reflection lookup that neither resource shrinking nor R8 can
     * verify, and on gesture navigation the reported navigation-bar height does
     * not match the inset the gesture area actually reserves — so the bubble and
     * the dismiss target could sit under the gesture pill on Android 11+.
     *
     * <p>API 30+ uses {@link WindowManager#getCurrentWindowMetrics()}, which is
     * the supported source and is already how this class resolves the real
     * screen size. API 26-29 reads the insets of the window the overlay is
     * attached to. Returning {@code {0, 0}} is the safe degradation: the overlay
     * then simply ignores the system bars, which is the pre-existing behaviour
     * when the internal resource was missing.
     */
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

    /**
     * Full-screen width in overlay coordinates (mirror of
     * {@link #getRealScreenHeight()}).
     */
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

    /**
     * Arms push-to-talk on the pill. The recording starts only if the finger is
     * still down after {@link #HOLD_TO_TALK_DELAY_MS}; a release before that
     * stays the tap that opens the card, and a drag cancels the arm.
     */
    private void armHoldToTalk() {
        if (mIsDestroyed || mIsRecording || mResultPending || mMainHandler == null) return;
        // Explore-by-touch reports a touch then a hover, not a hold: arming
        // here would record while the reader is only passing over the pill.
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

    /**
     * Starts the push-to-talk recording once the hold has lasted long enough.
     * The card stays closed on purpose: the pill already shows the waveform,
     * and opening a panel mid-sentence would cover the field being dictated
     * into. If accessibility cannot insert the result, the pill shows the
     * paste glyph instead of opening the card (see {@link #deliverFinalText}
     * and {@link #retryPillPaste()}).
     */
    private void beginHoldRecording() {
        if (!mHoldArmed || mIsDestroyed || mIsRecording || mResultPending) {
            mHoldArmed = false;
            return;
        }
        mHoldArmed = false;
        mHoldRecording = true;
        // No tick here: startRecordingSession() confirms the microphone only
        // once it is really open, so a hold that could not route an input
        // never buzzes for a session that does not exist.
        startRecordingSession();
    }

    /** Submits a push-to-talk recording when the finger leaves the pill. */
    private void finishHoldRecording() {
        if (!mHoldRecording) return;
        mHoldRecording = false;
        if (mIsRecording) {
            stopRecordingSession();
        }
    }

    /**
     * Starts the five-minute ceiling for this session. Scheduled only once the
     * recording is really running, so a microphone that could not be acquired
     * never leaves a cap armed against a session that does not exist.
     */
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

    /**
     * Last minute of a long dictation: the header says so instead of letting
     * the cap end the session without warning, and goes back to "Listening…"
     * once the message has been read.
     */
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

    /**
     * Submits at the cap through the ordinary stop path, so what the user
     * already said is transcribed and handed off instead of being dropped.
     */
    private void stopAtSessionLimit() {
        if (mIsDestroyed || !mIsRecording) return;
        mHoldRecording = false;
        stopRecordingSession();
    }

    /**
     * Confirms a session transition under the finger that caused it. Kept in
     * one place so tapping the pill, tapping the record row, holding the pill,
     * the silence auto-stop and the five-minute cap all feel the same.
     */
    private void tickBubble() {
        if (mBubbleRoot == null) return;
        try {
            mBubbleRoot.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        } catch (Throwable ignored) {}
    }

    private void startRecordingSession() {
        if (mResultPending) {
            // A transcript is still in flight (transcribing or refining), and
            // starting a session here would drop it without ever showing it
            // (see OverlayPillPolicy). The card shows it with its spinner
            // and Cancel, so the tap is answered instead of swallowed. The
            // check comes before anything else: a refused start must not
            // cancel the confirmation that is on screen.
            if (mPanelRoot == null || mPanelRoot.getVisibility() != View.VISIBLE) {
                expandPanel();
            }
            return;
        }
        cancelInactivityTimer();
        cancelDeliveryConfirmation();
        SettingsManager sm = new SettingsManager(this);
        if (!AudioDeviceManager.acquireMicrophone(this, sm.getMicMode())) {
            // Explicit "Bluetooth only" mode but no Bluetooth microphone could
            // be routed: keep the bubble idle and tell the user instead of
            // silently capturing from a device they excluded.
            mHoldRecording = false;
            leaveRestingState(false);
            if (mStatusText != null) mStatusText.setText(getString(R.string.mic_bluetooth_unavailable));
            return;
        }
        leaveRestingState(false);
        mIsRecording = true;
        // Opening the microphone gets the same tick as closing it, so a
        // session feels acknowledged at both ends under the finger. It runs
        // after the routing check: a failed acquire returns above and stays
        // silent instead of confirming a session that never started.
        tickBubble();
        mResultPending = false;
        mLastRawTranscript = null;
        mTranscribedResult = null;
        // Capture target field context right as recording starts so it reflects
        // the editor and selection before insertion (and survives focus changes
        // while ASR runs).
        mSessionDictationContext =
                FloatingDictationAccessibilityService.captureActiveContextSnapshot();
        try {
            setEphemeralContext(mSessionDictationContext.toEphemeralContextText());
        } catch (Throwable ignored) { }
        mInsertButton.setVisibility(View.GONE);
        // A new session starts with an empty body: the previous transcript
        // stays reachable in the field it was inserted into, not in the card.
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
        // The microphone closing is the one transition the user cannot see in
        // the field they are dictating into: confirm it under the finger that
        // stopped the session, exactly as startRecordingSession() does.
        tickBubble();
        leaveRestingState(false);
        mIsRecording = false;
        mResultPending = true;
        mStatusText.setText(getString(R.string.floating_status_transcribing));
        // The microphone is closed: the header's stop control goes with it and
        // the spinner takes the slot until the transcript is ready.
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

    /**
     * Breathing scale pulse on the record circle while listening, matching the
     * IME's live feel. Stopped on stop/cancel/error/destroy; always resets the
     * scale so a later session restarts from a clean state. The collapsed pill
     * is deliberately not scaled: a pill that breathes reads as a wobble, and its
     * waveform already carries the level.
     */
    private void startPulseAnimation() {
        stopPulseAnimation();
        // Skipped under touch exploration: a breathing control under the
        // reader's finger reads as jitter, and the waveform already carries the
        // level.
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

    /**
     * Hides the pill for now when the user drags it onto the hide target.
     * Deliberately not a stop: the drag means "not now", so the service keeps
     * running and the control comes back the moment a text field takes focus
     * (or from the notification's Show action) without asking for the overlay
     * permission again. Stopping is the notification's Stop action.
     */
    private void hideForNow() {
        if (mIsDestroyed) return;
        mSnoozed = true;
        // Persisted before the window goes: a snooze is a decision about the
        // screen, not about this process instance, and the deadline it holds
        // is what makes the pause end by itself after the fixed window.
        MarkerFileHelper.writeString(this, SNOOZE_MARKER,
                OverlayPillPolicy.snoozeMarker(System.currentTimeMillis()));
        scheduleSnoozeReturn(OverlayPillPolicy.SNOOZE_MS);
        // The gesture just ended on the hide target, so the hold that protects
        // a finger reaching for the pill does not apply here: without this the
        // hide would wait for that hold to expire and the pill would linger
        // after the user already dropped it.
        mScopeHoldUntil = 0L;
        // A window that is about to leave the screen has nothing to show a
        // session on, and leaving the microphone open behind the user's back is
        // worse than dropping the words they dragged the control away from.
        if (mIsRecording || mResultPending) {
            cancelCurrentTranscription();
        }
        if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) {
            collapsePanel();
        }
        applyScopeVisibility();
        // The shade is the only surface left, so it has to offer the way back
        // instead of the generic description.
        refreshNotification();
    }

    /**
     * Ends a snooze: a text field took focus, the user flipped the field-scope
     * switch, or asked for the pill from the notification. Does nothing when
     * the pill is not snoozed, so it is safe on every focus event.
     */
    private void leaveSnooze() {
        if (!mSnoozed) return;
        mSnoozed = false;
        if (mMainHandler != null) {
            mMainHandler.removeCallbacks(mSnoozeReturnRunnable);
        }
        MarkerFileHelper.writeString(this, SNOOZE_MARKER, null);
        refreshNotification();
        // The window was hidden when the snooze started, and the window that
        // comes back by itself has no focus event to lean on: without this
        // the pause would end with a pill nobody can see. The callers that
        // end a snooze explicitly re-apply the scope themselves, which is a
        // no-op once the window already matches.
        applyScopeVisibility();
    }

    /**
     * Reads the persisted snooze on start-up and restores only the time that
     * is left of the fixed window: a service the system restarted comes back
     * the way the user left it, and the pause still ends on its own instead
     * of waiting for the next focus change.
     */
    private boolean restoreSnooze() {
        String marker = MarkerFileHelper.readString(this, SNOOZE_MARKER, null);
        long remaining = OverlayPillPolicy.snoozeRemaining(
                marker, System.currentTimeMillis());
        if (remaining < 0L) return false;
        if (remaining == 0L) {
            // The window ran out while the process was gone: the marker is
            // stale and the pill is already due back.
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
            // Back to wrap content: the card body has to shrink with the text
            // it no longer shows, or the capped height would stay behind as
            // empty space.
            ViewGroup.LayoutParams lp = mPartialScroll.getLayoutParams();
            if (lp != null && lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                mPartialScroll.setLayoutParams(lp);
            }
        }
        // With no transcript in the body, the region falls back to the record
        // row: the two share one slot, so the card keeps a single height.
        if (mRecordRow != null) mRecordRow.setVisibility(View.VISIBLE);
        updateStopButtonVisibility();
    }

    /**
     * Empties the body region without falling back to the record row, used by
     * the "Inserted" confirmation: the card then shows nothing but its header.
     */
    private void hideBodyContent() {
        if (mPartialText != null) mPartialText.setText("");
        if (mPartialScroll != null) mPartialScroll.setVisibility(View.GONE);
        if (mRecordRow != null) mRecordRow.setVisibility(View.GONE);
        updateStopButtonVisibility();
    }

    /**
     * Decides the one stop target the card shows. Before the first word the
     * record row is the stop, while words are streaming the header carries the
     * stop, and outside a session neither is on screen. Derived from the live
     * state instead of being toggled per path, so no transition (stop, cancel,
     * error, delivery, theme reapply) can leave a stop over a closed session or
     * a session with no stop.
     */
    private void updateStopButtonVisibility() {
        if (mStopButton == null) return;
        boolean bodyShowsTranscript = mPartialScroll != null
                && mPartialScroll.getVisibility() == View.VISIBLE;
        mStopButton.setVisibility(mIsRecording && bodyShowsTranscript
                ? View.VISIBLE : View.GONE);
    }

    /**
     * Renders live text in the card body: the partials replace the old fixed
     * 56 dp two-line box, so the card itself is the transcript. The body grows
     * with the text up to {@link #MAX_BODY_LINES} lines and stays pinned to the
     * newest words, because the user is speaking and reading at the same time.
     *
     * @param pinToNewest scroll the body to its last line after the relayout;
     *     false for the final text, which reads from the start
     */
    private void showBodyText(String text, boolean pinToNewest) {
        if (mPartialText == null || mPartialScroll == null) return;
        // A GONE view has no width, so the first partial of a session measures
        // the body again once it has laid out.
        boolean needsLayout = mPartialScroll.getWidth() <= 0;
        mPartialText.setText(text);
        // The body region holds one of the two: text replaces the record row
        // instead of stacking underneath it.
        if (mRecordRow != null) mRecordRow.setVisibility(View.GONE);
        mPartialScroll.setVisibility(View.VISIBLE);
        // The record row just stepped aside: the header's stop control takes
        // over so a running session still has a visible way to end.
        updateStopButtonVisibility();
        resizeBodyToText();
        if (needsLayout) {
            mPartialScroll.post(this::resizeBodyToText);
        }
        if (pinToNewest) {
            mPartialScroll.post(() -> mPartialScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    /**
     * Sizes the card body to the text's own line count, capped at
     * {@link #MAX_BODY_LINES}. A {@link ScrollView} ignores
     * {@code android:maxHeight}, so the height has to come from the laid-out
     * text. This runs once per partial and returns early when the line count
     * has not changed, because partials arrive ~20 times a second and a card
     * relayout per partial would re-measure the whole card on the UI thread.
     */
    private void resizeBodyToText() {
        if (mPartialText == null || mPartialScroll == null) return;
        int width = mPartialScroll.getWidth() - mPartialScroll.getPaddingLeft()
                - mPartialScroll.getPaddingRight();
        // Not laid out yet (first partial of a session): the next partial
        // measures and sizes the body.
        if (width <= 0) return;
        try {
            mPartialText.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            android.text.Layout layout = mPartialText.getLayout();
            if (layout == null || layout.getLineCount() <= 0) return;
            // Layout has no getLineHeight(), and TextView's is API 29; the
            // first line's top/bottom pair is the line height on every level.
            int lineHeight = layout.getLineBottom(0) - layout.getLineTop(0);
            int targetHeight = Math.min(layout.getHeight(),
                    MAX_BODY_LINES * Math.max(1, lineHeight));
            ViewGroup.LayoutParams lp = mPartialScroll.getLayoutParams();
            if (lp == null || lp.height == targetHeight) return;
            lp.height = targetHeight;
            mPartialScroll.setLayoutParams(lp);
            mPartialScroll.post(this::keepPanelAboveBottom);
        } catch (Throwable t) {
            // A measurement failure must not kill the live transcript: the
            // body keeps its previous height and the text still streams.
            Log.w(TAG, "Failed to size the card body", t);
        }
    }

    /**
     * Keeps the card's bottom above the IME and the navigation bar after the
     * body grows. It only nudges the window when the growth would push the
     * card off screen; re-anchoring on every line would make the card drift
     * upwards while the user is still speaking.
     */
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

        // Attempt direct insertion via AccessibilityService first
        FloatingDictationAccessibilityService.Delivery delivery =
                FloatingDictationAccessibilityService.deliverText(this, text);
        if (delivery == FloatingDictationAccessibilityService.Delivery.INSERTED) {
            mTranscribedResult = null;
            mInsertButton.setVisibility(View.GONE);
            if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) {
                showDeliveryConfirmation(R.string.floating_status_inserted);
            } else {
                // Push-to-talk and a card closed mid-session deliver on the
                // pill alone: the card's confirmation cannot run on a hidden
                // panel, so without this the control simply went back to idle
                // after the words landed in the field.
                showPillDeliveryConfirmation();
            }
            // A push-to-talk session never opened the card, so the collapse
            // that normally restarts the idle timer does not run here: without
            // these two calls the pill would stay expanded forever after an
            // insert that succeeded on the first try.
            scheduleInactivityTimer();
            applyScopeVisibility();
            return;
        }
        // Insertion is unavailable: keep the finished transcript where the
        // partials were and leave the Insert action (plus long-press to copy)
        // as the way out. Holding the body height keeps the card from jumping.
        // A push-to-talk session kept the card closed, and the card does not
        // have to open now: the pill shows the paste glyph and one tap on it
        // puts the text in (see retryPillPaste), so the control the user is
        // already looking at carries the state instead of a panel over the
        // field they were just dictating into.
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
        // COPIED: the field refused the insertion and the text is on the
        // clipboard instead, so the header says that. A background toast (the
        // other cue) is reduced to a bare app icon on Android 12+, and
        // "Inserted" would be a lie. The Insert action stays available in
        // case the user taps back into a field and wants it typed after all.
        mStatusText.setText(delivery == FloatingDictationAccessibilityService.Delivery.COPIED
                ? R.string.floating_status_copied
                : R.string.floating_status_ready);
        showBodyText(text, false);
        // Announce the transcript once. The body is deliberately not a live
        // region (partials arrive ~20×/s), so without this a screen reader would
        // only hear "Ready" and never the text it is offering to insert.
        if (mPartialText != null) {
            mPartialText.announceForAccessibility(text);
        }
        mInsertButton.setVisibility(View.VISIBLE);
        scheduleInactivityTimer();
        applyScopeVisibility();
        // The transcript now waits for Insert in an open card: the pill is
        // hidden, but its glyph has to stop claiming the paste action.
        updatePillGlyph();
    }

    /**
     * Hands the finished transcript off with a confirmation instead of dropping
     * the card: the header shows {@code statusRes} for
     * {@link #DELIVERY_CONFIRM_HOLD_MS}, then the card fades out and
     * collapses to the saved pill position. The old path collapsed instantly,
     * so a successful delivery looked exactly like the card simply
     * disappearing.
     *
     * @param statusRes the header for what actually happened: "Inserted", or
     *     "Copied" when the field refused the text and it went to the
     *     clipboard
     */
    private void showDeliveryConfirmation(@StringRes int statusRes) {
        cancelDeliveryConfirmation();
        // The card was closed by hand while the result was in flight: there is
        // no surface to confirm on, and fading the pill out would read as a
        // flicker.
        if (mPanelRoot == null || mPanelRoot.getVisibility() != View.VISIBLE) return;
        hideBodyContent();
        mStatusText.setText(statusRes);
        if (mMainHandler != null) {
            mMainHandler.postDelayed(mDeliveryConfirmRunnable, DELIVERY_CONFIRM_HOLD_MS);
        }
    }

    /**
     * Confirms a card-closed delivery on the pill itself: the mic glyph turns
     * into a check for {@link #PILL_CONFIRM_HOLD_MS} and a confirm haptic
     * lands with it. This is the only cue in that path (there is no header to
     * say "Inserted" and no fade to watch), so it has to be visible without
     * opening the card over the field the text was just inserted into.
     */
    private void showPillDeliveryConfirmation() {
        if (mIsDestroyed || mBubbleIcon == null) return;
        final int generation = ++mPillConfirmGeneration;
        mPillConfirmShowing = true;
        // The check replaces whatever the pill was drawing, spinner included.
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
            // The card announces its confirmation through a live region; the
            // pill has none, so the glyph alone would tell a screen-reader
            // user nothing about where the words went.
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
            // Restores the glyph the session state asks for (mic, paste or the
            // warning) with its tint, so a theme reapply and this reset cannot
            // disagree.
            applyOverlayIconTints();
        };
        mMainHandler.postDelayed(mPillConfirmResetRunnable, PILL_CONFIRM_HOLD_MS);
    }

    private void fadeOutDeliveryConfirmation() {
        if (mIsDestroyed || mOverlayView == null) return;
        // A new session started while the confirmation was on screen: keep it.
        if (mIsRecording) return;
        // No fade under touch exploration: collapse straight from the
        // confirmation so nothing animates under the reader.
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
        // The confirmation was cut short (a new session started, or the card
        // reopened): the check glyph is no longer the pill's state, so the
        // glyph derived from the state takes over again.
        if (mPillConfirmShowing) {
            mPillConfirmShowing = false;
            updatePillGlyph();
        }
    }

    /**
     * Delivers the transcript the Insert button is showing. Accessibility
     * insertion first; if that is refused the text is copied here, so the button
     * is never a dead end.
     */
    private void insertPendingResult() {
        String text = mTranscribedResult;
        if (text == null || text.trim().isEmpty()) return;
        FloatingDictationAccessibilityService.Delivery delivery =
                FloatingDictationAccessibilityService.deliverText(this, text);
        if (delivery != FloatingDictationAccessibilityService.Delivery.FAILED) {
            mTranscribedResult = null;
            if (mInsertButton != null) mInsertButton.setVisibility(View.GONE);
            // The retry can land in the field or fall back to the clipboard
            // again; the header reports which one happened.
            showDeliveryConfirmation(delivery
                    == FloatingDictationAccessibilityService.Delivery.INSERTED
                    ? R.string.floating_status_inserted
                    : R.string.floating_status_copied);
            return;
        }
        if (!copyTranscriptToClipboard(text)) {
            // Nothing could deliver it: put the Insert action back so the text
            // is not stranded on screen with no way out.
            mTranscribedResult = text;
            if (mInsertButton != null) mInsertButton.setVisibility(View.VISIBLE);
            return;
        }
        collapsePanel();
    }

    /**
     * One tap on the pill pastes a transcript that landed on the clipboard,
     * like Wispr Flow's Paste action: the text is already on the clipboard,
     * so the pill retries the insertion into the focused field instead of
     * opening the card over it. When the field refuses again, the card opens
     * with the transcript and its Insert action, so the tap is never a dead
     * end.
     */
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

    /**
     * Copies the transcript for the long-press and Insert fallbacks. Never
     * throws: a failed clipboard write leaves the text on screen, not a crash.
     */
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
            // The user flipped the text-field scope switch: apply it now
            // instead of waiting for the next focus event, so turning the
            // setting off brings the bubble back immediately. The flip is an
            // explicit fresh start, so it also ends a snooze.
            leaveSnooze();
            applyScopeVisibility();
            anchorToCaret();
            returnToSavedSpot();
            return START_STICKY;
        }
        if (intent != null && ACTION_SHOW.equals(intent.getAction())) {
            // The user asked for the pill from the notification shade: the
            // explicit request wins over the text-field scope, so the control
            // appears even over a screen no field is focused on. The next
            // focus change re-evaluates the scope.
            leaveSnooze();
            setScopeVisible(true, true);
            anchorToCaret();
            returnToSavedSpot();
            return START_STICKY;
        }
        if (intent != null && ACTION_START.equals(intent.getAction())) {
            // The user switched the pill on from Settings: an explicit start
            // ends a persisted snooze, exactly like the notification's Show
            // action, and the scope then decides where it belongs.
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
        // The pill is a primary surface, so its bars take colorOnPrimary; the
        // card's bars and dot take the accent while listening and the muted
        // variant otherwise, always next to text that says the same thing.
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
        // The collapsed pill's own glyph is derived from the state, so a
        // session start, stop, delivery or theme reapply all land here.
        updatePillGlyph();
    }

    /**
     * Draws the one glyph the collapsed pill owes the user for the current
     * state (see {@link OverlayPillPolicy}): the microphone or headset, a
     * spinner while a transcript is refined, the paste glyph when a finished
     * transcript sits on the clipboard, or the warning when Accessibility
     * access is off.
     *
     * <p>Deliberately derived from the state instead of toggled per path: no
     * transition (start, stop, delivery, cancel, error, music route, theme
     * reapply) can leave the pill showing a glyph that contradicts the
     * session behind it. The busy spinner replaces the microphone and the
     * waveform together, so the 48 dp pill never shows two states at once.
     */
    private void updatePillGlyph() {
        if (mIsDestroyed || mBubbleIcon == null) return;
        // The delivery check owns the glyph for its own short window; the
        // reset that ends it calls back into this method.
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

    /**
     * Keeps the pill's spoken description in step with what its glyph shows:
     * the glyph alone would tell a screen-reader user nothing about a spinner,
     * a paste action or a missing Accessibility access.
     */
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

    /**
     * Re-reads everything that depends on Accessibility access after it was
     * granted or revoked: the pill's warning glyph, the card's hint and the
     * text-field scope. None of the three is a focus event, so without this
     * an overlay that is already on screen would keep the old state until the
     * user happens to move to another field.
     */
    private void onAccessibilityAvailabilityChanged() {
        if (mIsDestroyed) return;
        updatePillGlyph();
        if (mHintText != null && !mIsRecording && !mResultPending
                && mTranscribedResult == null) {
            mHintText.setText(idleHintRes());
        }
        applyScopeVisibility();
    }

    /**
     * The card's idle hint. Without Accessibility access it says where the
     * text is going instead of promising to type it into the field, so the
     * warning on the pill and the card never disagree.
     */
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
        // Root = null on purpose; see setupOverlayView().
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
        // The fresh view starts visible: restore a scoped-away overlay so a
        // theme change does not pop the pill back over an app without a
        // focused field.
        mScopeHidden = wasScopeHidden;
        if (mScopeHidden) {
            mOverlayView.setVisibility(View.GONE);
        }


        setupGestureAndListeners();
        applyOverlayIconTints();
        // Derived from the session state, not copied: the fresh view starts
        // with the stop control hidden, and a theme change while listening
        // must not leave the session with no visible way to end it.
        updateStopButtonVisibility();
        // reapplyTheme() re-adds the window, so the blur flags and the card's
        // translucency have to be restored on the fresh params/view here.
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
        // Turning the pill off entirely is not "not now": the next start
        // shows it again. A low-memory kill never reaches onDestroy, so the
        // marker survives exactly the case it exists for.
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
        // Best-effort: persist the last position even if the service dies
        // mid-gesture (covers the long-press stop path too). Only when the
        // overlay was actually set up: a failed startup (permission missing)
        // must never clobber a saved position with the defaults. A pill
        // anchored to a caret sits where that caret is, which is not a spot
        // the user chose.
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
                // removeView() on a detached view throws IllegalArgumentException
                // (e.g. addView() never succeeded in a failed setup); the
                // isAttachedToWindow() check + try/catch keeps teardown crash-free.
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

    /**
     * Window offset for the pill resting flush against an edge. Deliberately
     * independent of the full pill's width: resting is the compact pill, which
     * is narrower, so its own width decides how far in from the right edge it
     * sits. The left edge is always 0.
     */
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

    /**
     * Shrinks the pill to its compact resting state: the same primary pill
     * 48 dp tall, narrower, with only the mic/headset glyph (the waveform is
     * hidden) and no dimming. It is not a lateral edge handle: the surface,
     * the rounding and the hit area stay the ones the user just used, so the
     * resting control reads as the same button shrunk, and it is still a full
     * 48 dp target instead of a 14 dp sliver.
     */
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
        // The content is centred in the resting pill by the layout's
        // layout_gravity, so the icon stays centred once the waveform is gone
        // and the 14 dp content padding has nothing left to pad.
        if (mBubbleContent != null) {
            mBubbleContent.setPadding(0, 0, 0, 0);
        }
        if (mBubbleIcon != null) {
            // The icon now sits in the pill's linear content row, not directly
            // in a FrameLayout: keep the generic layout params so the change of
            // parent cannot throw a ClassCastException mid-gesture.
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
        // The compact pill hides the waveform, but the glyph derived from the
        // state still decides: a resting pill can show the paste action or the
        // warning just like the full one.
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
        // Leaving the resting state brought the waveform back; the state still
        // decides whether it belongs (a busy pill hides it again).
        updatePillGlyph();
    }

    private void handleImeVisibility(int imeHeight) {
        if (mIsDestroyed || mWindowManager == null || mOverlayView == null || mParams == null) return;
        if (Math.abs(mLastImeHeight - imeHeight) < 15 && (imeHeight == 0 || mLastImeHeight > 0)) return;
        boolean keyboardOpened = mLastImeHeight == 0 && imeHeight > 0;
        mLastImeHeight = imeHeight;
        if (keyboardOpened) {
            // A keyboard coming up is the user saying "I want to write here",
            // so the pill comes out with it. See
            // {@link #confirmFieldFocusOnKeyboardOpen()}: it reads the focus
            // again instead of trusting the last focus event, and it still
            // steps aside in a password or digital field.
            confirmFieldFocusOnKeyboardOpen();
        }

        boolean isPanelOpen = (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE);
        if (isPanelOpen) {
            // The card no longer changes height with the keyboard: the record
            // control lives in the body region, which holds the transcript
            // while the IME is open. Only nudge the card up if the IME would
            // cover its bottom edge.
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
            // An anchor slide that is still running already owns the pill's
            // final spot: the keyboard target starts from that spot, not from
            // the frame the animation happens to be on, and the pre-IME
            // position restored later is the anchored one.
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

    /**
     * Re-reads the input focus when a keyboard appears, so the pill comes out
     * together with the keyboard in an app that reports its field's focus only
     * after the keyboard (or never reports it at all).
     *
     * <p>The keyboard is the clearest signal that the user wants to write
     * here, and waiting for a focus event that some fields never send left the
     * control missing exactly in the place it was needed. The probe is the same
     * one the start-up uses, so it inherits the whole field heuristic: a
     * password box, a numeric/phone/date field or the 1x1 input-method stub
     * is still refused, and then the last focus event keeps deciding.
     *
     * <p>The pill is then placed by the caret like every other appearance,
     * and a snooze ends because a field really holds focus (the same rule as
     * {@link #onTextFieldFocusChanged(boolean)}).
     */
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
            // The compact pill comes back to full size before the anchor
            // moves it, exactly as a field that takes focus does.
            leaveRestingState(false);
        }
        anchorToCaret();
    }

    /**
     * Slides the pill out of the keyboard's way, keeping whatever x the pill
     * is already heading to: an anchor move that is still running has not
     * finished placing the control next to the caret yet.
     */
    private void animateToY(int targetY) {
        animateMoveTo(currentMoveTargetX(), targetY, null);
    }

    /** The x a running move is headed to, or the pill's x when none runs. */
    private int currentMoveTargetX() {
        if (mMoveTargetValid) return mMoveTargetX;
        return mParams != null ? mParams.x : 0;
    }

    /** The y a running move is headed to, or the pill's y when none runs. */
    private int currentMoveTargetY() {
        if (mMoveTargetValid) return mMoveTargetY;
        return mParams != null ? mParams.y : 0;
    }

    /**
     * Slides the pill from where it is to a new spot, both axes at once.
     *
     * <p>The caret anchor and the keyboard avoidance share this one animator
     * on purpose: the IME usually opens right after a field takes focus, and a
     * second animator would cancel the anchor halfway, leaving the pill
     * stranded between the old spot and the caret. The keyboard target is
     * therefore computed from {@link #currentMoveTargetY()} and this animator
     * retargets the same slide. A snap or a dock from a previous gesture is
     * cancelled first, because one animator must own the window position.
     */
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
        // A scoped-away overlay has no pill to shrink, and its idle timer
        // would only wake the service for a GONE window.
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

    /**
     * Stops a running move and forgets its target, so a later reader of
     * {@link #currentMoveTargetX()} sees where the pill actually is.
     */
    private void cancelMoveAnimator() {
        if (mMoveAnimator != null) {
            mMoveAnimator.cancel();
            mMoveAnimator = null;
        }
        mMoveTargetValid = false;
    }

    /**
     * Slides the full pill flush against the nearest edge and restarts the idle
     * timer. Snapping does not shrink the pill: the shrink happens on its own
     * after {@link #INACTIVITY_REST_DELAY_MS}, so releasing a drag leaves the
     * pill where the user put it and it settles a moment later.
     */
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

    /**
     * Shrinks the pill to its compact resting state at the nearest edge, once
     * the idle timer has fired. The resting pill is anchored to the edge (the
     * window is wrap_content, so changing the pill's width alone would leave a
     * gap on the right) and that position is the one that gets saved.
     */
    private void enterRestingState() {
        if (mIsDestroyed || mIsRecording || mResultPending || mIsResting) return;
        if (mPanelRoot != null && mPanelRoot.getVisibility() == View.VISIBLE) return;
        if (mWindowManager == null || mOverlayView == null || mParams == null) return;
        cancelInactivityTimer();

        // An anchored pill shrinks where it stands: it is next to the caret
        // the user is typing at, and sliding it to an edge would take the
        // control away from the field it serves.
        if (!isAnchoredToField()) {
            // A pill left mid-screen (a position restored from the marker
            // file, or a rotation) slides to the edge first: shrinking it
            // where it stands and then jumping it to the edge reads as a
            // teleport. Once it is at the edge, the shrink is only a width
            // change.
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

    /**
     * Applies the compact resting pill once the pill is already against an
     * edge. The width change is a single relayout: animating the window width
     * would mean a WindowManager relayout per frame, which is the cost the flat
     * 48 dp pill exists to avoid.
     */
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
            // Anchored to the caret: it shrinks where it already is, and the
            // glyph side follows the half of the screen the pill sits in.
            targetX = mParams.x;
            isLeft = mParams.x + bubbleWidth / 2 < screenWidth / 2;
        } else {
            isLeft = calculateNearestEdgeX(mParams.x, bubbleWidth, screenWidth) == 0;
            targetX = calculateRestingX(isLeft, screenWidth, restingWidth);
        }
        mIsRestingInPlace = anchored;

        // The new x goes in before the appearance change: applyRestingAppearance
        // ends with the window update, so the shrink and the move land in one
        // frame instead of the pill shifting twice.
        mParams.x = targetX;
        mBubbleX = targetX;
        applyRestingAppearance(isLeft);
        if (!anchored) {
            // A pill resting next to the caret sits at a spot the caret
            // picked, not one the user dragged it to. Saving it would move
            // the pill's own spot on every focus change, and with the field
            // scope off that saved spot is exactly where the pill comes back.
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

        // A pill that rested where it was anchored only grew back to its full
        // width: it is still next to the caret, so it must not dock to an
        // edge. applyPillAppearance() already relaid the window out.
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

    // Native JNI methods: bridge into the Rust cdylib (see AGENTS.md S4.3 naming)
    private native void initNative(FloatingOverlayService service);
    private native void cleanupNative();
    private native void setEphemeralContext(String context);
    private native void startRecording(boolean autoStop, int sessionId);
    private native void stopRecording();
    private native void cancelRecording();

    // Callbacks from Rust via JNI: session-guarded, posted to the main thread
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
                // Terminal error: cancel the native session before releasing
                // the microphone, so the capture stream, pump and auto-stop
                // monitor actually stop. Bumping the session id drops the
                // native "Canceled" echo and late callbacks of the failed
                // session, keeping the error text visible.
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
                // The error lives in the header: give the body back to the
                // record row so a new session is one tap away instead of being
                // blocked behind stale partial text.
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

    /**
     * True while the AI-fix switch is being set programmatically, so its listener
     * does not mistake that for a user action.
     */
    private boolean mSuppressPpToggle;

    /**
     * Reflects the AI-fix state on the overlay toggle from an ordered credential
     * read on the credential lane: no credential I/O on this (UI) thread, and an
     * answer that already accounts for a start-up legacy import still queued. A
     * stale answer is dropped by the identity check on the view.
     */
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
                // Nothing to hand off: go back to the record row without a
                // modal or a toast.
                clearPartialText();
                scheduleInactivityTimer();
                applyScopeVisibility();
                return;
            }

            mLastRawTranscript = text;
            final DictationContext dictationContext = mSessionDictationContext;
            SettingsManager settings = new SettingsManager(this);
            // Cheap switch check (no credential I/O on this thread); PostProcessor
            // performs the ordered credential read and falls back to the raw
            // transcript, exactly once, when there is no usable credential.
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
