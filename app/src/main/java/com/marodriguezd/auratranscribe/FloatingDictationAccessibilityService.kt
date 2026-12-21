package com.marodriguezd.auratranscribe

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import androidx.annotation.StringRes
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class FloatingDictationAccessibilityService : AccessibilityService() {

    fun interface FocusChangeListener {
        fun onFocusChanged(isEditableFocused: Boolean)
    }

    fun interface AvailabilityListener {
        fun onAvailabilityChanged(available: Boolean)
    }

    private var mLastFocusedNode: AccessibilityNodeInfo? = null

    /** The last text this service inserted into another app's field and
     * the package it went to: the only delivery a later scratch command
     * ("borra eso" dictated on its own) may take back. Recorded by every
     * successful insertion, replaced by the next one and consumed by
     * the scratch that removes it. Guarded by `this`, like
     * [mLastFocusedNode]. */
    private var mLastInsertedText: String? = null
    private var mLastInsertedPackage: String? = null

    private val mEditLock = Any()
    private val mMainHandler = Handler(Looper.getMainLooper())
    private val mLearningExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        val t = Thread(r, "a11y-correction-learner")
        t.isDaemon = true
        t
    }
    private var mEditObservation: CorrectionLearner.ObservationWindow? = null
    private val mEditDebounceRunnable = Runnable { flushEditObservation() }

    @Volatile
    private var mPendingFocusWindowId = -1
    private val mFocusVerifyRunnable = Runnable { verifyInputFocus() }

    @Volatile
    private var mInputMethodPackages: Set<String>? = null
    private var mImePackagesRefreshedAtMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        sInstance = this
        refreshInputMethodPackages()
        notifyAvailabilityListener()
        Log.i(TAG, "FloatingDictationAccessibilityService connected")

        try {
            val fieldFocused = probeInputFieldFocus()
            if (fieldFocused != null) notifyFocusListener(fieldFocused)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not report the focus state on connect", e)
        }
    }

    private fun refreshInputMethodPackages() {
        mImePackagesRefreshedAtMs = SystemClock.elapsedRealtime()
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?
            if (imm == null) return
            val packages = HashSet<String>()
            for (info in imm.enabledInputMethodList) {
                val pkg = info.packageName
                if (pkg != null) packages.add(pkg)
            }
            mInputMethodPackages = packages
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not list the enabled keyboards", e)
        }
    }

    /** The keyboard-package cache used to be built once, at
     *  connect (B6): a keyboard enabled later never entered it
     *  (its events stopped being filtered as a keyboard's) and a
     *  removed one stayed filtered forever. Events now refresh it
     *  at most once per interval. */
    private fun maybeRefreshInputMethodPackages() {
        if (SystemClock.elapsedRealtime() - mImePackagesRefreshedAtMs < IME_PACKAGES_REFRESH_MS) return
        refreshInputMethodPackages()
    }

    private fun isInputMethodPackage(pkg: CharSequence?): Boolean {
        if (pkg == null) return false
        val packages = mInputMethodPackages
        return packages != null && packages.contains(pkg.toString())
    }

    private fun isOwnActivityWindow(className: CharSequence?): Boolean {
        if (className == null) return false
        val name = className.toString()
        return name.startsWith(packageName + ".") && name.endsWith("Activity")
    }

    private fun scheduleInputFocusVerification(windowId: Int) {
        mPendingFocusWindowId = windowId
        mMainHandler.removeCallbacks(mFocusVerifyRunnable)
        mMainHandler.postDelayed(mFocusVerifyRunnable, FOCUS_VERIFY_DELAY_MS)
    }

    private fun cancelInputFocusVerification() {
        mMainHandler.removeCallbacks(mFocusVerifyRunnable)
        mPendingFocusWindowId = -1
    }

    private fun verifyInputFocus() {
        val expectedWindowId = mPendingFocusWindowId
        mPendingFocusWindowId = -1
        var field: AccessibilityNodeInfo? = null
        try {
            field = findUsableInputField(expectedWindowId)
            if (field == null) return
            Log.i(TAG, "input focus verified on a text field")

            setLastFocusedNode(field)
            field = null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not verify the input focus", e)
        } finally {
            release(field)
        }
    }

    private fun findUsableInputField(expectedWindowId: Int): AccessibilityNodeInfo? {
        var rootNode: AccessibilityNodeInfo? = null
        var focusedNode: AccessibilityNodeInfo? = null
        try {
            rootNode = rootInActiveWindow
            if (rootNode == null) return null
            focusedNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focusedNode == null) return null
            val pkgSeq = focusedNode.packageName
            val ownPackage = pkgSeq != null && packageName.contentEquals(pkgSeq)
            var windowId = -1
            var widthPx = 0
            var heightPx = 0
            try {
                windowId = focusedNode.windowId
            } catch (ignored: RuntimeException) {
            }
            try {
                val bounds = Rect()
                focusedNode.getBoundsInScreen(bounds)
                widthPx = bounds.width()
                heightPx = bounds.height()
            } catch (ignored: RuntimeException) {
            }
            val sameWindow = expectedWindowId < 0 || windowId == expectedWindowId

            if (!sameWindow || !InputFieldHeuristic.isUsableTextField(
                    ownPackage,
                    focusedNode.isEditable,
                    focusedNode.isEnabled,
                    focusedNode.isPassword,
                    focusedNode.inputType,
                    widthPx,
                    heightPx,
                )
            ) {
                return null
            }
            val result = focusedNode
            focusedNode = null
            return result
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not read the input focus", e)
            return null
        } finally {
            release(focusedNode)
            release(rootNode)
        }
    }

    private fun probeInputFieldFocus(): Boolean? {
        var rootNode: AccessibilityNodeInfo? = null
        var field: AccessibilityNodeInfo? = null
        try {
            rootNode = rootInActiveWindow
            if (rootNode == null) return null

            field = findUsableInputField(-1)
            return field != null
        } finally {
            release(field)
            release(rootNode)
        }
    }

    override fun onUnbind(intent: Intent): Boolean {
        if (sInstance === this) sInstance = null
        cancelEditObservation()
        // A focus verification scheduled just before the unbind
        // must not fire into an unbound service (B5): onDestroy
        // already cancelled it; the unbind now does too.
        cancelInputFocusVerification()
        clearLastFocusedNode()
        notifyAvailabilityListener()
        Log.i(TAG, "FloatingDictationAccessibilityService unbound")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (sInstance === this) sInstance = null
        cancelEditObservation()
        mMainHandler.removeCallbacks(mFocusVerifyRunnable)
        mLearningExecutor.shutdown()
        clearLastFocusedNode()
        notifyAvailabilityListener()
        super.onDestroy()
        Log.i(TAG, "FloatingDictationAccessibilityService destroyed")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        maybeRefreshInputMethodPackages()
        try {
            if (event == null) return
            val eventPkg = event.packageName
            val eventType = event.eventType
            if (handleOwnPackageEvent(eventPkg, eventType, event.className)) return
            if (isInputMethodPackage(eventPkg)) return

            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                if (WindowStateFocusPolicy.onWindowStateChanged(eventPkg, event.className)
                    == WindowStateFocusPolicy.ACTION_KEEP_AND_REVERIFY
                ) {
                    // A transient system window (the clipboard overlay
                    // SystemUI raises over our own paste, above all) is
                    // not the field going away: keep the tracked field
                    // and the edit observation, and re-verify the focus
                    // once the window settles — the field is still
                    // there, and the re-check re-asserts it.
                    scheduleInputFocusVerification(-1)
                    return
                }
                flushEditObservation()
                clearLastFocusedNode()
                return
            }
            if (eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                handleTextChangedEvent(event, eventPkg)
                return
            }
            // Selection changes are not consumed: they used to feed the
            // caret anchor, which the 2026-12-14 positioning spec
            // removed — the bubble never follows the caret any more.
            if (eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) handleViewFocusedEvent(event)
        } catch (t: RuntimeException) {
            Log.w(TAG, "Error handling accessibility event", t)
        }
    }

    private fun handleOwnPackageEvent(
        eventPkg: CharSequence?,
        eventType: Int,
        className: CharSequence?,
    ): Boolean {
        if (eventPkg == null || !packageName.contentEquals(eventPkg)) return false
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            && isOwnActivityWindow(className)
        ) {
            notifyFocusListener(false)
        }
        return true
    }

    private fun handleViewFocusedEvent(event: AccessibilityEvent) {
        val source = event.source
        if (source == null) {
            scheduleInputFocusVerification(-1)
            return
        }
        val sourcePkg = source.packageName
        if (sourcePkg != null && packageName.contentEquals(sourcePkg)) {
            release(source)
            return
        }
        if (source.isEditable && source.isEnabled && !source.isPassword
            && !InputFieldHeuristic.isDigitalField(source.inputType)
        ) {
            cancelInputFocusVerification()
            // The store retains the node beyond this dispatch, and
            // on API < 33 the event's source belongs to the
            // framework and may be recycled under it: hand over a
            // copy, as findInsertTarget already does.
            setLastFocusedNode(copyOf(source))
            return
        }
        var sourceWindowId = -1
        try {
            sourceWindowId = source.windowId
            Log.i(TAG, "focus left the field: " + source.className)
        } catch (ignored: RuntimeException) {
        }
        release(source)
        notifyFocusListener(false)
        scheduleInputFocusVerification(sourceWindowId)
    }

    override fun onInterrupt() {
        Log.w(TAG, "FloatingDictationAccessibilityService interrupted")
    }

    private fun setLastFocusedNode(node: AccessibilityNodeInfo?) {
        synchronized(this) {
            if (mLastFocusedNode != null) release(mLastFocusedNode)
            mLastFocusedNode = node
        }
        if (node != null) notifyFocusListener(true)
    }

    private fun clearLastFocusedNode() {
        var cleared = false
        synchronized(this) {
            if (mLastFocusedNode != null) {
                release(mLastFocusedNode)
                mLastFocusedNode = null
                cleared = true
            }
        }
        if (cleared) notifyFocusListener(false)
    }

    fun captureContextSnapshot(): DictationContext {
        var ownPackage: String? = null
        try {
            ownPackage = packageName
        } catch (ignored: RuntimeException) {
        }

        var rootNode: AccessibilityNodeInfo? = null
        var focusedNode: AccessibilityNodeInfo? = null
        try {
            rootNode = rootInActiveWindow
            if (rootNode != null) {
                focusedNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (focusedNode == null) {
                    focusedNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                }
                if (focusedNode != null) {
                    val fromActive = extractContextFromNode(focusedNode, ownPackage)
                    if (!fromActive.isEmpty()) return fromActive
                }
            }
        } catch (ignored: RuntimeException) {
        } finally {
            release(focusedNode)
            release(rootNode)
        }

        synchronized(this) {
            val node = mLastFocusedNode ?: return DictationContext.EMPTY
            try {
                node.refresh()
                return extractContextFromNode(node, ownPackage)
            } catch (e: RuntimeException) {
                return DictationContext.EMPTY
            }
        }
    }

    fun performInsert(text: CharSequence?): OverlayDelivery.Kind {
        if (text == null || text.length == 0) return OverlayDelivery.Kind.FAILED
        val targetNode = findInsertTarget()
        try {
            if (tryInsertText(targetNode, text)) return OverlayDelivery.Kind.INSERTED
        } finally {
            if (targetNode != null) release(targetNode)
        }
        return if (copyToClipboardFallback(this, text)) {
            OverlayDelivery.Kind.COPIED
        } else {
            OverlayDelivery.Kind.FAILED
        }
    }

    private fun findInsertTarget(): AccessibilityNodeInfo? {
        var rootNode: AccessibilityNodeInfo? = null
        try {
            rootNode = rootInActiveWindow
            if (rootNode != null) {
                var target = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (target == null) target = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                if (target != null) return target
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Error finding focus node in active window", e)
        } finally {
            release(rootNode)
        }
        synchronized(this) {
            return if (mLastFocusedNode != null) copyOf(mLastFocusedNode) else null
        }
    }

    private fun tryInsertText(targetNode: AccessibilityNodeInfo?, text: CharSequence): Boolean {
        try {
            if (targetNode != null && targetNode.isEditable && targetNode.isEnabled) {
                val isPassword = targetNode.isPassword
                val targetPkg = packageOf(targetNode)
                val ownPkg = ownPackageName()
                // A correction still pending on the previous insertion
                // is evaluated, not discarded, before this insertion
                // supersedes its window; flushing first also keeps the
                // paste's own text-changed event out of the old window.
                flushEditObservation()
                if (setClipboardSafely(this, text)
                    && targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                ) {
                    Log.i(TAG, "Inserted text via ACTION_PASTE")
                    observeInsertion(isPassword, targetPkg, ownPkg, text)
                    recordLastInsertion(isPassword, targetPkg, ownPkg, text)
                    // Our own paste is what raises the system's
                    // clipboard overlay over the field: re-verify the
                    // focus scope once it settles, so the bubble's
                    // visibility is re-derived from the field that is
                    // really still focused instead of from whatever
                    // the overlay's window events suggested.
                    scheduleInputFocusVerification(-1)
                    return true
                }
                if (insertWithSetText(targetNode, text)) {
                    Log.i(TAG, "Inserted text via ACTION_SET_TEXT at cursor")
                    observeInsertion(isPassword, targetPkg, ownPkg, text)
                    recordLastInsertion(isPassword, targetPkg, ownPkg, text)
                    return true
                }
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Error performing accessibility action", e)
        }
        return false
    }

    private fun ownPackageName(): String {
        try {
            return packageName
        } catch (ignored: RuntimeException) {
            return ""
        }
    }

    private fun observeInsertion(
        isPassword: Boolean,
        targetPkg: String,
        ownPkg: String,
        text: CharSequence,
    ) {
        if (isPassword || targetPkg.isEmpty() || targetPkg == ownPkg) return
        startEditObservation(text.toString(), targetPkg)
    }

    private fun recordLastInsertion(
        isPassword: Boolean,
        targetPkg: String,
        ownPkg: String,
        text: CharSequence,
    ) {
        if (isPassword || targetPkg.isEmpty() || targetPkg == ownPkg) return
        synchronized(this) {
            mLastInsertedText = text.toString()
            mLastInsertedPackage = targetPkg
        }
    }

    private fun performScratch(): Boolean {
        val insertedText: String?
        val insertedPackage: String?
        synchronized(this) {
            insertedText = mLastInsertedText
            insertedPackage = mLastInsertedPackage
        }
        if (insertedText == null || insertedPackage == null) return false
        val targetNode = findInsertTarget()
        try {
            if (targetNode == null || !targetNode.isEditable || !targetNode.isEnabled
                || targetNode.isPassword
            ) {
                return false
            }
            if (insertedPackage != packageOf(targetNode)) return false
            targetNode.refresh()
            val currentSeq = targetNode.text
            val current = currentSeq?.toString() ?: ""
            val removal = ScratchDeletion.withoutLastInsertion(current, insertedText)
            if (removal == null) return false
            // The removal is the command's doing, not a user edit: the
            // correction learner must not read it as a correction.
            cancelEditObservation()
            val args = Bundle()
            args.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, removal.text,
            )
            if (!targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                return false
            }
            val selArgs = Bundle()
            selArgs.putInt(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, removal.caret,
            )
            selArgs.putInt(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, removal.caret,
            )
            targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            synchronized(this) {
                if (insertedText == mLastInsertedText) {
                    mLastInsertedText = null
                    mLastInsertedPackage = null
                }
            }
            Log.i(TAG, "Scratch removed the last insertion")
            return true
        } catch (e: RuntimeException) {
            Log.e(TAG, "Error performing scratch removal", e)
            return false
        } finally {
            if (targetNode != null) release(targetNode)
        }
    }

    private fun startEditObservation(insertedText: String?, targetPackage: String) {
        if (insertedText == null || insertedText.trim().isEmpty()) return
        // The outgoing window is evaluated before it is superseded:
        // a correction the debounce has not flushed yet still teaches.
        flushEditObservation()
        synchronized(mEditLock) {
            // The accessibility path observes for the field session,
            // not for a span of seconds: the old insertion-anchored
            // deadline (30 s, slid only by an edit that had already
            // landed) silently dropped every correction made after
            // re-reading the text at a human pace. The window is
            // session-anchored — this service ends it by evaluating on
            // window-state change or supersession, or cancelling on
            // unbind — and the 30 s survives only as the post-edit
            // slide. The IME's own observer keeps the default window —
            // that file is frozen.
            mEditObservation = CorrectionLearner.ObservationWindow(
                insertedText, targetPackage, SystemClock.elapsedRealtime(),
                CorrectionLearner.ACCESSIBILITY_OBSERVATION_WINDOW_MS, true, true,
            )
        }
    }

    private fun handleTextChangedEvent(event: AccessibilityEvent, eventPkg: CharSequence?) {
        if (eventPkg == null) return
        val now = SystemClock.elapsedRealtime()
        synchronized(mEditLock) {
            if (mEditObservation == null) return
            if (!mEditObservation!!.getTargetPackage().contentEquals(eventPkg)) return
            if (mEditObservation!!.isExpired(now)) {
                mEditObservation!!.cancel()
                mEditObservation = null
                mMainHandler.removeCallbacks(mEditDebounceRunnable)
                return
            }
        }

        var updatedText: String? = null
        var source: AccessibilityNodeInfo? = null
        try {
            source = event.source
            if (source != null) {
                if (source.isPassword || !source.isEditable) {
                    cancelEditObservation()
                    return
                }
                val t = source.text
                if (t != null) updatedText = t.toString()
            }
        } catch (ignored: RuntimeException) {
        } finally {
            release(source)
        }

        if (updatedText == null) {
            val texts = event.text
            if (texts != null && !texts.isEmpty()) {
                val sb = StringBuilder()
                for (cs in texts) if (cs != null) sb.append(cs)
                updatedText = sb.toString()
            }
        }
        if (updatedText == null || updatedText.isEmpty()) return

        synchronized(mEditLock) {
            if (mEditObservation != null && mEditObservation!!.onEdit(updatedText, now)) {
                mMainHandler.removeCallbacks(mEditDebounceRunnable)
                mMainHandler.postDelayed(mEditDebounceRunnable, CorrectionLearner.DEBOUNCE_MS)
            }
        }
    }

    private fun flushEditObservation() {
        val window: CorrectionLearner.ObservationWindow?
        synchronized(mEditLock) {
            mMainHandler.removeCallbacks(mEditDebounceRunnable)
            window = mEditObservation
            mEditObservation = null
        }
        if (window == null) return
        val observed = window.consumeForEvaluation()
        if (observed == null || mLearningExecutor.isShutdown) return
        val original = window.getOriginalInserted()
        val appContext = applicationContext
        try {
            mLearningExecutor.execute {
                if (SettingsManager(appContext).isAutoLearnWordsEnabled) {
                    CorrectionLearner(appContext.filesDir)
                        .recordObservation(original, observed)
                }
            }
        } catch (ignored: RuntimeException) {
        }
    }

    private fun cancelEditObservation() {
        synchronized(mEditLock) {
            mMainHandler.removeCallbacks(mEditDebounceRunnable)
            if (mEditObservation != null) {
                mEditObservation!!.cancel()
                mEditObservation = null
            }
        }
    }

    companion object {
        private const val TAG = "FloatingAccessibility"
        private const val CLIP_LABEL = "transcribed_text"
        private const val FOCUS_VERIFY_DELAY_MS = 150L
        private const val IME_PACKAGES_REFRESH_MS = 30000L

        @Volatile
        private var sInstance: FloatingDictationAccessibilityService? = null

        @Volatile
        private var sFocusListener: FocusChangeListener? = null

        @Volatile
        private var sAvailabilityListener: AvailabilityListener? = null

        @JvmStatic
        fun setFocusListener(listener: FocusChangeListener?) {
            sFocusListener = listener
        }

        @JvmStatic
        fun setAvailabilityListener(listener: AvailabilityListener?) {
            sAvailabilityListener = listener
        }

        private fun notifyAvailabilityListener() {
            val l = sAvailabilityListener
            if (l != null) l.onAvailabilityChanged(isEnabled())
        }

        private fun notifyFocusListener(isEditableFocused: Boolean) {
            val l = sFocusListener
            if (l != null) l.onFocusChanged(isEditableFocused)
        }

        @JvmStatic
        fun getInstance(): FloatingDictationAccessibilityService? {
            return sInstance
        }

        @JvmStatic
        fun isEnabled(): Boolean {
            return sInstance != null
        }

        @JvmStatic
        fun probeInputFieldFocused(): Boolean? {
            val service = sInstance ?: return null
            return service.probeInputFieldFocus()
        }

        @JvmStatic
        fun captureActiveContextSnapshot(): DictationContext {
            val service = sInstance
            return if (service != null) service.captureContextSnapshot() else DictationContext.EMPTY
        }

        /**
         * Takes back the last insertion this service made into another
         * app's field — the bubble's answer to a dictation that IS the
         * scratch command. Only the recorded insertion can go: the
         * focused field must still belong to the same package and still
         * hold the inserted text in a shape [ScratchDeletion] accepts,
         * so a scratch can never delete text the user wrote or edited
         * after dictating. Returns whether anything was removed.
         */
        @JvmStatic
        fun scratchLastInsertion(): Boolean {
            val service = sInstance ?: return false
            return service.performScratch()
        }

        @JvmStatic
        fun extractContextFromText(
            appPackage: String?,
            fullText: String?,
            selStart: Int,
            selEnd: Int,
        ): DictationContext {
            return TextFieldSelection.extract(appPackage, fullText, selStart, selEnd)
        }

        @JvmStatic
        fun deliverText(context: Context?, text: CharSequence?): OverlayDelivery.Kind {
            if (text == null || text.length == 0) return OverlayDelivery.Kind.FAILED
            val service = sInstance
            if (service != null) return service.performInsert(text)

            return if (copyToClipboardFallback(context, text)) {
                OverlayDelivery.Kind.COPIED
            } else {
                OverlayDelivery.Kind.FAILED
            }
        }

        @JvmStatic
        fun copyToClipboardFallback(context: Context?, text: CharSequence?): Boolean {
            if (context == null || text == null || text.length == 0) return false
            val appContext = context.applicationContext
            if (!setClipboardSafely(appContext, text)) {
                Log.e(TAG, "Neither accessibility insertion nor the clipboard write succeeded")
                toast(appContext, R.string.accessibility_paste_failed)
                return false
            }
            toast(appContext, R.string.a11y_copied_to_clipboard)
            return true
        }

        @JvmStatic
        fun insertAtSelection(
            existing: String?,
            selStart: Int,
            selEnd: Int,
            insert: String?,
        ): String {
            return TextFieldSelection.insertAtSelection(existing, selStart, selEnd, insert)
        }

        @JvmStatic
        fun caretAfterInsert(existing: String?, selStart: Int, selEnd: Int, insertLength: Int): Int {
            return TextFieldSelection.caretAfterInsert(existing, selStart, selEnd, insertLength)
        }

        private fun release(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                try {
                    @Suppress("DEPRECATION")
                    node.recycle()
                } catch (e: RuntimeException) {
                }
            }
        }

        private fun copyOf(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                try {
                    @Suppress("DEPRECATION")
                    return AccessibilityNodeInfo.obtain(node)
                } catch (e: RuntimeException) {
                    return null
                }
            }
            return node
        }

        private fun extractContextFromNode(
            node: AccessibilityNodeInfo?,
            ownPackage: String?,
        ): DictationContext {
            if (node == null) return DictationContext.EMPTY
            val pkgSeq = node.packageName
            val pkg = pkgSeq?.toString() ?: ""
            if (ownPackage != null && ownPackage == pkg) return DictationContext.EMPTY
            if (!node.isEditable || !node.isEnabled) return DictationContext.EMPTY
            if (node.isPassword) return DictationContext.of(pkg, "", "")
            val textSeq = node.text
            val fullText = textSeq?.toString() ?: ""
            val selStart = node.textSelectionStart
            val selEnd = node.textSelectionEnd
            return extractContextFromText(pkg, fullText, selStart, selEnd)
        }

        private fun packageOf(node: AccessibilityNodeInfo): String {
            val pkg = node.packageName
            return pkg?.toString() ?: ""
        }

        private fun insertWithSetText(node: AccessibilityNodeInfo, text: CharSequence): Boolean {
            node.refresh()
            val selStart = node.textSelectionStart
            val selEnd = node.textSelectionEnd
            val existing = node.text
            val base = existing?.toString() ?: ""
            val combined = insertAtSelection(base, selStart, selEnd, text.toString())
            val caret = caretAfterInsert(base, selStart, selEnd, text.length)
            val args = Bundle()
            args.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined,
            )
            if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
            val selArgs = Bundle()
            selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, caret)
            selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, caret)
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            return true
        }

        private fun setClipboardSafely(context: Context, text: CharSequence): Boolean {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager?
                if (cm == null) return false
                val clip = ClipData.newPlainText(CLIP_LABEL, text)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val extras = android.os.PersistableBundle()
                    extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    clip.description.extras = extras
                }
                cm.setPrimaryClip(clip)
                return true
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not write to the clipboard", e)
                return false
            }
        }

        private fun toast(appContext: Context, @StringRes resId: Int) {
            Handler(Looper.getMainLooper()).post {
                try {
                    UiNotify.shortToast(appContext, resId)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Could not show the toast", e)
                }
            }
        }
    }
}
