package com.marodriguezd.auratranscribe

import android.Manifest
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.view.animation.DecelerateInterpolator
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import com.marodriguezd.auratranscribe.ui.bubble.BubbleCardCallbacks
import com.marodriguezd.auratranscribe.ui.bubble.BubbleCardState
import com.marodriguezd.auratranscribe.ui.bubble.BubbleComposeHost
import com.marodriguezd.auratranscribe.ui.bubble.BubbleOverlayRoot
import com.marodriguezd.auratranscribe.ui.bubble.BubblePillState
import com.marodriguezd.auratranscribe.ui.theme.GlassBlurPolicy
import com.marodriguezd.auratranscribe.ui.theme.GlassWindowBlur
import com.marodriguezd.auratranscribe.ui.theme.GlassWindowKind
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.LongConsumer

class FloatingOverlayService : Service() {

    /** This surface's microphone-route hold (tanda C M8). */
    private val micRouteOwner = Any()

    internal var mWindowManager: WindowManager? = null
    internal var mOverlayView: View? = null
    internal var mParams: WindowManager.LayoutParams? = null

    /** The Compose host behind [mOverlayView]; the scope controller
     * reads it for the windowVisible flow (spike risk R4). */
    internal var mHost: BubbleComposeHost? = null
    private var mViewIsNight: Boolean = false
    private var mPillConfirmResetRunnable: Runnable? = null
    private var mPillConfirmGeneration: Int = 0
    private var mPillConfirmShowing: Boolean = false
    private var mBubbleX: Int = 20
    private var mBubbleY: Int = 200
    private lateinit var mDismiss: OverlayDismissTarget
    private var mSnapAnimator: ValueAnimator? = null
    private var mDockAnimator: ValueAnimator? = null
    private var mMoveAnimator: ValueAnimator? = null
    private var mMoveTargetX: Int = 0
    private var mMoveTargetY: Int = 0
    private var mMoveTargetValid: Boolean = false
    private var mIsResting: Boolean = false
    private var mIsRestingLeft: Boolean = false
    private var mPreImeY: Int = -1

    internal var mLastImeHeight: Int = 0
    private var mImePollerRunning: Boolean = false
    private val mImePoller: Runnable = object : Runnable {
        override fun run() {
            if (mIsDestroyed) {
                mImePollerRunning = false
                return
            }
            pollImeHeight()
            mMainHandler?.postDelayed(this, IME_POLL_INTERVAL_MS)
        }
    }
    private var mHoldArmed: Boolean = false
    private val mHoldStartRunnable = Runnable { beginHoldRecording() }
    private val mSessionWarningRunnable = Runnable { showSessionLimitWarning() }
    private val mSessionStopRunnable = Runnable { stopAtSessionLimit() }
    private val mSessionWarningClearRunnable = Runnable { clearSessionLimitWarning() }

    internal lateinit var mSnooze: OverlaySnoozeController
    private lateinit var mScope: OverlayScopeController

    private val mInactivityRunnable = Runnable { enterRestingState() }
    private val mSnoozeReturnRunnable = Runnable { leaveSnooze() }
    private val mDeliveryConfirmRunnable = Runnable { fadeOutDeliveryConfirmation() }
    private var mLastScreenWidth: Int = 0
    private val mPendingBubblePosition = LatestValue()
    private var mPositionWriter: ExecutorService? = null
    private val mWriteBubblePosition = Runnable {
        val value = mPendingBubblePosition.take() ?: return@Runnable
        try {
            MarkerFileHelper.writeString(applicationContext, BUBBLE_POS_MARKER, value)
        } catch (t: RuntimeException) {
            Log.w(TAG, "Could not save the bubble position", t)
        }
    }

    internal var mMainHandler: Handler? = null
    private val mSession = OverlaySessionController()

    /** Expanded card or compact pill while streaming (OverlayBubbleMode).
     * Default COMPACT (capsule-first) until the marker is read; the marker
     * is loaded off the main thread, like the bubble position. Only a
     * stored "expanded" — written solely by the mode button, so always an
     * explicit user choice — switches a session to the card. */
    private var mBubbleMode: OverlayBubbleMode.Mode = OverlayBubbleMode.Mode.COMPACT

    /** Latest real partial of the running session, or null. Recorded as
     * session data only: since 2026-12-11 the floating card never renders
     * transcript text (waveform and state glyphs only, Miguel's design
     * call), so nothing paints this — it is kept because the delivery and
     * history paths treat the latest partial as the session's fallback
     * text. Never synthesised: only onPartialText writes it, so a
     * non-streaming model (Parakeet V3) leaves it null. */
    private var mLastPartial: String? = null
    private var mLastStatus: String = "Ready"
    private var mLastRawTranscript: String? = null
    private var mSessionDictationContext: DictationContext = DictationContext.EMPTY
    private var mTranscribedResult: String? = null

    /** M8 copy safety net: the final delivered text of the last
     * completed delivery (Handy's `last_transcript_text`: the
     * post-processed text when there was one), held only while its
     * post-delivery window runs ([PILL_COPY_HOLD_MS]). It is a
     * separate field from [mTranscribedResult] on purpose: a landed
     * delivery nulls the waiting result, but the net still holds the
     * text for its few seconds. The pill never sees the text itself —
     * only the derived [OverlayPillPolicy.CopyAction]. */
    private var mLastDeliveredText: String? = null
    private var mCopyWindowOpen: Boolean = false
    private var mCopyDone: Boolean = false
    private val mCopyWindowRunnable = Runnable { closeCopyWindow() }

    /** Clipboard custody for the M8 copy: the clip the clipboard held
     * before ours (when the platform let us read it) and the exact
     * text we wrote, so the window's end can put the user's clip back
     * — Handy's obsession, never destroy what is the user's. A null
     * saved clip means "unknown" (a background service cannot read
     * the clipboard on Android 10+), and the restore then stays
     * conservative: it never clears blind. */
    private var mClipboardSavedClip: ClipData? = null
    private var mClipboardCustodyText: String? = null

    @Volatile
    internal var mIsDestroyed: Boolean = false

    /** Snippet cache for [deliverFinalText]: loaded off the UI
     * thread by [refreshSnippetsAsync] and reloaded whenever the
     * `snippets` marker changes on disk, so the delivery path never
     * does file I/O. */
    @Volatile
    private var mSnippets: List<SnippetStore.Snippet> = emptyList()

    @Volatile
    private var mSnippetsLoadedMtime: Long = -1L

    override fun onCreate() {
        super.onCreate()
        mMainHandler = Handler(Looper.getMainLooper())
        mPositionWriter = Executors.newSingleThreadExecutor { r ->
            val t = Thread(r, "overlay-position")
            t.isDaemon = true
            t
        }
        mWindowManager = getSystemService(WINDOW_SERVICE) as WindowManager?
        mDismiss = OverlayDismissTarget(this)
        mScope = OverlayScopeController(this)
        refreshSnippetsAsync()
        loadBubbleMode()
        initSnooze()
        if (!hasStartPermissions() || !startNativeForeground()) return
        attachOverlayView()
    }

    private fun initSnooze() {
        mSnooze = OverlaySnoozeController(
            object : OverlaySnoozeController.Storage {
                override fun read(): String? {
                    return MarkerFileHelper.readString(
                        this@FloatingOverlayService, SNOOZE_MARKER, null
                    )
                }

                override fun write(value: String?) {
                    MarkerFileHelper.writeString(
                        this@FloatingOverlayService, SNOOZE_MARKER, value
                    )
                }
            },
            LongConsumer { delayMs -> scheduleSnoozeReturn(delayMs) },
            Runnable {
                mMainHandler?.removeCallbacks(mSnoozeReturnRunnable)
            }
        )
        mSnooze.restore(System.currentTimeMillis())
    }

    private fun hasStartPermissions(): Boolean {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            failStart(
                "RECORD_AUDIO not granted; refusing to start floating service",
                R.string.floating_service_name, R.string.floating_need_mic_body, null
            )
            return false
        }
        if (!Settings.canDrawOverlays(this)) {
            failStart(
                "Overlay permission missing; refusing to start floating service",
                R.string.floating_overlay_permission_title,
                R.string.floating_overlay_permission_msg, null
            )
            return false
        }
        return true
    }

    private fun startNativeForeground(): Boolean {
        try {
            initNative(this)
        } catch (t: Throwable) {
            failStart(
                "Error in initNative", R.string.floating_service_name,
                R.string.floating_start_failed_body, t
            )
            return false
        }
        try {
            startMicrophoneForeground()
        } catch (t: Throwable) {
            failStart(
                "Failed to start foreground service", R.string.floating_service_name,
                R.string.floating_start_failed_body, t
            )
            return false
        }
        return true
    }

    private fun attachOverlayView() {
        try {
            setupOverlayView()
            AudioDeviceManager.withMicMode(
                this,
                Consumer { mode -> AudioDeviceManager.prewarmMicrophone(this, mode) }
            )
            sIsRunning = true
        } catch (t: Throwable) {
            failStart(
                "Failed to attach overlay view", R.string.floating_service_name,
                R.string.floating_start_failed_body, t
            )
        }
    }

    private fun startMicrophoneForeground() {
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
    }

    /** Reports a start-up failure to the user and abandons the service. */
    private fun failStart(
        logMessage: String,
        @StringRes titleRes: Int,
        @StringRes bodyRes: Int,
        error: Throwable?,
    ) {
        if (error == null) {
            Log.w(TAG, logMessage)
        } else {
            Log.e(TAG, logMessage, error)
        }
        notifySetupError(getString(titleRes), getString(bodyRes))
        stopSelf()
    }

    private fun createNotificationChannel() {
        Notifications.ensureChannel(
            this, CHANNEL_ID,
            R.string.floating_service_name, R.string.floating_service_description
        )
    }

    private fun buildNotification(): Notification {
        val stopPi = Notifications.serviceIntent(
            this, FloatingOverlayService::class.java, ACTION_STOP, 2
        )
        val showPi = Notifications.serviceIntent(
            this, FloatingOverlayService::class.java, ACTION_SHOW, 3
        )
        val builder = Notifications.ongoing(
            this, CHANNEL_ID,
            R.string.floating_service_name, OverlayNotifications.bodyRes(mSnooze.isSnoozed()),
            R.drawable.ic_mic, showPi
        )
        if (OverlayNotifications.showsShowAction(mSnooze.isSnoozed())) {
            builder.addAction(
                R.drawable.ic_mic,
                getString(R.string.floating_notification_show), showPi
            )
        }
        return builder.addAction(
            R.drawable.ic_close,
            getString(R.string.floating_notification_stop), stopPi
        )
            .build()
    }

    private fun refreshNotification() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, buildNotification())
        } catch (t: Throwable) {
            Log.w(TAG, "Could not update the floating notification", t)
        }
    }

    private fun notifySetupError(title: String, body: String) {
        try {
            createNotificationChannel()
            val pi = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            Notifications.post(
                this, SETUP_ERROR_NOTIFICATION_ID, CHANNEL_ID, title, body,
                R.drawable.ic_mic, pi
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to show setup error notification", t)
        }
    }

    // ── Compose state plumbing ──────────────────────────────────────
    //
    // The View era painted the bubble by mutating a view tree; the
    // composition derives everything it paints from the host's state
    // flows, so every "repaint" below is a state push. The helpers keep
    // the call sites shaped like the view writes they replace.

    private fun pushCardState(transform: (BubbleCardState) -> BubbleCardState) {
        val host = mHost ?: return
        host.cardState.value = transform(host.cardState.value)
    }

    private fun setStatusText(text: String) {
        pushCardState { it.copy(statusText = text) }
    }

    private fun setHintText(text: String) {
        pushCardState { it.copy(hintText = text) }
    }

    private fun setInsertVisible(visible: Boolean) {
        pushCardState { it.copy(insertVisible = visible) }
    }

    private fun setupOverlayView() {
        val night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this))
        mViewIsNight = ThemePrefs.isNight(night)
        val themed = ContextThemeWrapper(night, R.style.AppTheme)
        val host = BubbleComposeHost(themed)
        host.create()
        host.darkTheme.value = mViewIsNight
        host.cardState.value = BubbleCardState(
            statusText = getString(R.string.floating_status_idle),
            hintText = getString(R.string.floating_hint_tap_or_hold),
            ppEnabled = false,
        )
        host.setContent {
            BubbleOverlayRoot(
                host = host,
                onPillCancel = {
                    if (mSession.isRecording() || mSession.isResultPending()) {
                        cancelCurrentTranscription()
                    }
                },
                onPillConfirm = {
                    if (mSession.isRecording()) stopRecordingSession()
                },
                onPillCopy = { onPillCopyTap() },
                cardCallbacks = BubbleCardCallbacks(
                    onStop = {
                        if (mSession.isRecording()) stopRecordingSession()
                    },
                    onMoreToggle = {
                        setActionStripExpanded(!host.cardState.value.stripExpanded)
                    },
                    onTutorialDismiss = {
                        dismissTutorial()
                        if (!mSession.isRecording() && !mSession.isResultPending()
                            && mTranscribedResult == null && isPanelVisible()
                        ) {
                            collapsePanel()
                        }
                    },
                    onPpChange = { checked -> onPostProcessToggleChanged(checked) },
                    onModeClick = { toggleBubbleMode() },
                    onCancelClick = { cancelCurrentTranscription() },
                    onCloseClick = { collapsePanel() },
                    onRecordRowClick = {
                        if (mSession.isRecording()) {
                            stopRecordingSession()
                        } else {
                            startRecordingSession()
                        }
                    },
                    onInsertClick = { insertPendingResult() },
                ),
            )
        }
        mHost = host
        mOverlayView = host.view
        createWindowParams()
        installPillTouchListener()
        refreshChrome()
        updateModeButton()
        syncPostProcessToggle()
        mWindowManager?.addView(mOverlayView, mParams)
        mLastScreenWidth = getRealScreenWidth()
        attachWindowInsetsListener()
        installAccessibilityListeners()
        seedScopeFromCurrentFocus()
        scheduleInactivityTimer()
        maybeShowFirstUseTutorial()
    }

    /**
     * First-use tutorial (piece 4.4): the first time the bubble is set
     * up, the card opens once with the gestures explained — hold to
     * talk, drag to dismiss, where the text lands. The
     * `floating_tutorial_seen` marker is written when the user
     * dismisses it (or starts a session), so it never comes back; a
     * theme change while it is still unseen simply shows it again,
     * which is still the first use.
     */
    private fun maybeShowFirstUseTutorial() {
        if (mHost == null) return
        if (SettingsManager(this).isFloatingTutorialSeen()) return
        pushCardState { it.copy(tutorialVisible = true) }
        expandPanel()
    }

    /** Hides the first-use tutorial and records that it has been seen. */
    private fun dismissTutorial() {
        val host = mHost ?: return
        if (!host.cardState.value.tutorialVisible) return
        pushCardState { it.copy(tutorialVisible = false) }
        SettingsManager(this).setFloatingTutorialSeen()
    }

    private fun createWindowParams() {
        mParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        mParams?.gravity = Gravity.TOP or Gravity.START
        mParams?.x = mBubbleX
        mParams?.y = mBubbleY
        loadBubblePosition()
    }

    private fun installAccessibilityListeners() {
        FloatingDictationAccessibilityService.setFocusListener { isEditableFocused ->
            postToMain(Runnable { onTextFieldFocusChanged(isEditableFocused) })
        }
        FloatingDictationAccessibilityService.setAvailabilityListener {
            postToMain(Runnable { onAccessibilityAvailabilityChanged() })
        }
    }

    private fun postToMain(action: Runnable) {
        val handler = mMainHandler ?: return
        handler.post {
            if (mIsDestroyed) return@post
            action.run()
        }
    }

    private fun seedScopeFromCurrentFocus() {
        val fieldFocused = FloatingDictationAccessibilityService.probeInputFieldFocused()
        if (fieldFocused == null && !mScope.isSeedRetried() && mMainHandler != null) {
            mScope.markSeedRetried()
            mMainHandler?.postDelayed({ seedScopeFromCurrentFocus() }, 700L)
            return
        }
        if (fieldFocused != null) mScope.setFieldFocused(fieldFocused)
        mScope.markStateKnown()

        mScope.apply(false)
    }

    private fun onTextFieldFocusChanged(focused: Boolean) {
        mScope.setFieldFocused(focused)
        mScope.markStateKnown()
        if (focused) {
            leaveSnooze()
            mScope.cancelHide()
            mScope.apply()
            if (mIsResting) leaveRestingState(false)
            var imeHeight = currentImeHeight()
            if (imeHeight <= 0) imeHeight = (getRealScreenHeight() * 0.35f).toInt()
            handleImeVisibility(imeHeight)
            return
        }
        handleImeVisibility(0)
        mScope.scheduleHide()

        returnToSavedSpot(true)
    }

    /** The IME height the WindowManager metrics report right now
     * (API 30+), independent of this window's own insets: the
     * corroborating reading for the keyboard signal, used by the
     * scope corroboration in [handleImeVisibility] and by
     * [OverlayScopeController]. Internal for the
     * controller, like the other scope inputs it reads here. Zero
     * when the query is unavailable (API 26–29, no window manager)
     * or fails. */
    internal fun currentImeHeight(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || mWindowManager == null) return 0
        try {
            val insets = mWindowManager!!.currentWindowMetrics.windowInsets
            // The height counts only while the IME inset is visible:
            // a dismissed keyboard can keep reporting its last frame
            // height, and a height without visibility is not a keyboard.
            if (!insets.isVisible(WindowInsets.Type.ime())) return 0
            return insets.getInsets(WindowInsets.Type.ime()).bottom
        } catch (t: Throwable) {
            return 0
        }
    }

    internal fun isSessionActive(): Boolean {
        return mSession.isRecording()
            || mSession.isResultPending()
            || mTranscribedResult != null
            || isPanelVisible()
    }

    /** A finished transcript is being held for the user (it waits on the
     * clipboard, the card offers its Insert action): the scope keeps the
     * bubble reachable for it even with no field focused. */
    internal fun isTranscriptWaiting(): Boolean {
        return mTranscribedResult != null
    }

    internal fun isFieldScopeEnabled(): Boolean {
        try {
            return SettingsManager(this).isFloatingFieldScopeEnabled
        } catch (e: RuntimeException) {
            return false
        }
    }

    // Positioning (Miguel's spec, 2026-12-14): the pill never follows
    // the caret. While a field is focused it rests at the user's saved
    // spot — typing by hand, dictating and pasting all leave it where
    // it is — and the only moves are the user's own drag, the trip
    // home on focus loss (returnToSavedSpot below) and the keyboard
    // displacement in handleImeVisibility, which restores the saved
    // spot when the keyboard closes. The caret anchoring this replaced
    // also caused the post-paste disappearance he reported: the
    // paste's own selection event teleported the pill to the caret,
    // which in a chat-style field sits at the screen's bottom edge,
    // where the pill read as gone until the keyboard's avoidance lift
    // brought it back into view.
    private fun returnToSavedSpot() {
        returnToSavedSpot(false)
    }

    /**
     * Sends the idle pill back to the saved spot. With
     * `sequenceHide` (the focus-loss path) the trip also settles
     * the scope hide that focus loss posted alongside it, per
     * [OverlayScopePolicy.homecoming]: the pending hide is held
     * until the pill lands and re-armed there, and if the hide already
     * landed while the saved spot was being read, the window is placed
     * home invisibly instead of staying GONE wherever it was.
     * Either way the pill ends up hidden at home, never mid-trip.
     */
    private fun returnToSavedSpot(sequenceHide: Boolean) {
        if (mIsDestroyed || mParams == null || mOverlayView == null
            || mWindowManager == null
        ) return
        if (mScope.isFieldFocused() || isFieldScopeEnabled()) return
        if (mSnooze.isSnoozed() || isSessionActive()) return
        if (!sequenceHide && mScope.isHidden()) return
        readSavedBubblePosition { saved ->
            if (mIsDestroyed || mParams == null || mOverlayView == null
                || mWindowManager == null || !canMoveWindow()
            ) return@readSavedBubblePosition
            if (mScope.isFieldFocused() || isFieldScopeEnabled()) {
                return@readSavedBubblePosition
            }
            if (mSnooze.isSnoozed() || isSessionActive()) return@readSavedBubblePosition
            if (!sequenceHide && mScope.isHidden()) return@readSavedBubblePosition
            // Heading home idle: the square is what travels back, not the
            // capsule row the pill may have worn while away.
            updatePillGlyph()
            val spot = parseSavedSpot(saved) ?: return@readSavedBubblePosition
            // Home may sit under an open keyboard (the spot was saved
            // with it closed): travel to the spot's keyboard-displaced
            // twin and let the close restore finish the trip.
            val bubbleHeight = currentBubbleHeight()
            val targetY = displacedYForKeyboard(spot[1], bubbleHeight)
            val homecoming = OverlayScopePolicy.homecoming(sequenceHide, mScope.isHidden())
            if (homecoming == OverlayScopePolicy.HOMECOMING_SNAP) {
                // Already GONE where it stood: nobody can see
                // the jump, so place the window home directly, the way
                // the startup read paints the saved spot.
                mBubbleX = spot[0]
                mBubbleY = targetY
                mParams?.x = spot[0]
                mParams?.y = targetY
                updateWindowLayout()
                return@readSavedBubblePosition
            }
            if (homecoming == OverlayScopePolicy.HOMECOMING_SEQUENCED) {
                // Hold the hide focus loss posted until the pill is
                // home; the scope re-decides from there. A refocus in
                // the meantime cancels this move, and a cancelled move
                // never runs its end action, so no stale hide is armed.
                mScope.cancelHide()
                animateMoveTo(spot[0], targetY) { mScope.scheduleHide() }
                return@readSavedBubblePosition
            }
            if (spot[0] == currentMoveTargetX() && targetY == currentMoveTargetY()) {
                return@readSavedBubblePosition
            }
            animateMoveTo(spot[0], targetY, null)
        }
    }

    private fun installPillTouchListener() {
        mOverlayView?.setOnTouchListener(PillTouchListener())
    }

    private inner class PillTouchListener : View.OnTouchListener {
        private var initialX: Int = 0
        private var initialY: Int = 0
        private var initialTouchX: Float = 0f
        private var initialTouchY: Float = 0f
        private var isClick: Boolean = false
        private var mHasStartedDrag: Boolean = false
        private var mWasRestingOnDown: Boolean = false
        private var mSessionIdOnDown: Int = 0

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            if (mIsDestroyed) return true
            // The View era hung this listener on the pill root, which
            // was GONE while the card was open, so it never saw the
            // card's touches. The host view is one view for both
            // surfaces: while the card is open, its touches are the
            // card's alone, exactly as before.
            if (isPanelVisible()) return false
            return when (event.action) {
                MotionEvent.ACTION_DOWN -> onDown(event)
                MotionEvent.ACTION_MOVE -> onDrag(event)
                MotionEvent.ACTION_UP -> onUp(v)
                MotionEvent.ACTION_CANCEL -> onCancelGesture()
                else -> false
            }
        }

        private fun onDown(event: MotionEvent): Boolean {
            mScope.noteTouch()
            cancelInactivityTimer()
            cancelAnimators()
            mWasRestingOnDown = mIsResting
            initialX = mParams?.x ?: 0
            initialY = mParams?.y ?: 0
            initialTouchX = event.rawX
            initialTouchY = event.rawY
            isClick = true
            mHasStartedDrag = false
            mSessionIdOnDown = mSession.sessionId()
            armHoldToTalk()
            // The pill root's alpha reset; the host view is the only
            // view now, so the reset lands on it (the scope fade owns
            // the same property and re-asserts it on its own cycle).
            mOverlayView?.alpha = 1.0f
            return true
        }

        private fun onDrag(event: MotionEvent): Boolean {
            mScope.noteTouch()
            val dx = (event.rawX - initialTouchX).toInt()
            val dy = (event.rawY - initialTouchY).toInt()
            if (!mHasStartedDrag && OverlayGestures.startsDrag(dx, dy)) beginDrag()
            if (mHasStartedDrag) updateDrag(event, dx, dy)
            return true
        }

        private fun beginDrag() {
            mHasStartedDrag = true
            isClick = false
            cancelHoldToTalk()
            mPreImeY = -1
            leaveRestingState(false)
            if (mWasRestingOnDown) {
                val density = resources.displayMetrics.density
                val fullWidth = maxOf((48 * density).toInt(), measureBubbleWidth())
                initialX = OverlayGestures.dragOriginX(
                    mIsRestingLeft,
                    getRealScreenWidth(), fullWidth
                )
            }
            mDismiss.show()
            tickBubble()
        }

        private fun updateDrag(event: MotionEvent, dx: Int, dy: Int) {
            val params = mParams ?: return
            params.x = initialX + dx
            // The drag is clamped live: with the keyboard up, its top
            // edge (minus the usual margin) is the floor, so the bubble
            // can never be dragged behind it; the status bar is the
            // ceiling, as the release snap already enforced. The
            // dismiss target reads the raw finger position, so
            // snooze-by-drag keeps working while the keyboard is up.
            // Uses the last reported IME height — no WindowManager
            // query per move event.
            val bubbleHeight = currentBubbleHeight()
            params.y = clampYForKeyboard(initialY + dy, bubbleHeight, mLastImeHeight)
            mBubbleX = params.x
            mBubbleY = params.y
            updateWindowLayout()
            mDismiss.updateHover(event.rawX, event.rawY)
        }

        private fun onUp(v: View): Boolean {
            v.performClick()
            cancelHoldToTalk()
            val wasHoldRecording = mSession.holdsRecording()
            if (wasHoldRecording) finishHoldRecording()
            val sessionRanDuringGesture = mSession.sessionId() != mSessionIdOnDown
            val dismissRequested = mDismiss.isHovering()
            mDismiss.hide()
            val release = OverlayGestures.onRelease(
                dismissRequested, wasHoldRecording, isClick,
                mWasRestingOnDown, sessionRanDuringGesture
            )
            if (release == OverlayGestures.Release.HIDE_FOR_NOW) hideForNow()
            else if (release == OverlayGestures.Release.RESTING_TAP) onRestingPillTap()
            else if (release == OverlayGestures.Release.PILL_TAP) onPillTap()
            else snapToNearestEdge(null)
            return true
        }

        private fun onCancelGesture(): Boolean {
            cancelHoldToTalk()
            if (mSession.holdsRecording()) finishHoldRecording()
            mDismiss.hide()
            snapToNearestEdge(null)
            return true
        }
    }

    /** The card switch's change handler — the View era's
     * `OnCheckedChangeListener`, minus the suppression flag: a state
     * push never re-fires this, the way `setChecked` re-fired the
     * listener, so programmatic corrections below are silent by
     * construction. */
    private fun onPostProcessToggleChanged(isChecked: Boolean) {
        val sm = SettingsManager(this)
        if (!isChecked) {
            sm.setPostProcessEnabledAsync(false)
            if (!mSession.isRecording()
                && mHost?.cardState?.value?.statusText == getString(R.string.ime_refining)
            ) {
                mSession.invalidate()
                PostProcessor.cancelAllFor(this)
                val raw = mLastRawTranscript
                if (raw != null && raw.trim().isNotEmpty()) {
                    deliverFinalText(raw)
                }
            }
            return
        }

        val handler = mMainHandler ?: return
        sm.readPostProcessConfigured(
            Executor { r -> handler.post(r) },
            Consumer { usable ->
                if (mIsDestroyed) return@Consumer
                if (mHost?.cardState?.value?.ppChecked != true) return@Consumer
                if (!usable) {
                    pushCardState { it.copy(ppChecked = false) }
                    sm.setPostProcessEnabledAsync(false)
                    val guidanceRes = if (SettingsManager.PROVIDER_LOCAL_LLM ==
                        sm.providerId
                    ) {
                        R.string.pp_local_model_required
                    } else {
                        R.string.pp_not_configured_prompt
                    }
                    UiNotify.longToast(this, guidanceRes)
                    return@Consumer
                }
                sm.setPostProcessEnabledAsync(true)
            }
        )
    }

    private fun syncPostProcessToggle() {
        if (mHost == null) return
        val handler = mMainHandler ?: return
        val sm = SettingsManager(this)
        sm.readPostProcessEnabled(
            Executor { r -> handler.post(r) },
            Consumer { enabled ->
                // The View era guarded this with the toggle's identity
                // (a re-inflation swapped the view mid-read); the
                // composition is never re-inflated, so being alive is
                // the whole guard.
                if (mIsDestroyed) return@Consumer
                pushCardState { it.copy(ppChecked = enabled, ppEnabled = true) }
            }
        )
    }

    private fun onRestingPillTap() {
        if (handlePendingResult()) return
        // A tap on the resting bubble starts dictating at once, on the
        // three-piece capsule — in both modes. The stored mode never
        // opens the card at session start (OverlayBubbleMode
        // .opensCardAtSessionStart is always false); the card appears
        // only on a mid-session expand or when the final text needs
        // review.
        startRecordingSession()
    }

    /** Loads the persisted bubble mode off the main thread; COMPACT until then. */
    private fun loadBubbleMode() {
        val reader = mPositionWriter
        if (reader == null || reader.isShutdown) return
        reader.execute {
            var saved: String? = null
            try {
                saved = MarkerFileHelper.readString(
                    applicationContext, OverlayBubbleMode.MARKER, null
                )
            } catch (t: RuntimeException) {
                Log.w(TAG, "Could not read the bubble mode", t)
            }
            val value = saved
            val handler = mMainHandler ?: return@execute
            handler.post {
                if (!mIsDestroyed) {
                    mBubbleMode = OverlayBubbleMode.parse(value)
                    updateModeButton()
                }
            }
        }
    }

    private fun saveBubbleMode() {
        val writer = mPositionWriter
        if (writer == null || writer.isShutdown) return
        val value = OverlayBubbleMode.serialize(mBubbleMode)
        writer.execute {
            try {
                MarkerFileHelper.writeString(
                    applicationContext, OverlayBubbleMode.MARKER, value
                )
            } catch (t: RuntimeException) {
                Log.w(TAG, "Could not save the bubble mode", t)
            }
        }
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
    private fun toggleBubbleMode() {
        mBubbleMode = OverlayBubbleMode.toggle(mBubbleMode)
        saveBubbleMode()
        updateModeButton()
        if (mSession.isRecording() || mSession.isResultPending()) {
            if (mBubbleMode == OverlayBubbleMode.Mode.COMPACT && isPanelVisible()) {
                collapsePanel()
            } else if (mBubbleMode == OverlayBubbleMode.Mode.EXPANDED
                && !isPanelVisible()
            ) {
                expandPanel()
            }
        }
    }

    /** The button offers the mode it switches to, so its label is the action. */
    private fun updateModeButton() {
        val expanded = mBubbleMode == OverlayBubbleMode.Mode.EXPANDED
        pushCardState { it.copy(expandedMode = expanded) }
    }

    private fun onPillTap() {
        if (handlePendingResult()) return
        if (mSession.isRecording()) {
            // Mid-session tap on the capsule body: expand the card on the
            // partials received so far (or collapse it back), as before.
            togglePanel()
            return
        }
        // Idle pill, shown but not docked at rest: the tap means the
        // same as a tap on the resting bubble — start dictating on the
        // capsule. It used to toggle the card open on its "Listo" state
        // without recording, which is the old shape Miguel kept hitting:
        // since the single-appearance change the idle pill always looks
        // resting, but the docked flag only turns true once the
        // inactivity timer docks it, so most idle taps landed here.
        startRecordingSession()
    }

    private fun handlePendingResult(): Boolean {
        if (mIsDestroyed) return true
        if (mSession.isResultPending()) {
            expandPanel()
            return true
        }
        if (mTranscribedResult != null) {
            retryPillPaste()
            return true
        }
        return false
    }

    private fun togglePanel() {
        if (isPanelVisible()) {
            collapsePanel()
        } else {
            expandPanel()
        }
    }

    private fun expandPanel() {
        cancelInactivityTimer()
        cancelDeliveryConfirmation()
        leaveRestingState(false)

        if (!mSession.isRecording() && !mSession.isResultPending() && mTranscribedResult == null
        ) {
            setStatusText(getString(R.string.floating_status_ready))
        }

        val host = mHost ?: return
        val wasVisible = isPanelVisible()
        // The strip starts closed and the chevron unrotated on every
        // open, as the View era reset them on the inflated panel.
        pushCardState {
            it.copy(stripExpanded = false, chevronRotation = 0f, chevronAnimated = false)
        }
        host.panelOpen.value = true
        syncPostProcessToggle()

        resizeWindow(true)
        if (!wasVisible) {
            // The card's enter fade/slide is the composition's
            // (BubbleOverlayRoot). The window's top derives from the
            // measured card height: the first measure can land before
            // the composition settles into the card, so measure once
            // more on the next frame, when it has.
            mOverlayView?.post {
                if (!mIsDestroyed && isPanelVisible()) resizeWindow(true)
            }
        }

        // Expanding mid-session shows the record row like any other card
        // state: the partials received so far stay recorded in mLastPartial
        // as session data, but the card renders no transcript text.

        updatePillGlyph()
    }

    private fun collapsePanel() {
        // The panel's fade-out bookkeeping (animator cancel, alpha and
        // translation reset) has no counterpart: the composition owns
        // the surface alpha, and the pill's enter fade replays on the
        // switch (BubbleOverlayRoot), as animatePillIn did by hand.
        mHost?.panelOpen?.value = false

        resetBodyToRecordRow()
        mTranscribedResult = null
        setInsertVisible(false)
        resizeWindow(false)

        // The pill settles back at its spot; the snap also re-arms the
        // inactivity timer that rests it there.
        snapToNearestEdge(null)

        mScope.apply()

        updatePillGlyph()
    }

    private fun setActionStripExpanded(expanded: Boolean) {
        if (mHost == null) return
        pushCardState {
            it.copy(
                stripExpanded = expanded,
                chevronRotation = if (expanded) 180f else 0f,
                chevronAnimated = !isTouchExplorationEnabled(),
            )
        }
    }

    private fun resizeWindow(expanded: Boolean) {
        if (mWindowManager == null || mOverlayView == null || mParams == null) return
        val params = mParams ?: return
        try {
            if (expanded) {
                val density = resources.displayMetrics.density
                val screenWidth = resources.displayMetrics.widthPixels
                val margin = (16 * density).toInt()
                val bars = systemBarInsets()
                val statusBar = bars[0]
                val navBar = bars[1]

                var panelWidth = minOf(screenWidth - margin * 2, (420 * density).toInt())
                panelWidth = maxOf(panelWidth, (280 * density).toInt())
                val panelHeight = measurePanelHeight(panelWidth)

                val screenHeight = getRealScreenHeight()
                val bubbleHeight = currentBubbleHeight()
                val bubbleCenterY = mBubbleY + bubbleHeight / 2
                val minTop = statusBar + margin
                val maxTop = screenHeight - navBar - panelHeight - margin - mLastImeHeight
                val desiredTop = bubbleCenterY - panelHeight / 2
                val top = maxOf(minTop, minOf(desiredTop, maxOf(minTop, maxTop)))
                params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                params.width = panelWidth
                params.x = 0
                params.y = top
            } else {
                params.gravity = Gravity.TOP or Gravity.START
                params.width = WindowManager.LayoutParams.WRAP_CONTENT
                params.x = mBubbleX
                params.y = mBubbleY
            }

            applyWindowBlur(expanded)
            mWindowManager?.updateViewLayout(mOverlayView, params)
        } catch (t: Throwable) {
            Log.w(TAG, "resizeWindow failed", t)
        }
    }

    /**
     * The window's blur-behind, decided by the visual phase's
     * [GlassBlurPolicy] and applied by [GlassWindowBlur] (V5): an
     * overlay window blurs what sits behind it when the platform
     * offers cross-window blur (API 31+ and the device's blur
     * setting on), at the kit's radius; otherwise the flag and the
     * radius stay cleared and the glass tint stands alone — the
     * tint paints identically under both mechanisms, so the
     * switch is invisible. Blur stays an expanded-card property,
     * as in the View era: the resting pill's glass is the tint
     * alone. The card's surface alpha follows the same verdict
     * through [OverlayTheming.cardSurfaceAlpha], as before.
     */
    private fun applyWindowBlur(expanded: Boolean) {
        val params = mParams ?: return
        val radiusPx = if (expanded) {
            GlassBlurPolicy.blurBehindRadiusPx(
                GlassWindowKind.OVERLAY,
                Build.VERSION.SDK_INT,
                isCrossWindowBlurAvailable(),
                resources.displayMetrics.density,
            )
        } else {
            0
        }
        GlassWindowBlur.apply(params, radiusPx)
        applyCardSurfaceAlpha(OverlayTheming.cardSurfaceAlpha(expanded, radiusPx > 0))
    }

    private fun isCrossWindowBlurAvailable(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || mWindowManager == null) return false
        try {
            return mWindowManager!!.isCrossWindowBlurEnabled
        } catch (t: Throwable) {
            return false
        }
    }

    private fun applyCardSurfaceAlpha(alpha: Int) {
        pushCardState { it.copy(surfaceAlpha = alpha) }
    }

    internal fun isTouchExplorationEnabled(): Boolean {
        try {
            val am = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager?
            return am != null && am.isTouchExplorationEnabled
        } catch (t: Throwable) {
            return false
        }
    }

    internal fun getRealScreenHeight(): Int {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return mWindowManager!!.currentWindowMetrics.bounds.height()
            }
            val size = Point()
            @Suppress("DEPRECATION")
            mWindowManager!!.defaultDisplay.getRealSize(size)
            return size.y
        } catch (t: Throwable) {
            return resources.displayMetrics.heightPixels
        }
    }

    private fun measurePanelHeight(panelWidth: Int): Int {
        try {
            val widthSpec = View.MeasureSpec.makeMeasureSpec(panelWidth, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            val view = mOverlayView ?: return (280 * resources.displayMetrics.density).toInt()
            view.measure(widthSpec, heightSpec)
            return view.measuredHeight
        } catch (t: Throwable) {
            return (280 * resources.displayMetrics.density).toInt()
        }
    }

    /** The pill's window width, derived from the pushed pill state.
     * The View era measured the laid-out root; the composition's pill
     * is fixed geometry (48 dp pieces, 56 dp waveform, fixed paddings,
     * no text), so the analytic width is the same number — and it is
     * already right in the same frame the surface state changes, where
     * the View era read the pill child's retained layout width after a
     * collapse for the same reason. */
    private fun measureBubbleWidth(): Int {
        val density = resources.displayMetrics.density
        val fallback = (150 * density).toInt()
        val state = mHost?.pillState?.value ?: return fallback
        if (state.restingSurface) {
            var width = restingWindowWidthPx()
            if (state.copyAction != OverlayPillPolicy.CopyAction.HIDDEN) {
                // The M8 copy circle rides next to the square while
                // its window runs: the clamp/drag math must measure
                // the window as painted, circle included.
                width += ((48 + PILL_PIECE_GAP_DP) * density).toInt()
            }
            return width
        }
        val wave = state.glyph == OverlayPillPolicy.Glyph.MIC
            || state.glyph == OverlayPillPolicy.Glyph.BUSY
        val centreWidth = ((if (wave) 56 + 28 else 18 + 28) * density).toInt()
        val rowWidth = OverlayWindowGeometry.threePieceRowWidth(
            centreWidth, state.showsCancel,
            state.rightCircle != OverlayPillPolicy.RightCircle.HIDDEN,
            (48 * density).toInt(), (PILL_PIECE_GAP_DP * density).toInt()
        )
        return OverlayWindowGeometry.windowWidthForRow(
            rowWidth, (PILL_SHADOW_MARGIN_DP * density).toInt()
        )
    }

    /** The pill window's height for the surface currently pushed: the
     * resting square's window (72 dp) or the capsule row's (64 dp) —
     * the two heights the View era's root layout produced. */
    private fun currentBubbleHeight(): Int {
        val state = mHost?.pillState?.value
        return if (state != null && state.restingSurface) {
            restingWindowHeightPx()
        } else {
            pillWindowHeightPx()
        }
    }

    private fun loadBubblePosition() {
        readSavedBubblePosition { saved -> applySavedBubblePosition(saved) }
    }

    private fun applySavedBubblePosition(saved: String?) {
        if (mIsDestroyed || mParams == null) return
        val spot = parseSavedSpot(saved) ?: return
        mBubbleX = spot[0]
        mParams?.x = mBubbleX
        // The saved spot is the user's own, but painting it verbatim
        // under an already-open keyboard buries the bubble until the
        // next IME event — and if the insets callback landed before
        // this read, that event is already spent. Paint it above the
        // keyboard instead; displacedYForKeyboard remembers the spot
        // so the keyboard closing slides the bubble back to it. This
        // path never writes the marker, so the spot itself is kept.
        mBubbleY = displacedYForKeyboard(spot[1], restingWindowHeightPx())
        mParams?.y = mBubbleY
        val restingWidth = restingWindowWidthPx()
        val screenWidth = getRealScreenWidth()
        if (mBubbleX <= 0) {
            mParams?.x = calculateRestingX(true, screenWidth, restingWidth)
            mBubbleX = mParams?.x ?: mBubbleX
            applyRestingAppearance(true)
        } else if (mBubbleX >= screenWidth - restingWidth) {
            mParams?.x = calculateRestingX(false, screenWidth, restingWidth)
            mBubbleX = mParams?.x ?: mBubbleX
            applyRestingAppearance(false)
        }
        updateWindowLayout()
    }

    private fun parseSavedSpot(saved: String?): IntArray? {
        if (saved.isNullOrEmpty()) return null
        val spot = OverlayBubblePosition.parse(
            saved,
            getRealScreenWidth(),
            getRealScreenHeight(),
            restingWindowWidthPx(),
            measureBubbleWidth(),
            restingWindowHeightPx()
        )
        if (spot == null) Log.w(TAG, "Invalid saved bubble position")
        return spot
    }

    private fun readSavedBubblePosition(callback: (String?) -> Unit) {
        val reader = mPositionWriter
        if (reader == null || reader.isShutdown) {
            callback(null)
            return
        }
        reader.execute {
            var saved: String? = null
            try {
                saved = MarkerFileHelper.readString(
                    applicationContext, BUBBLE_POS_MARKER, null
                )
            } catch (t: RuntimeException) {
                Log.w(TAG, "Could not read the bubble position", t)
            }
            val value = saved
            val handler = mMainHandler ?: return@execute
            handler.post {
                if (!mIsDestroyed) callback(value)
            }
        }
    }

    private fun saveBubblePosition() {
        // Every save funnels through here, including ones that land while
        // the keyboard displaces the bubble (destroy, settle, shrink):
        // persist the resting Y (mPreImeY while displaced), never the
        // keyboard-avoidance Y currently painted in mBubbleY.
        mPendingBubblePosition.set(
            OverlayBubblePosition.format(
                mBubbleX, OverlayBubblePosition.restingY(mBubbleY, mPreImeY)
            )
        )
        val writer = mPositionWriter
        if (writer != null && !writer.isShutdown) {
            writer.execute(mWriteBubblePosition)
        }
    }

    internal fun systemBarInsets(): IntArray {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mWindowManager != null) {
            try {
                val insets = mWindowManager!!.currentWindowMetrics.windowInsets
                val bars = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                )
                return intArrayOf(bars.top, bars.bottom)
            } catch (t: Throwable) {
                Log.w(TAG, "WindowMetrics insets unavailable; falling back", t)
            }
        }
        try {
            val anchor = mOverlayView ?: mDismiss.view()
            if (anchor != null) {
                val insets = anchor.rootWindowInsets
                if (insets != null) {
                    @Suppress("DEPRECATION")
                    return intArrayOf(
                        insets.systemWindowInsetTop,
                        insets.systemWindowInsetBottom
                    )
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Root window insets unavailable", t)
        }
        return intArrayOf(0, 0)
    }

    internal fun getRealScreenWidth(): Int {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return mWindowManager!!.currentWindowMetrics.bounds.width()
            }
            val size = Point()
            @Suppress("DEPRECATION")
            mWindowManager!!.defaultDisplay.getRealSize(size)
            return size.x
        } catch (t: Throwable) {
            return resources.displayMetrics.widthPixels
        }
    }

    private fun armHoldToTalk() {
        if (mIsDestroyed || mSession.isRecording() || mSession.isResultPending()
            || mMainHandler == null
        ) return

        if (isTouchExplorationEnabled()) return
        mHoldArmed = true
        mMainHandler?.removeCallbacks(mHoldStartRunnable)
        mMainHandler?.postDelayed(mHoldStartRunnable, HOLD_TO_TALK_DELAY_MS)
    }

    private fun cancelHoldToTalk() {
        mHoldArmed = false
        mMainHandler?.removeCallbacks(mHoldStartRunnable)
    }

    private fun beginHoldRecording() {
        if (!mHoldArmed || mIsDestroyed || mSession.isRecording() || mSession.isResultPending()) {
            mHoldArmed = false
            return
        }
        mHoldArmed = false
        mSession.beginHold()

        startRecordingSession()
    }

    private fun finishHoldRecording() {
        if (!mSession.finishHold()) return
        if (mSession.isRecording()) stopRecordingSession()
    }

    private fun scheduleSessionLimit() {
        if (mMainHandler == null) return
        cancelSessionLimit()
        mMainHandler?.postDelayed(
            mSessionWarningRunnable,
            DictationSessionLimit.WARNING_AT_MS
        )
        mMainHandler?.postDelayed(
            mSessionStopRunnable,
            DictationSessionLimit.LIMIT_MS
        )
    }

    private fun cancelSessionLimit() {
        if (mMainHandler == null) return
        mMainHandler?.removeCallbacks(mSessionWarningRunnable)
        mMainHandler?.removeCallbacks(mSessionStopRunnable)
        mMainHandler?.removeCallbacks(mSessionWarningClearRunnable)
    }

    private fun showSessionLimitWarning() {
        if (mIsDestroyed || !mSession.isRecording()) return
        setStatusText(getString(R.string.floating_session_limit_warning))
        if (mMainHandler != null) {
            mMainHandler?.removeCallbacks(mSessionWarningClearRunnable)
            mMainHandler?.postDelayed(
                mSessionWarningClearRunnable,
                SESSION_WARNING_DISPLAY_MS
            )
        }
    }

    private fun clearSessionLimitWarning() {
        if (mIsDestroyed || !mSession.isRecording()) return
        setStatusText(getString(R.string.ime_listening))
    }

    private fun stopAtSessionLimit() {
        if (mIsDestroyed || !mSession.isRecording()) return
        stopRecordingSession()
    }

    private fun tickBubble() {
        tickBubble(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    internal fun tickBubble(feedbackConstant: Int) {
        val view = mOverlayView ?: return
        try {
            view.performHapticFeedback(feedbackConstant)
        } catch (ignored: Throwable) {
        }
    }

    private fun startRecordingSession() {
        // Engaging with the bubble ends the first-use tutorial: the
        // gestures are being used, so the explanation has done its job.
        dismissTutorial()
        if (mSession.isResultPending()) {
            if (!isPanelVisible()) expandPanel()
            return
        }
        cancelInactivityTimer()
        cancelDeliveryConfirmation()
        // A new session supersedes the copy net: its window closes
        // (settling any clipboard custody) before the mic opens.
        closeCopyWindow()
        val sm = SettingsManager(this)
        if (!AudioDeviceManager.acquireMicrophone(this, sm.getMicMode(), micRouteOwner)) {
            mSession.endHold()
            leaveRestingState(false)
            setStatusText(getString(R.string.mic_bluetooth_unavailable))
            return
        }
        leaveRestingState(false)
        mSession.start()

        tickBubble()
        mLastRawTranscript = null
        mLastPartial = null
        mTranscribedResult = null

        mSessionDictationContext =
            FloatingDictationAccessibilityService.captureActiveContextSnapshot()
        try {
            setEphemeralContext(mSessionDictationContext.toEphemeralContextText())
        } catch (ignored: Throwable) {
        }
        setInsertVisible(false)

        resetBodyToRecordRow()
        pushCardState { it.copy(progressVisible = false) }
        setHintText(getString(R.string.ime_tap_to_stop))
        setStatusText(getString(R.string.ime_listening))
        pushCardState { it.copy(cancelVisible = true) }
        startRecording(File(filesDir, MarkerStore.AUTO_STOP).exists(), mSession.sessionId())
        scheduleSessionLimit()
        refreshChrome()
        clampPillToScreen()
    }

    private fun stopRecordingSession() {
        cancelInactivityTimer()
        cancelSessionLimit()
        mSession.stop()

        tickBubble()
        leaveRestingState(false)
        setStatusText(getString(R.string.floating_status_transcribing))

        updateStopButtonVisibility()
        pushCardState { it.copy(progressVisible = true) }
        setHintText(getString(idleHintRes()))
        refreshChrome()
        AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
        stopRecording()
        // The result is in flight: processing stays on the capsule in both
        // modes (OverlayBubbleMode.opensCardOnProcessing is false) — the
        // dimmed waveform plus the spinner in the right circle, with [X]
        // cancelling the pending result, like the Wispr Flow capsule. The
        // card opens later, on the final text, only if it needs review
        // (deliverFinalText). In expanded mode the card is already open.
        if (OverlayBubbleMode.opensCardOnProcessing(mBubbleMode) && !isPanelVisible()) {
            expandPanel()
        }
    }

    private fun cancelCurrentTranscription() {
        mSession.invalidate()
        cancelSessionLimit()
        resetTranscriptionState()
        mTranscribedResult = null
        try {
            cancelRecording()
        } catch (ignored: Throwable) {
        }
        AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
        PostProcessor.cancelAllFor(this)
        refreshChrome()
        setInsertVisible(false)
        resetIdleChrome(getString(R.string.floating_status_ready))
    }

    /** Returns the card chrome to its idle state after a session ends or fails. */
    private fun resetTranscriptionState() {
        mSession.reset()
        mLastRawTranscript = null
        mLastPartial = null
        mSessionDictationContext = DictationContext.EMPTY
    }

    private fun resetIdleChrome(status: String) {
        pushCardState { it.copy(cancelVisible = false, progressVisible = false) }
        setHintText(getString(idleHintRes()))
        setStatusText(status)
        resetBodyToRecordRow()
        scheduleInactivityTimer()
        mScope.apply()
    }

    private fun hideForNow() {
        if (mIsDestroyed) return
        mSnooze.snooze(System.currentTimeMillis())
        mScope.clearHold()

        if (mSession.isRecording() || mSession.isResultPending()) cancelCurrentTranscription()
        if (isPanelVisible()) collapsePanel()
        mScope.apply()

        refreshNotification()
    }

    private fun leaveSnooze() {
        if (!mSnooze.leave()) return
        refreshNotification()

        mScope.apply()
        // The returning pill re-derives its surface like every other
        // return path: hidden while idle, it comes back as the resting
        // square, never as the capsule row it may have been left in.
        updatePillGlyph()
    }

    private fun scheduleSnoozeReturn(delayMs: Long) {
        if (mMainHandler == null) return
        mMainHandler?.removeCallbacks(mSnoozeReturnRunnable)
        mMainHandler?.postDelayed(mSnoozeReturnRunnable, delayMs)
    }

    /** The card body holds only the record row since the transcript text
     * rendering was removed (2026-12-11): resetting the body means the
     * record row is back and the header stop is re-derived. */
    private fun resetBodyToRecordRow() {
        pushCardState { it.copy(recordRowVisible = true) }
        updateStopButtonVisibility()
    }

    /** Hides the body (the record row) while a delivery confirmation owns
     * the card; the header stop is re-derived for the hidden body. */
    private fun hideBodyContent() {
        pushCardState { it.copy(recordRowVisible = false) }
        updateStopButtonVisibility()
    }

    /** The header stop is visible exactly while a session is recording.
     * Until 2026-12-11 it was gated on the body showing the live
     * transcript (the first partial hid the record row, the body's other
     * stop); with no transcript rendering, the record row stays on screen
     * for the whole session and the header stop simply mirrors the
     * recording state, so a stop surface is always visible in the open
     * card while dictating. In the state model the stop is DERIVED from
     * [BubbleCardState.recording] at composition time, so updating it is
     * pushing that flag — the rule lives in the card, this keeps the
     * flag honest at every point the View era re-derived the stop. */
    private fun updateStopButtonVisibility() {
        pushCardState { it.copy(recording = mSession.isRecording()) }
    }

    private fun keepPanelAboveBottom() {
        if (mIsDestroyed || mParams == null
            || mWindowManager == null || mOverlayView == null
        ) return
        if (!isPanelVisible()) return
        val panelHeight = mOverlayView?.height ?: 0
        if (panelHeight <= 0) return
        val density = resources.displayMetrics.density
        val margin = (16 * density).toInt()
        val bars = systemBarInsets()
        val bottomLimit = getRealScreenHeight() - bars[1] - mLastImeHeight - margin
        val maxTop = maxOf(bars[0] + margin, bottomLimit - panelHeight)
        val params = mParams ?: return
        if (params.y <= maxTop) return
        params.y = maxTop
        updateWindowLayout()
    }

    private fun updateWindowLayout() {
        if (mWindowManager == null || mOverlayView == null || mParams == null) return
        try {
            mWindowManager?.updateViewLayout(mOverlayView, mParams)
        } catch (t: Throwable) {
            Log.w(TAG, "updateViewLayout failed", t)
        }
    }

    /**
     * Reloads the snippet cache on the shared marker-I/O lane when the
     * `snippets` file changed since the last load (a `stat`
     * per call, never a read on the UI thread). The dictation being
     * delivered right now still expands against the previous cache; an
     * edit made in the Snippets screen is picked up by the next dictation
     * at the latest — in practice the reload lands long before that.
     */
    private fun refreshSnippetsAsync() {
        MarkerIo.executor().execute {
            val file = File(filesDir, MarkerStore.SNIPPETS)
            if (file.lastModified() == mSnippetsLoadedMtime) return@execute
            val loaded = SnippetStore.load(filesDir)
            mSnippets = loaded
            mSnippetsLoadedMtime = file.lastModified()
        }
    }

    private fun deliverFinalText(textIn: String) {
        var text = textIn
        // The dictionary already ran inside the engine, right after
        // the deterministic cleanup and before any post-processing
        // (the proximity stage, §8.3): every delivery path converges
        // on this method (raw transcript, post-processing success,
        // post-processing error and the cancel-retry of the raw
        // transcript), and the text arrives corrected on every one.
        // Snippets expand exactly once, here, on the finished text:
        // expanding after any post-processing keeps the saved text
        // verbatim — neither a model nor the corrector ever rewrites
        // an expansion. insertPendingResult / retryPillPaste
        // re-deliver the stored mTranscribedResult directly and never
        // re-enter this method, so nothing can expand twice.
        refreshSnippetsAsync()
        text = SnippetExpander.expand(text, mSnippets) ?: text
        // Wispr-style home (feat/wispr-home): the hook that feeds the
        // on-device dictation history from this surface, recording the
        // final (expanded) text. Runs on a background thread inside
        // DictationHistory.record, so this callback stays O(1).
        // The raw side of the entry is mLastRawTranscript: the transcript
        // exactly as onTextTranscribed received it from the engine —
        // before post-processing and the snippet expansion above (the
        // engine's cleanup and proximity correction have already run
        // on it) — and every path into this method (raw, refined,
        // error fallback, cancel-retry) belongs to that same transcript.
        DictationHistory.record(
            applicationContext, text,
            DictationHistory.SURFACE_BUBBLE, DictationHistory.UNKNOWN_DURATION_MS,
            mLastRawTranscript
        )
        resetTranscriptionState()
        mTranscribedResult = text
        pushCardState { it.copy(progressVisible = false) }
        setHintText(getString(idleHintRes()))
        pushCardState { it.copy(cancelVisible = false) }

        val delivery =
            FloatingDictationAccessibilityService.deliverText(this, text)
        if (delivery == OverlayDelivery.Kind.COPIED) {
            // The dictation landed on the clipboard because there was no
            // usable text field: it also lands in Notes, so the text
            // survives the next clipboard overwrite. The clipboard flow
            // itself (status, paste badge, pill) is untouched — this is
            // the same kind of side hook as the history record above, and
            // NotesStore.record does its I/O on its own thread.
            NotesStore.record(applicationContext, text)
        }
        if (delivery != OverlayDelivery.Kind.FAILED) {
            // M8 safety net: the delivery completed (in the field, or
            // on the clipboard when there was no usable field), so the
            // resting pill offers the copy of this final text for a
            // few seconds — if the text still did not land where the
            // user needed it, one tap puts it on the clipboard by
            // hand. A FAILED delivery opens no window: its text was
            // never delivered, and it already waits behind the card's
            // Insert action below.
            openCopyWindow(text)
        }
        var cardVisible = isPanelVisible()
        if (!cardVisible && OverlayBubbleMode.opensCardOnFinalText(delivery)) {
            // Capsule-first: processing stayed on the pill, and the only
            // final text that still opens the card is one that landed
            // nowhere (FAILED) — an error that needs the card's
            // explanation and its Insert action, which the fall-through
            // below shows. A transcript that landed in the field confirms
            // on the pill, and one that was copied to the clipboard takes
            // the PILL_PASTE path below instead: no card, the pill back
            // to standby with its paste badge, like Wispr Flow.
            expandPanel()
            cardVisible = true
        }
        val action = OverlayDelivery.afterAttempt(delivery, cardVisible)
        if (action == OverlayDelivery.Action.CONFIRM) {
            mTranscribedResult = null
            setInsertVisible(false)
            if (cardVisible) {
                showDeliveryConfirmation(R.string.floating_status_inserted)
            } else {
                // The pill confirms on the resting square, not on the
                // capsule row the session just left: derive the idle
                // surface first (updatePillGlyph repaints it), then swap
                // the check onto it.
                updatePillGlyph()
                showPillDeliveryConfirmation()
            }

            scheduleInactivityTimer()
            mScope.apply()
            return
        }

        if (action == OverlayDelivery.Action.PILL_PASTE) {
            updatePillGlyph()
            scheduleInactivityTimer()
            mScope.apply()
            mHost?.view?.announceForAccessibility(
                getString(R.string.floating_bubble_paste)
            )
            return
        }

        setStatusText(getString(deliveryStatusRes(OverlayDelivery.statusFor(delivery))))

        // The card shows no transcript text (2026-12-11); the result waits
        // in mTranscribedResult behind the Insert action. TalkBack still
        // hears the delivered text once, announced from the status line.
        mHost?.view?.announceForAccessibility(text)
        setInsertVisible(true)
        scheduleInactivityTimer()
        mScope.apply()

        updatePillGlyph()
    }

    @StringRes
    private fun deliveryStatusRes(status: OverlayDelivery.Status): Int {
        if (status == OverlayDelivery.Status.INSERTED) return R.string.floating_status_inserted
        if (status == OverlayDelivery.Status.COPIED) return R.string.floating_status_copied
        return R.string.floating_status_ready
    }

    private fun showDeliveryConfirmation(@StringRes statusRes: Int) {
        cancelDeliveryConfirmation()

        if (!isPanelVisible()) return
        hideBodyContent()
        setStatusText(getString(statusRes))
        mMainHandler?.postDelayed(mDeliveryConfirmRunnable, DELIVERY_CONFIRM_HOLD_MS)
    }

    private fun showPillDeliveryConfirmation() {
        if (mIsDestroyed) return
        val host = mHost ?: return
        val generation = ++mPillConfirmGeneration
        mPillConfirmShowing = true

        // The resting square swaps the Aura mark for the check while
        // the hold runs (BubblePillState.deliveryConfirm); the spinner
        // needs no counterpart — the pushed state already ended the
        // session, so the right circle is hidden. Pill-state pushes
        // stay held while the confirmation shows: updatePillGlyph
        // early-returns, as it did in the View era.
        host.pillState.value = host.pillState.value.copy(deliveryConfirm = true)
        tickBubble(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.KEYBOARD_TAP
            }
        )
        host.view.announceForAccessibility(
            getString(R.string.floating_status_inserted)
        )
        val handler = mMainHandler ?: return
        val previous = mPillConfirmResetRunnable
        if (previous != null) handler.removeCallbacks(previous)
        val reset = Runnable {
            if (mIsDestroyed || generation != mPillConfirmGeneration) return@Runnable
            mPillConfirmResetRunnable = null
            mPillConfirmShowing = false

            refreshChrome()
        }
        mPillConfirmResetRunnable = reset
        handler.postDelayed(reset, PILL_CONFIRM_HOLD_MS)
    }

    private fun fadeOutDeliveryConfirmation() {
        if (mIsDestroyed || mOverlayView == null) return

        if (mSession.isRecording()) return

        if (isTouchExplorationEnabled()) {
            collapsePanel()
            return
        }
        val view = mOverlayView ?: return
        view.animate()
            .alpha(0f)
            .setDuration(DELIVERY_CONFIRM_FADE_MS)
            .withEndAction {
                if (mIsDestroyed || mOverlayView == null) return@withEndAction
                collapsePanel()
                mOverlayView?.animate()?.alpha(1f)?.setDuration(120)?.start()
            }
            .start()
    }

    private fun cancelDeliveryConfirmation() {
        mMainHandler?.removeCallbacks(mDeliveryConfirmRunnable)

        if (mPillConfirmShowing) {
            mPillConfirmShowing = false
            updatePillGlyph()
        }
    }

    private fun insertPendingResult() {
        val text = mTranscribedResult
        if (text == null || text.trim().isEmpty()) return
        val delivery =
            FloatingDictationAccessibilityService.deliverText(this, text)
        if (delivery != OverlayDelivery.Kind.FAILED) {
            mTranscribedResult = null
            setInsertVisible(false)

            showDeliveryConfirmation(deliveryStatusRes(OverlayDelivery.statusFor(delivery)))
            return
        }
        if (!copyTranscriptToClipboard(text)) {
            mTranscribedResult = text
            setInsertVisible(true)
            return
        }
        collapsePanel()
    }

    private fun retryPillPaste() {
        val text = mTranscribedResult
        if (text == null || text.trim().isEmpty()) return
        val delivery =
            FloatingDictationAccessibilityService.deliverText(this, text)
        if (delivery == OverlayDelivery.Kind.INSERTED) {
            mTranscribedResult = null
            updatePillGlyph()
            showPillDeliveryConfirmation()
            scheduleInactivityTimer()
            mScope.apply()
            return
        }
        expandPanel()
        setStatusText(getString(deliveryStatusRes(OverlayDelivery.statusFor(delivery))))
        setInsertVisible(true)
        updatePillGlyph()
    }

    private fun copyTranscriptToClipboard(text: String?): Boolean {
        if (text == null || text.trim().isEmpty()) return false
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager?
            if (cm == null) return false
            cm.setPrimaryClip(
                ClipData.newPlainText(
                    getString(R.string.floating_service_name), text
                )
            )
            UiNotify.shortToast(this, R.string.a11y_copied_to_clipboard)
            return true
        } catch (t: Throwable) {
            Log.w(TAG, "Could not copy the transcript", t)
            return false
        }
    }

    /** Opens the M8 copy window over the just-delivered [text]. A new
     * delivery supersedes a net still open from the previous one: the
     * old window closes first, settling its clipboard custody, so two
     * nets never stack and only the latest text is ever offered. */
    private fun openCopyWindow(text: String) {
        closeCopyWindow()
        mLastDeliveredText = text
        mCopyWindowOpen = true
        mCopyDone = false
        updatePillGlyph()
        mMainHandler?.postDelayed(mCopyWindowRunnable, PILL_COPY_HOLD_MS)
    }

    /** Closes the copy window: the affordance leaves the pill, the
     * held text is dropped, and a copy made during the window settles
     * its clipboard custody. Safe to call when no window is open. */
    private fun closeCopyWindow() {
        mMainHandler?.removeCallbacks(mCopyWindowRunnable)
        val wasOpen = mCopyWindowOpen
        mCopyWindowOpen = false
        mCopyDone = false
        mLastDeliveredText = null
        restoreClipboardCustody()
        if (wasOpen) updatePillGlyph()
    }

    /** The copy circle's tap: an explicit copy of the held final text,
     * and nothing else — never an automatic delivery route, and it
     * never touches the waiting-result paths (the pill's own paste,
     * the card's Insert). The pill's check glyph is the confirmation;
     * no toast rides on top of it. */
    private fun onPillCopyTap() {
        if (mIsDestroyed || !mCopyWindowOpen || mCopyDone) return
        val text = mLastDeliveredText
        if (text == null || text.trim().isEmpty()) return
        if (!copyDeliveredText(text)) return
        mCopyDone = true
        updatePillGlyph()
        mHost?.view?.announceForAccessibility(
            getString(R.string.a11y_copied_to_clipboard)
        )
    }

    /** Writes [text] to the clipboard keeping custody of what was
     * there before (see [mClipboardSavedClip]): the previous clip is
     * read first and kept for the window-end restore. The read is
     * best-effort — a background service's read usually comes back
     * empty on Android 10+ — and a failed write keeps no custody. */
    private fun copyDeliveredText(text: String): Boolean {
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager?
            if (cm == null) return false
            mClipboardSavedClip = try {
                cm.primaryClip
            } catch (t: Throwable) {
                null
            }
            cm.setPrimaryClip(
                ClipData.newPlainText(
                    getString(R.string.floating_service_name), text
                )
            )
            mClipboardCustodyText = text
            return true
        } catch (t: Throwable) {
            Log.w(TAG, "Could not copy the last transcription", t)
            mClipboardSavedClip = null
            mClipboardCustodyText = null
            return false
        }
    }

    /** Settles the M8 clipboard custody when the window ends: if a
     * copy was made and the clipboard still holds exactly that copy,
     * the clip that was there before goes back (Handy: the paste
     * never leaves the transcript behind, and never destroys what
     * the clipboard held). Anything else on the clipboard now is a
     * newer copy of the user's and wins untouched; and when the
     * previous clip could not be read, nothing is restored and
     * nothing is cleared blind — the copied text simply stays, like
     * the clipboard fallback's own copies do. */
    private fun restoreClipboardCustody() {
        val copied = mClipboardCustodyText ?: return
        mClipboardCustodyText = null
        val saved = mClipboardSavedClip
        mClipboardSavedClip = null
        if (saved == null) return
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager?
            if (cm == null) return
            val current = try {
                cm.primaryClip
            } catch (t: Throwable) {
                null
            }
            if (current != null && current.itemCount > 0 &&
                current.getItemAt(0)?.text?.toString() == copied
            ) {
                cm.setPrimaryClip(saved)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not restore the previous clipboard", t)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null && ACTION_STOP == intent.action) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent != null && ACTION_REFRESH_SCOPE == intent.action) {
            leaveSnooze()
            mScope.apply()
            returnToSavedSpot()
            return START_STICKY
        }
        if (intent != null && ACTION_SHOW == intent.action) {
            leaveSnooze()
            mScope.show(true)
            returnToSavedSpot()
            return START_STICKY
        }
        if (intent != null && ACTION_START == intent.action) {
            leaveSnooze()
            mScope.apply()
            returnToSavedSpot()
            return START_STICKY
        }
        checkReapplyTheme()
        return START_STICKY
    }

    private fun checkReapplyTheme() {
        if (mIsDestroyed || mOverlayView == null) return
        val night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this))
        val currentNight = ThemePrefs.isNight(night)
        if (currentNight != mViewIsNight) reapplyTheme()
    }

    private fun attachWindowInsetsListener() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mOverlayView != null) {
            mOverlayView?.setOnApplyWindowInsetsListener { _, insets ->
                val imeHeight = if (insets.isVisible(WindowInsets.Type.ime())) {
                    insets.getInsets(WindowInsets.Type.ime()).bottom
                } else {
                    0
                }
                handleImeVisibility(imeHeight)
                insets
            }
            startImePoller()
        }
    }

    /** The View era's `applyOverlayIconTints`, as state: the tints were
     * read from the theme and painted onto views; the composition reads
     * the theme itself, so what is left is the state those tints were
     * derived FROM — the headset route (the card's mic icon) and the
     * recording flag (dot, waveform and record-circle colours, the
     * header stop, the pulse) — plus the pill snapshot, which the Java
     * method always ended by repainting. */
    private fun refreshChrome() {
        val isBt = AudioDeviceManager.shouldShowHeadsetIcon(this)
        pushCardState {
            it.copy(recording = mSession.isRecording(), headsetIcon = isBt)
        }
        updatePillGlyph()
    }

    private fun motionAllowed(): Boolean {
        return !isTouchExplorationEnabled() && ValueAnimator.areAnimatorsEnabled()
    }

    /** The one policy adapter: derives the pill snapshot from the
     * session state through the same [OverlayPillPolicy] calls, in the
     * same order, that the View era's method made while painting views.
     * Every former `updatePillGlyph()` call site (15) pushes through
     * here, and the composition paints what the snapshot says — same
     * policy in, same pixels out (§11.1). */
    internal fun updatePillGlyph() {
        if (mIsDestroyed) return
        val host = mHost ?: return

        if (mPillConfirmShowing) return
        val cardOpen = isPanelVisible()
        val transcriptWaiting = !cardOpen && mTranscribedResult != null
        val accessibilityMissing = !FloatingDictationAccessibilityService.isEnabled()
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
        // WARNING untouched. The surface itself needs no repaint or
        // window re-wrap any more: the composition derives it from this
        // snapshot and the window wraps the new content on its own
        // layout pass.
        val restSurface = OverlayPillPolicy.restingSurface(
            mSession.isRecording(), mSession.isResultPending(), cardOpen
        )
        host.pillState.value = BubblePillState(
            glyph = if (restSurface) {
                OverlayPillPolicy.restingGlyph()
            } else {
                OverlayPillPolicy.glyph(
                    mSession.isRecording(),
                    mSession.isResultPending(),
                    transcriptWaiting,
                    accessibilityMissing
                )
            },
            restingSurface = restSurface,
            showsCancel = OverlayPillPolicy.showsCancel(
                mSession.isRecording(), mSession.isResultPending()
            ),
            rightCircle = OverlayPillPolicy.rightCircle(
                mSession.isRecording(), mSession.isResultPending()
            ),
            restingBadge = restSurface && OverlayPillPolicy.showsRestingBadge(
                accessibilityMissing
            ),
            pasteBadge = restSurface && OverlayPillPolicy.showsRestingPasteBadge(
                transcriptWaiting
            ),
            announcement = if (restSurface) {
                OverlayPillPolicy.restingAnnouncement(transcriptWaiting, accessibilityMissing)
            } else {
                null
            },
            copyAction = if (restSurface) {
                OverlayPillPolicy.copyAction(mCopyWindowOpen, mCopyDone)
            } else {
                OverlayPillPolicy.CopyAction.HIDDEN
            },
        )
    }

    /** The capsule grows when the actions appear, so a pill docked at the right edge is pulled back. */
    private fun clampPillToScreen() {
        if (mIsDestroyed || mIsResting || mParams == null) return
        if (isPanelVisible()) return
        // A session must never start with the capsule under the
        // keyboard: whatever placement left the pill low (a saved spot
        // painted before the keyboard rose, a settle the avoidance
        // missed), the start lifts it above the keyboard — as a
        // displacement, so the close restore still applies.
        val params = mParams ?: return
        val bubbleHeight = currentBubbleHeight()
        val targetY = displacedYForKeyboard(params.y, bubbleHeight)
        val yMoved = targetY != params.y
        if (yMoved) {
            params.y = targetY
            mBubbleY = targetY
        }
        val maxX = maxOf(0, getRealScreenWidth() - measureBubbleWidth())
        if (params.x <= maxX && params.x >= 0) {
            if (yMoved) updateWindowLayout()
            return
        }
        params.x = maxOf(0, minOf(params.x, maxX))
        mBubbleX = params.x
        updateWindowLayout()
        saveBubblePosition()
    }

    private fun onAccessibilityAvailabilityChanged() {
        if (mIsDestroyed) return
        updatePillGlyph()
        if (!mSession.isRecording() && !mSession.isResultPending()
            && mTranscribedResult == null
        ) {
            setHintText(getString(idleHintRes()))
        }
        mScope.apply()
    }

    @StringRes
    private fun idleHintRes(): Int {
        return if (FloatingDictationAccessibilityService.isEnabled()) {
            R.string.floating_hint_tap_or_hold
        } else {
            R.string.floating_hint_no_accessibility
        }
    }

    private fun reapplyTheme() {
        if (mIsDestroyed || mOverlayView == null || mWindowManager == null) return

        val night = ThemePrefs.wrapForNight(this, ThemePrefs.getMode(this))
        mViewIsNight = ThemePrefs.isNight(night)
        // No re-inflation and no copyChrome: the chrome lives in the
        // host's state (status, switch, strip, mode, tutorial, insert),
        // so a theme change is the darkTheme push (spike R2) plus the
        // blur re-derivation. Alpha, position, resting and scope-hidden
        // survive untouched because nothing is removed or re-added.
        mHost?.darkTheme?.value = mViewIsNight
        refreshChrome()
        applyWindowBlur(isPanelVisible())

        scheduleInactivityTimer()
    }

    private fun isPanelVisible(): Boolean {
        return mHost?.panelOpen?.value == true
    }

    override fun onDestroy() {
        sIsRunning = false
        mIsDestroyed = true

        mSnooze.clear()
        mSession.invalidate()
        mSessionDictationContext = DictationContext.EMPTY
        FloatingDictationAccessibilityService.setFocusListener(null)
        FloatingDictationAccessibilityService.setAvailabilityListener(null)
        mMainHandler?.removeCallbacks(mImePoller)
        mImePollerRunning = false
        // Settle the copy net's clipboard custody before the handler
        // is silenced below: a copy the user made should not outlive
        // the service on the clipboard if it can be put back.
        restoreClipboardCustody()
        cancelInactivityTimer()
        cancelAnimators()
        if (mOverlayView != null) {
            mOverlayView?.animate()?.cancel()
            mOverlayView?.removeCallbacks(null)
        }
        mMainHandler?.removeCallbacksAndMessages(null)

        if (mOverlayView != null) saveBubblePosition()
        mPositionWriter?.shutdown()
        if (mSession.isActive()) {
            mSession.reset()
            try {
                cancelRecording()
            } catch (ignored: Throwable) {
            }
            AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
        }
        try {
            cleanupNative()
        } catch (ignored: Throwable) {
        }
        PostProcessor.cancelAllFor(this)
        if (::mDismiss.isInitialized) mDismiss.destroy()
        if (mOverlayView != null && mWindowManager != null) {
            try {
                if (mOverlayView!!.isAttachedToWindow) {
                    mWindowManager?.removeView(mOverlayView)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to remove overlay view on destroy", t)
            }
        }
        // The host's hard stop, after the removeView, in the order the
        // spike's recipe prescribes: destroy the lifecycle, drop the
        // composition, clear the store.
        mHost?.dispose()
        mHost = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (mIsDestroyed || mOverlayView == null || mParams == null) return
        val oldScreenWidth = if (mLastScreenWidth > 0) mLastScreenWidth else getRealScreenWidth()
        mMainHandler?.post {
            if (mIsDestroyed || mOverlayView == null || mParams == null) return@post
            checkReapplyTheme()
            val newScreenWidth = getRealScreenWidth()
            mLastScreenWidth = newScreenWidth
            if (isPanelVisible()) {
                resizeWindow(true)
            } else {
                leaveRestingState(false)
                val params = mParams ?: return@post
                if (oldScreenWidth > 0 && oldScreenWidth != newScreenWidth) {
                    params.x = (params.x.toLong() * newScreenWidth / oldScreenWidth).toInt()
                }
                snapToNearestEdge(null)
            }
        }
    }

    /** The breathing room every keyboard-aware placement keeps between
     * the bubble's bottom edge and the keyboard's top edge — the same
     * 16 dp the IME avoidance lift and the card use. */
    private fun imeMarginPx(): Int {
        return (16 * resources.displayMetrics.density).toInt()
    }

    /** The best keyboard height known right now: the last height the
     * insets listener reported, or the live WindowManager metrics
     * (API 30+), whichever is taller. Querying the metrics heals a
     * stale [mLastImeHeight] on discrete placements (a focus
     * loss can report the keyboard gone while it is still up). Zero
     * when no keyboard signal exists at all (API 26–29 without
     * accessibility): placements then behave exactly as before. */
    private fun knownImeHeight(): Int {
        return maxOf(mLastImeHeight, currentImeHeight())
    }

    private fun clampYForKeyboard(y: Int, bubbleHeight: Int, imeHeight: Int): Int {
        return OverlayWindowGeometry.clampYAboveKeyboard(
            y, bubbleHeight,
            getRealScreenHeight(), systemBarInsets()[0], imeHeight, imeMarginPx()
        )
    }

    /** The Y a placement may paint while the keyboard is up: the target
     * clamped above the keyboard. When the clamp bites, the
     * undisplaced target is remembered in [mPreImeY] so closing
     * the keyboard slides the bubble back to it through the usual
     * restore — a keyboard displacement never rewrites the user's
     * saved spot, and the bubble returns to it without a jump cut. */
    private fun displacedYForKeyboard(targetY: Int, bubbleHeight: Int): Int {
        val imeHeight = knownImeHeight()
        if (imeHeight <= 0) return targetY
        val clamped = clampYForKeyboard(targetY, bubbleHeight, imeHeight)
        if (clamped != targetY && mPreImeY < 0) mPreImeY = targetY
        return clamped
    }

    private fun applyRestingAppearance(isLeft: Boolean) {
        mIsResting = true
        mIsRestingLeft = isLeft
        // The painters are gone: the resting surface is derived from
        // the pushed pill state, and the window wraps it.
        updatePillGlyph()
        syncBubbleWindowWrap()
    }

    private fun applyPillAppearance() {
        mIsResting = false
        updatePillGlyph()
        syncBubbleWindowWrap()
    }

    /** Window width of the resting pill in pixels: the 56 dp pill plus the
     * shadow margin on both sides. Docking uses the window width, not the
     * pill width, so the piece sits 8 dp inside the edge with its shadow
     * fully visible on either side. */
    private fun restingWindowWidthPx(): Int {
        val density = resources.displayMetrics.density
        return OverlayWindowGeometry.windowWidthForRow(
            (RESTING_PILL_WIDTH_DP * density).toInt(),
            (PILL_SHADOW_MARGIN_DP * density).toInt()
        )
    }

    /** Window height of the resting square in pixels: the 56 dp resting
     * piece plus the shadow margin above and below. */
    private fun restingWindowHeightPx(): Int {
        val density = resources.displayMetrics.density
        return ((RESTING_PILL_HEIGHT_DP + 2 * PILL_SHADOW_MARGIN_DP) * density).toInt()
    }

    /** Window height of the active pill in pixels: the 48 dp row plus the
     * shadow margin above and below. Height fallbacks for the capsule use
     * this, not the resting height: the resting square is taller (56 dp)
     * than the row it replaces. */
    private fun pillWindowHeightPx(): Int {
        val density = resources.displayMetrics.density
        return ((PILL_ROW_HEIGHT_DP + 2 * PILL_SHADOW_MARGIN_DP) * density).toInt()
    }

    private fun syncBubbleWindowWrap() {
        if (mParams != null && mWindowManager != null && mOverlayView != null) {
            mParams?.width = WindowManager.LayoutParams.WRAP_CONTENT
            mParams?.height = WindowManager.LayoutParams.WRAP_CONTENT
            updateWindowLayout()
        }
        updatePillGlyph()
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
    private fun startImePoller() {
        if (mImePollerRunning || mMainHandler == null) return
        mImePollerRunning = true
        mMainHandler?.postDelayed(mImePoller, IME_POLL_INTERVAL_MS)
    }

    /** One poll tick. Without accessibility the WindowManager metrics
     * are the keyboard truth, so a change against the cached height
     * goes through the same path the insets listener feeds. With
     * accessibility enabled, focus events are the truth and the poll
     * stays out of the way. */
    private fun pollImeHeight() {
        if (FloatingDictationAccessibilityService.isEnabled()) return
        val imeHeight = currentImeHeight()
        if (imeHeight != mLastImeHeight) handleImeVisibility(imeHeight)
    }

    private fun handleImeVisibility(imeHeight: Int) {
        if (mIsDestroyed || mWindowManager == null || mOverlayView == null || mParams == null) return
        if (Math.abs(mLastImeHeight - imeHeight) < 15 && (imeHeight == 0 || mLastImeHeight > 0)) return
        val keyboardOpened = mLastImeHeight == 0 && imeHeight > 0
        val keyboardClosed = mLastImeHeight > 0 && imeHeight == 0
        if (keyboardClosed && !FloatingDictationAccessibilityService.isEnabled()
            && currentImeHeight() > 0
        ) {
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
            return
        }
        mLastImeHeight = imeHeight
        if (keyboardOpened) confirmFieldFocusOnKeyboardOpen()
        if (!FloatingDictationAccessibilityService.isEnabled()) {
            // Without accessibility there are no focus events, so the
            // keyboard itself is the scope signal (OverlayScopePolicy):
            // opening it shows the bubble over the field being typed
            // into, closing it steps the bubble aside — with the same
            // hide delay the focus-loss path uses, so a keyboard that
            // comes straight back never flickers the pill. With
            // accessibility enabled this block stays out of the way:
            // focus events drive the scope there, as before.
            if (keyboardOpened) mScope.apply()
            else if (keyboardClosed) mScope.scheduleHide()
        }

        val isPanelOpen = isPanelVisible()
        if (isPanelOpen) {
            // The card keeps its own bottom rule. A pre-keyboard spot is
            // only meaningful while the keyboard is up, though: if it
            // closed behind the card, drop the pending restore instead
            // of letting it fire stale on a later open/close cycle (the
            // pill's spot on collapse comes from mBubbleX/mBubbleY).
            if (keyboardClosed) mPreImeY = -1
            keepPanelAboveBottom()
            return
        }

        val density = resources.displayMetrics.density
        val bubbleHeight = currentBubbleHeight()
        val screenHeight = getRealScreenHeight()
        val statusBar = systemBarInsets()[0]
        val margin = (16 * density).toInt()

        if (imeHeight > 0) {
            val baseY = currentMoveTargetY()
            val targetY = calculateImeAvoidanceY(baseY, bubbleHeight, screenHeight, statusBar, imeHeight, margin)
            if (targetY != mParams?.y) {
                if (mPreImeY < 0) mPreImeY = baseY
                animateToY(targetY)
            }
        } else {
            if (mPreImeY >= 0) {
                val restoreY = mPreImeY
                mPreImeY = -1
                animateToY(restoreY)
            }
        }
    }

    private fun confirmFieldFocusOnKeyboardOpen() {
        if (mIsDestroyed) return
        val focused = FloatingDictationAccessibilityService.probeInputFieldFocused()
        if (focused == null || !focused) return
        mScope.setFieldFocused(true)
        mScope.markStateKnown()
        leaveSnooze()
        mScope.cancelHide()
        mScope.apply()
        if (mIsResting) leaveRestingState(false)
    }

    private fun animateToY(targetY: Int) {
        animateMoveTo(currentMoveTargetX(), targetY, null)
    }

    private fun currentMoveTargetX(): Int {
        if (mMoveTargetValid) return mMoveTargetX
        return mParams?.x ?: 0
    }

    private fun currentMoveTargetY(): Int {
        if (mMoveTargetValid) return mMoveTargetY
        return mParams?.y ?: 0
    }

    private fun animateMoveTo(targetX: Int, targetY: Int, onEnd: (() -> Unit)?) {
        if (!canMoveWindow()) return
        if (targetX == currentMoveTargetX() && targetY == currentMoveTargetY()) {
            onEnd?.invoke()
            return
        }
        cancelAnimators()
        val params = mParams ?: return
        val startX = params.x
        val startY = params.y
        mMoveTargetX = targetX
        mMoveTargetY = targetY
        mMoveTargetValid = true
        val animator = ValueAnimator.ofFloat(0f, 1f)
        mMoveAnimator = animator
        animator.duration = ANCHOR_MOVE_MS
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener { anim ->
            if (!canMoveWindow()) return@addUpdateListener
            val progress = anim.animatedValue as Float
            val x = Math.round(startX + (targetX - startX) * progress)
            val y = Math.round(startY + (targetY - startY) * progress)
            params.x = x
            params.y = y
            if (!isPanelVisible()) {
                mBubbleX = x
                mBubbleY = y
            }
            updateWindowLayout()
        }
        animator.addListener(object : android.animation.AnimatorListenerAdapter() {
            private var mCanceled: Boolean = false

            override fun onAnimationCancel(animation: android.animation.Animator) {
                mCanceled = true
            }

            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (mCanceled || mIsDestroyed) return
                if (mMoveAnimator !== animation) return
                mMoveAnimator = null
                mMoveTargetValid = false
                params.x = targetX
                params.y = targetY
                mBubbleX = targetX
                mBubbleY = targetY
                updateWindowLayout()
                onEnd?.invoke()
            }
        })
        animator.start()
    }

    internal fun scheduleInactivityTimer() {
        cancelInactivityTimer()
        if (mIsDestroyed || mSession.isRecording() || mSession.isResultPending() || mIsResting) return

        if (mScope.isHidden()) return
        if (isPanelVisible()) return
        mMainHandler?.postDelayed(mInactivityRunnable, INACTIVITY_REST_DELAY_MS)
    }

    internal fun cancelInactivityTimer() {
        mMainHandler?.removeCallbacks(mInactivityRunnable)
    }

    internal fun cancelAnimators() {
        mSnapAnimator = cancelAnimator(mSnapAnimator)
        mDockAnimator = cancelAnimator(mDockAnimator)
        cancelMoveAnimator()
    }

    private fun cancelAnimator(animator: ValueAnimator?): ValueAnimator? {
        animator?.cancel()
        return null
    }

    private fun cancelMoveAnimator() {
        mMoveAnimator = cancelAnimator(mMoveAnimator)
        mMoveTargetValid = false
    }

    private fun canMoveWindow(): Boolean {
        return !mIsDestroyed && mWindowManager != null && mOverlayView != null && mParams != null
    }

    private fun currentBubbleWidth(): Int {
        return measureBubbleWidth()
    }

    private fun animateBubbleX(
        startX: Int,
        targetX: Int,
        durationMs: Long,
        interpolator: android.view.animation.Interpolator,
        onFinished: (() -> Unit)?,
    ): ValueAnimator {
        val animator = ValueAnimator.ofInt(startX, targetX)
        animator.duration = durationMs
        animator.interpolator = interpolator
        animator.addUpdateListener { animation ->
            if (!canMoveWindow()) return@addUpdateListener
            val value = animation.animatedValue as Int
            mParams?.x = value
            mBubbleX = value
            updateWindowLayout()
        }
        animator.addListener(object : android.animation.AnimatorListenerAdapter() {
            private var canceled: Boolean = false

            override fun onAnimationCancel(animation: android.animation.Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (mIsDestroyed || canceled) return
                mParams?.x = targetX
                mBubbleX = targetX
                onFinished?.invoke()
            }
        })
        animator.start()
        return animator
    }

    private fun snapToNearestEdge(onEnd: (() -> Unit)?) {
        if (!canMoveWindow()) return
        cancelAnimators()

        val params = mParams ?: return
        val bubbleHeight = currentBubbleHeight()
        val screenWidth = getRealScreenWidth()
        val startX = params.x
        val targetX = calculateNearestEdgeX(startX, currentBubbleWidth(), screenWidth)
        // The snap finalises a position, so it answers to the keyboard
        // too: a release (or a rotation settle) with the keyboard up
        // never parks the bubble behind it.
        val targetY = clampYForKeyboard(params.y, bubbleHeight, knownImeHeight())
        params.y = targetY
        mBubbleY = targetY

        if (startX == targetX) {
            params.x = targetX
            mBubbleX = targetX
            saveBubblePosition()
            updateWindowLayout()
            // A released pill is idle: it lands wearing the resting
            // square immediately, not 2.5 s later with the timer.
            updatePillGlyph()
            onEnd?.invoke()
            scheduleInactivityTimer()
            return
        }
        mSnapAnimator = animateBubbleX(
            startX, targetX, 300,
            android.view.animation.OvershootInterpolator(0.8f)
        ) {
            tickBubble()
            saveBubblePosition()
            updatePillGlyph()
            onEnd?.invoke()
            scheduleInactivityTimer()
        }
    }

    private fun enterRestingState() {
        if (mIsDestroyed || mSession.isRecording() || mSession.isResultPending() || mIsResting) return
        if (isPanelVisible() || mWindowManager == null || mOverlayView == null || mParams == null) return
        cancelInactivityTimer()

        val params = mParams ?: return
        val edgeX = calculateNearestEdgeX(params.x, currentBubbleWidth(), getRealScreenWidth())
        if (params.x != edgeX) {
            snapToNearestEdge { shrinkToRestingState() }
            return
        }
        shrinkToRestingState()
    }

    private fun shrinkToRestingState() {
        if (mIsDestroyed || mSession.isRecording() || mSession.isResultPending() || mIsResting) return
        if (isPanelVisible()) return
        if (!canMoveWindow()) return
        cancelAnimators()

        val params = mParams ?: return
        val bubbleWidth = currentBubbleWidth()
        val screenWidth = getRealScreenWidth()
        val restingWidth = restingWindowWidthPx()
        val isLeft = calculateNearestEdgeX(params.x, bubbleWidth, screenWidth) == 0
        val targetX = calculateRestingX(isLeft, screenWidth, restingWidth)
        params.x = targetX
        mBubbleX = targetX
        applyRestingAppearance(isLeft)
        saveBubblePosition()
    }

    private fun leaveRestingState(animateX: Boolean) {
        cancelInactivityTimer()
        val wasResting = mIsResting
        applyPillAppearance()
        if (!wasResting) return
        cancelAnimators()
        if (!canMoveWindow()) return

        val params = mParams ?: return
        val targetX = calculateNearestEdgeX(params.x, currentBubbleWidth(), getRealScreenWidth())
        if (animateX && params.x != targetX) {
            mDockAnimator = animateBubbleX(
                params.x, targetX, 200,
                DecelerateInterpolator()
            ) { saveBubblePosition() }
        } else {
            params.x = targetX
            mBubbleX = targetX
            saveBubblePosition()
            updateWindowLayout()
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout triggered (type=" + fgsType + ", startId=" + startId + ")")
        stopSelf(startId)
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private external fun initNative(service: FloatingOverlayService)
    private external fun cleanupNative()
    private external fun setEphemeralContext(context: String)
    private external fun startRecording(autoStop: Boolean, sessionId: Int)
    private external fun stopRecording()
    private external fun cancelRecording()

    private fun postForSession(sessionId: Int, body: () -> Unit) {
        if (sessionId != mSession.sessionId()) return
        mMainHandler?.post {
            if (sessionId != mSession.sessionId() || mIsDestroyed) return@post
            body()
        }
    }

    fun onAutoStop(sessionId: Int) {
        postForSession(sessionId) {
            if (mSession.isRecording()) stopRecordingSession()
        }
    }

    fun onStatusUpdate(status: String?) {
        onStatusUpdate(status, mSession.sessionId())
    }

    fun onStatusUpdate(status: String?, sessionId: Int) {
        postForSession(sessionId) {
            mLastStatus = status ?: ""
            if (mLastStatus.startsWith("Error")) {
                val terminal = NativeSessionPolicy.shouldCancelOnTerminalError(
                    mLastStatus, mSession.isRecording(), mSession.isResultPending()
                )
                if (terminal) {
                    // A dictation was in flight and the engine killed
                    // it: the history gains the failed entry (M7c-4),
                    // so the attempt is visible instead of vanishing.
                    // The predicate goes false once the session below
                    // resets, so a repeated error records nothing more.
                    DictationHistory.recordFailed(
                        this@FloatingOverlayService, DictationHistory.SURFACE_BUBBLE
                    )
                    mSession.invalidate()
                    try {
                        cancelRecording()
                    } catch (ignored: Throwable) {
                    }
                }
                val wasRecording = mSession.isRecording()
                mSession.reset()
                cancelSessionLimit()
                if (wasRecording) AudioDeviceManager.releaseMicrophone(this, micRouteOwner)
                refreshChrome()
                // mLastStatus is the raw engine "Error: ..." string: the
                // card shows the localised problem line, the raw text
                // goes to the log.
                Log.w(TAG, "Engine reported a problem: " + mLastStatus)
                resetIdleChrome(getString(R.string.floating_status_problem))
            }
        }
    }

    fun onAudioLevel(level: Float, sessionId: Int) {
        if (sessionId != mSession.sessionId()) return
        mMainHandler?.post {
            if (sessionId == mSession.sessionId() && !mIsDestroyed) {
                mHost?.audioLevel?.value = level
            }
        }
    }

    fun onPartialText(text: String?, sessionId: Int) {
        postForSession(sessionId) {
            if (!mSession.isRecording() || text == null || text.trim().isEmpty()) {
                return@postForSession
            }
            // Only the engine ever produces a partial, and only a streaming
            // model (Nemotron 3.5) does — a non-streaming model (Parakeet V3)
            // never reaches this callback, so nothing here can fake one.
            // The partial is recorded as session data only: the floating
            // card renders no transcript text (2026-12-11), so there is
            // nothing to paint here, in compact or expanded mode alike.
            mLastPartial = text
        }
    }

    /**
     * A dictation that IS the scratch command ("borra eso" / "scratch
     * that", detected natively by [AsrEngineBridge.isScratchCommand]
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
    private fun handleScratchCommand() {
        FloatingDictationAccessibilityService.scratchLastInsertion()
        if (mTranscribedResult != null) {
            mTranscribedResult = null
            setInsertVisible(false)
        }
        resetTranscriptionState()
        resetIdleChrome(getString(R.string.floating_status_deleted))
        mHost?.view?.announceForAccessibility(
            getString(R.string.floating_status_deleted)
        )
    }

    fun onTextTranscribed(text: String?, sessionId: Int) {
        postForSession(sessionId) {
            // A final means something only while its session is
            // still live: reset() settles the session back to IDLE
            // without retiring its id, so a late or duplicated
            // engine callback for an already settled dictation
            // passes the id guard above and would deliver and
            // record a second time. The other callbacks already
            // demand their state (onPartialText asks isRecording);
            // this one now asks for a live session.
            if (!mSession.isActive()) return@postForSession
            if (text == null || text.trim().isEmpty()) {
                resetTranscriptionState()
                resetIdleChrome(getString(R.string.floating_status_ready))
                return@postForSession
            }

            val settings = SettingsManager(this)
            if (settings.isDictationCleanupEnabled
                && AsrEngineBridge.isScratchCommand(text)
            ) {
                // A dictation that IS the scratch command is handled
                // here, before any post-processing: nothing is refined,
                // delivered or recorded — the command takes back this
                // surface's previous delivery instead (see
                // handleScratchCommand).
                handleScratchCommand()
                return@postForSession
            }

            mLastRawTranscript = text
            val dictationContext = mSessionDictationContext

            if (settings.isPostProcessSwitchedOn()) {
                mLastStatus = "Processing..."
                setStatusText(getString(R.string.ime_refining))
                pushCardState { it.copy(progressVisible = true, cancelVisible = true) }
                val processingSessionId = sessionId
                PostProcessor(
                    settings, mMainHandler,
                    BooleanSupplier {
                        processingSessionId == mSession.sessionId() && !mIsDestroyed
                    },
                    this
                )
                    .process(text, dictationContext, object : PostProcessor.PostProcessCallback {
                        override fun onSuccess(refinedText: String) {
                            if (processingSessionId != mSession.sessionId()) return
                            val result = if (refinedText.trim().isNotEmpty()) {
                                refinedText
                            } else {
                                text
                            }
                            deliverFinalText(result)
                        }

                        override fun onError(error: String) {
                            if (processingSessionId != mSession.sessionId()) return
                            deliverFinalText(text)
                        }
                    })
            } else {
                deliverFinalText(text)
            }
        }
    }

    companion object {
        private const val TAG = "FloatingOverlayService"
        private const val CHANNEL_ID = "floating_dictation_channel"
        private const val NOTIFICATION_ID = 404
        private const val SETUP_ERROR_NOTIFICATION_ID = 405
        const val ACTION_START = "com.marodriguezd.auratranscribe.action.START_FLOATING"
        const val ACTION_STOP = "com.marodriguezd.auratranscribe.action.STOP_FLOATING"

        const val ACTION_REFRESH_SCOPE =
            "com.marodriguezd.auratranscribe.action.REFRESH_FLOATING_SCOPE"

        const val ACTION_SHOW =
            "com.marodriguezd.auratranscribe.action.SHOW_FLOATING"
        private const val BUBBLE_POS_MARKER = MarkerStore.FLOATING_BUBBLE_POS
        private const val SNOOZE_MARKER = MarkerStore.FLOATING_SNOOZED

        private const val INACTIVITY_REST_DELAY_MS: Long = 2500L
        private const val ANCHOR_MOVE_MS: Long = 200L
        const val RESTING_PILL_WIDTH_DP: Int = 56

        /** Height of the resting piece: with the 56 dp width it reads as a
         * rounded square carrying the Aura mark, like the Wispr Flow resting
         * bubble carries its brand glyph, instead of a squashed pill. */
        const val RESTING_PILL_HEIGHT_DP: Int = 56

        /** Height of the three-piece pill row (the 48 dp touch-target row). */
        const val PILL_ROW_HEIGHT_DP: Int = 48

        /** Room around the pill row inside the overlay window, so the 6 dp
         * elevation shadow of each piece is drawn instead of clipped at the
         * window edge (Wispr photo _7: three separate floating pieces). */
        const val PILL_SHADOW_MARGIN_DP: Int = 8

        /** Gap between the [X] circle, the centre pill and the [✓] circle. */
        const val PILL_PIECE_GAP_DP: Int = 8
        private const val DELIVERY_CONFIRM_HOLD_MS: Long = 700L
        private const val DELIVERY_CONFIRM_FADE_MS: Long = 180L
        private const val PILL_CONFIRM_HOLD_MS: Long = 1100L

        /** How long the M8 copy safety net stays offered next to the
         * resting pill after a delivery: a few seconds — long enough
         * to notice the text did not land and tap the copy, short
         * enough that the net is clearly tied to that delivery. When
         * it ends, the pill returns to plain rest and the clipboard
         * custody is settled (see [restoreClipboardCustody]). */
        private const val PILL_COPY_HOLD_MS: Long = 5000L
        private const val HOLD_TO_TALK_DELAY_MS: Long = 200L
        private const val SESSION_WARNING_DISPLAY_MS: Long = 4000L

        /** Cadence of the no-accessibility keyboard poll (see
         * [pollImeHeight]): fast enough that the bubble tracks the
         * keyboard within a fraction of a second, slow enough that the
         * WindowManager metrics query stays negligible. */
        private const val IME_POLL_INTERVAL_MS: Long = 400L

        @Volatile
        private var sIsRunning: Boolean = false

        init {
            NativeLibraries.ensureAsrLoaded(TAG, false)
        }

        @JvmStatic
        fun isRunning(): Boolean {
            return sIsRunning
        }

        @JvmStatic
        fun calculateNearestEdgeX(currentX: Int, bubbleWidth: Int, screenWidth: Int): Int {
            return OverlayWindowGeometry.calculateNearestEdgeX(currentX, bubbleWidth, screenWidth)
        }

        @JvmStatic
        fun clampY(y: Int, bubbleHeight: Int, screenHeight: Int, statusBarHeight: Int): Int {
            return OverlayWindowGeometry.clampY(y, bubbleHeight, screenHeight, statusBarHeight)
        }

        @JvmStatic
        fun calculateRestingX(isLeft: Boolean, screenWidth: Int, restingWidth: Int): Int {
            return OverlayWindowGeometry.calculateRestingX(isLeft, screenWidth, restingWidth)
        }

        @JvmStatic
        fun calculateImeAvoidanceY(
            currentY: Int,
            bubbleHeight: Int,
            screenHeight: Int,
            statusBarHeight: Int,
            imeHeight: Int,
            margin: Int,
        ): Int {
            return OverlayWindowGeometry.calculateImeAvoidanceY(
                currentY, bubbleHeight, screenHeight, statusBarHeight, imeHeight, margin
            )
        }
    }
}
