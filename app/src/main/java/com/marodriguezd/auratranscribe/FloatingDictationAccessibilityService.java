package com.marodriguezd.auratranscribe;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import androidx.annotation.StringRes;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FloatingDictationAccessibilityService extends AccessibilityService {
    private static final String TAG = "FloatingAccessibility";
    private static final String CLIP_LABEL = "transcribed_text";
    private static volatile FloatingDictationAccessibilityService sInstance = null;
    private AccessibilityNodeInfo mLastFocusedNode = null;

    /** The last text this service inserted into another app's field and
     * the package it went to: the only delivery a later scratch command
     * ("borra eso" dictated on its own) may take back. Recorded by every
     * successful insertion, replaced by the next one and consumed by
     * the scratch that removes it. Guarded by {@code this}, like
     * {@link #mLastFocusedNode}. */
    private String mLastInsertedText = null;
    private String mLastInsertedPackage = null;

    private final Object mEditLock = new Object();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mLearningExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "a11y-correction-learner");
        t.setDaemon(true);
        return t;
    });
    private CorrectionLearner.ObservationWindow mEditObservation = null;
    private final Runnable mEditDebounceRunnable = this::flushEditObservation;
    private static final long FOCUS_VERIFY_DELAY_MS = 150L;
    private volatile int mPendingFocusWindowId = -1;
    private final Runnable mFocusVerifyRunnable = this::verifyInputFocus;

    public interface FocusChangeListener {
        void onFocusChanged(boolean isEditableFocused);
    }

    private static volatile FocusChangeListener sFocusListener = null;

    public static void setFocusListener(FocusChangeListener listener) {
        sFocusListener = listener;
    }

    public interface AvailabilityListener {
        void onAvailabilityChanged(boolean available);
    }

    private static volatile AvailabilityListener sAvailabilityListener = null;

    public static void setAvailabilityListener(AvailabilityListener listener) {
        sAvailabilityListener = listener;
    }

    private static void notifyAvailabilityListener() {
        AvailabilityListener l = sAvailabilityListener;
        if (l != null) l.onAvailabilityChanged(isEnabled());
    }

    public interface CaretMoveListener {
        void onCaretMoved();
    }

    private static volatile CaretMoveListener sCaretMoveListener = null;

    public static void setCaretMoveListener(CaretMoveListener listener) {
        sCaretMoveListener = listener;
    }

    public static FloatingDictationAccessibilityService getInstance() {
        return sInstance;
    }

    public static boolean isEnabled() {
        return sInstance != null;
    }

    private volatile Set<String> mInputMethodPackages = null;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        refreshInputMethodPackages();
        notifyAvailabilityListener();
        Log.i(TAG, "FloatingDictationAccessibilityService connected");

        try {
            Boolean fieldFocused = probeInputFieldFocus();
            if (fieldFocused != null) notifyFocusListener(fieldFocused);
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not report the focus state on connect", e);
        }
    }

    private void refreshInputMethodPackages() {
        try {
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm == null) return;
            HashSet<String> packages = new HashSet<>();
            for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                String pkg = info.getPackageName();
                if (pkg != null) packages.add(pkg);
            }
            mInputMethodPackages = packages;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not list the enabled keyboards", e);
        }
    }

    private boolean isInputMethodPackage(CharSequence pkg) {
        if (pkg == null) return false;
        Set<String> packages = mInputMethodPackages;

        return packages != null && packages.contains(pkg.toString());
    }

    private boolean isOwnActivityWindow(CharSequence className) {
        if (className == null) return false;
        String name = className.toString();
        return name.startsWith(getPackageName() + ".") && name.endsWith("Activity");
    }

    private void scheduleInputFocusVerification(int windowId) {
        mPendingFocusWindowId = windowId;
        mMainHandler.removeCallbacks(mFocusVerifyRunnable);
        mMainHandler.postDelayed(mFocusVerifyRunnable, FOCUS_VERIFY_DELAY_MS);
    }

    private void cancelInputFocusVerification() {
        mMainHandler.removeCallbacks(mFocusVerifyRunnable);
        mPendingFocusWindowId = -1;
    }

    private void verifyInputFocus() {
        final int expectedWindowId = mPendingFocusWindowId;
        mPendingFocusWindowId = -1;
        AccessibilityNodeInfo field = null;
        try {
            field = findUsableInputField(expectedWindowId);
            if (field == null) return;
            Log.i(TAG, "input focus verified on a text field");

            setLastFocusedNode(field);
            field = null;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not verify the input focus", e);
        } finally {
            release(field);
        }
    }

    private AccessibilityNodeInfo findUsableInputField(int expectedWindowId) {
        AccessibilityNodeInfo rootNode = null;
        AccessibilityNodeInfo focusedNode = null;
        try {
            rootNode = getRootInActiveWindow();
            if (rootNode == null) return null;
            focusedNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (focusedNode == null) return null;
            CharSequence pkgSeq = focusedNode.getPackageName();
            boolean ownPackage = pkgSeq != null && getPackageName().contentEquals(pkgSeq);
            int windowId = -1;
            int widthPx = 0;
            int heightPx = 0;
            try {
                windowId = focusedNode.getWindowId();
            } catch (RuntimeException ignored) {
            }
            try {
                Rect bounds = new Rect();
                focusedNode.getBoundsInScreen(bounds);
                widthPx = bounds.width();
                heightPx = bounds.height();
            } catch (RuntimeException ignored) {
            }
            boolean sameWindow = expectedWindowId < 0 || windowId == expectedWindowId;

            if (!sameWindow || !InputFieldHeuristic.isUsableTextField(
                    ownPackage,
                    focusedNode.isEditable(),
                    focusedNode.isEnabled(),
                    focusedNode.isPassword(),
                    focusedNode.getInputType(),
                    widthPx,
                    heightPx)) {
                return null;
            }
            AccessibilityNodeInfo result = focusedNode;
            focusedNode = null;
            return result;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not read the input focus", e);
            return null;
        } finally {
            release(focusedNode);
            release(rootNode);
        }
    }

    private Boolean probeInputFieldFocus() {
        AccessibilityNodeInfo rootNode = null;
        AccessibilityNodeInfo field = null;
        try {
            rootNode = getRootInActiveWindow();
            if (rootNode == null) return null;

            field = findUsableInputField(-1);
            return field != null;
        } finally {
            release(field);
            release(rootNode);
        }
    }

    public static Boolean probeInputFieldFocused() {
        FloatingDictationAccessibilityService service = sInstance;
        if (service == null) return null;
        return service.probeInputFieldFocus();
    }

    public static final class CaretAnchor {
        public final float x;
        public final float top;
        public final float bottom;
        public final boolean exact;

        CaretAnchor(float x, float top, float bottom, boolean exact) {
            this.x = x;
            this.top = top;
            this.bottom = bottom;
            this.exact = exact;
        }
    }

    public static CaretAnchor probeCaretAnchor() {
        FloatingDictationAccessibilityService service = sInstance;
        if (service == null) return null;
        return service.readCaretAnchor();
    }

    private CaretAnchor readCaretAnchor() {
        AccessibilityNodeInfo field = null;
        try {
            field = findUsableInputField(-1);
            if (field == null) return null;
            Rect bounds = new Rect();
            field.getBoundsInScreen(bounds);
            if (bounds.isEmpty()) return null;
            RectF caret = caretRect(field);
            if (caret != null) return new CaretAnchor(caret.left, caret.top, caret.bottom, true);

            return new CaretAnchor(bounds.left, bounds.top, bounds.bottom, false);
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not read the caret position", e);
            return null;
        } finally {
            release(field);
        }
    }

    private RectF caretRect(AccessibilityNodeInfo field) {
        CharSequence textSeq = field.getText();
        if (textSeq == null) return null;
        int length = textSeq.length();
        if (length == 0) return null;
        int selStart = field.getTextSelectionStart();
        if (selStart < 0 || selStart > length) return null;
        int index = selStart > 0 ? selStart - 1 : 0;
        Bundle args = new Bundle();
        args.putInt(
                AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, index);
        args.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, 1);
        boolean refreshed = field.refreshWithExtraData(
                AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY, args);
        if (!refreshed) return null;
        Bundle extras = field.getExtras();
        if (extras == null) return null;
        Parcelable[] locations = characterLocations(extras);
        if (locations == null || locations.length == 0) return null;
        Parcelable location = locations[0];
        if (!(location instanceof RectF)) return null;
        RectF rect = new RectF((RectF) location);
        if (rect.isEmpty()) return null;
        return rect;
    }

    // The untyped getParcelableArray(String) overload is the only one available
    // before API 33, and lint cannot see that guarded branch.
    @SuppressWarnings("deprecation")
    private static Parcelable[] characterLocations(Bundle extras) {
        String key = AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return extras.getParcelableArray(key, Parcelable.class);
        }
        return extras.getParcelableArray(key);
    }

    private static void notifyFocusListener(boolean isEditableFocused) {
        FocusChangeListener l = sFocusListener;
        if (l != null) l.onFocusChanged(isEditableFocused);
    }

    private static void notifyCaretMoveListener() {
        CaretMoveListener l = sCaretMoveListener;
        if (l != null) l.onCaretMoved();
    }

    private void handleSelectionChangedEvent(AccessibilityEvent event, CharSequence eventPkg) {
        if (eventPkg == null) return;
        AccessibilityNodeInfo field;
        synchronized (this) {
            field = mLastFocusedNode;
        }
        if (field == null) return;
        CharSequence fieldPkg = field.getPackageName();
        if (fieldPkg == null || !fieldPkg.toString().contentEquals(eventPkg)) return;
        int eventWindowId = event.getWindowId();
        if (eventWindowId >= 0) {
            int fieldWindowId = field.getWindowId();
            if (fieldWindowId >= 0 && fieldWindowId != eventWindowId) return;
        }
        notifyCaretMoveListener();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (sInstance == this) sInstance = null;
        cancelEditObservation();
        clearLastFocusedNode();
        notifyAvailabilityListener();
        Log.i(TAG, "FloatingDictationAccessibilityService unbound");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (sInstance == this) sInstance = null;
        cancelEditObservation();
        mMainHandler.removeCallbacks(mFocusVerifyRunnable);
        mLearningExecutor.shutdown();
        clearLastFocusedNode();
        notifyAvailabilityListener();
        super.onDestroy();
        Log.i(TAG, "FloatingDictationAccessibilityService destroyed");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            if (event == null) return;
            CharSequence eventPkg = event.getPackageName();
            int eventType = event.getEventType();
            if (handleOwnPackageEvent(eventPkg, eventType, event.getClassName())) return;
            if (isInputMethodPackage(eventPkg)) return;

            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                flushEditObservation();
                clearLastFocusedNode();
                return;
            }
            if (eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                handleTextChangedEvent(event, eventPkg);
                return;
            }
            if (eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) {
                handleSelectionChangedEvent(event, eventPkg);
                return;
            }
            if (eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) handleViewFocusedEvent(event);
        } catch (RuntimeException t) {
            Log.w(TAG, "Error handling accessibility event", t);
        }
    }

    private boolean handleOwnPackageEvent(CharSequence eventPkg, int eventType,
                                          CharSequence className) {
        if (eventPkg == null || !getPackageName().contentEquals(eventPkg)) return false;
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && isOwnActivityWindow(className)) {
            notifyFocusListener(false);
        }
        return true;
    }

    private void handleViewFocusedEvent(AccessibilityEvent event) {
        AccessibilityNodeInfo source = event.getSource();
        if (source == null) {
            scheduleInputFocusVerification(-1);
            return;
        }
        CharSequence sourcePkg = source.getPackageName();
        if (sourcePkg != null && getPackageName().contentEquals(sourcePkg)) {
            release(source);
            return;
        }
        if (source.isEditable() && source.isEnabled() && !source.isPassword()
                && !InputFieldHeuristic.isDigitalField(source.getInputType())) {
            cancelInputFocusVerification();
            setLastFocusedNode(source);
            return;
        }
        int sourceWindowId = -1;
        try {
            sourceWindowId = source.getWindowId();
            Log.i(TAG, "focus left the field: " + source.getClassName());
        } catch (RuntimeException ignored) {
        }
        release(source);
        notifyFocusListener(false);
        scheduleInputFocusVerification(sourceWindowId);
    }

    @Override
    public void onInterrupt() {
        Log.w(TAG, "FloatingDictationAccessibilityService interrupted");
    }

    private void setLastFocusedNode(AccessibilityNodeInfo node) {
        synchronized (this) {
            if (mLastFocusedNode != null) release(mLastFocusedNode);
            mLastFocusedNode = node;
        }
        if (node != null) notifyFocusListener(true);
    }

    private void clearLastFocusedNode() {
        boolean cleared = false;
        synchronized (this) {
            if (mLastFocusedNode != null) {
                release(mLastFocusedNode);
                mLastFocusedNode = null;
                cleared = true;
            }
        }
        if (cleared) notifyFocusListener(false);
    }

    private static void release(AccessibilityNodeInfo node) {
        if (node == null) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                node.recycle();
            } catch (RuntimeException e) {
            }
        }
    }

    private static AccessibilityNodeInfo copyOf(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                return AccessibilityNodeInfo.obtain(node);
            } catch (RuntimeException e) {
                return null;
            }
        }
        return node;
    }

    public static DictationContext captureActiveContextSnapshot() {
        FloatingDictationAccessibilityService service = sInstance;
        return service != null ? service.captureContextSnapshot() : DictationContext.EMPTY;
    }

    public DictationContext captureContextSnapshot() {
        String ownPackage = null;
        try {
            ownPackage = getPackageName();
        } catch (RuntimeException ignored) {
        }

        AccessibilityNodeInfo rootNode = null;
        AccessibilityNodeInfo focusedNode = null;
        try {
            rootNode = getRootInActiveWindow();
            if (rootNode != null) {
                focusedNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (focusedNode == null) focusedNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
                if (focusedNode != null) {
                    DictationContext fromActive = extractContextFromNode(focusedNode, ownPackage);
                    if (!fromActive.isEmpty()) return fromActive;
                }
            }
        } catch (RuntimeException ignored) {
        } finally {
            release(focusedNode);
            release(rootNode);
        }

        synchronized (this) {
            if (mLastFocusedNode == null) return DictationContext.EMPTY;
            try {
                mLastFocusedNode.refresh();
                return extractContextFromNode(mLastFocusedNode, ownPackage);
            } catch (RuntimeException e) {
                return DictationContext.EMPTY;
            }
        }
    }

    private static DictationContext extractContextFromNode(
            AccessibilityNodeInfo node, String ownPackage) {
        if (node == null) return DictationContext.EMPTY;
        CharSequence pkgSeq = node.getPackageName();
        String pkg = pkgSeq != null ? pkgSeq.toString() : "";
        if (ownPackage != null && ownPackage.equals(pkg)) return DictationContext.EMPTY;
        if (!node.isEditable() || !node.isEnabled()) return DictationContext.EMPTY;
        if (node.isPassword()) return DictationContext.of(pkg, "", "");
        CharSequence textSeq = node.getText();
        String fullText = textSeq != null ? textSeq.toString() : "";
        int selStart = node.getTextSelectionStart();
        int selEnd = node.getTextSelectionEnd();
        return extractContextFromText(pkg, fullText, selStart, selEnd);
    }

    static DictationContext extractContextFromText(
            String appPackage, String fullText, int selStart, int selEnd) {
        return TextFieldSelection.extract(appPackage, fullText, selStart, selEnd);
    }

    public static OverlayDelivery.Kind deliverText(Context context, CharSequence text) {
        if (text == null || text.length() == 0) return OverlayDelivery.Kind.FAILED;
        FloatingDictationAccessibilityService service = sInstance;
        if (service != null) return service.performInsert(text);

        return copyToClipboardFallback(context, text) ? OverlayDelivery.Kind.COPIED : OverlayDelivery.Kind.FAILED;
    }

    public OverlayDelivery.Kind performInsert(CharSequence text) {
        if (text == null || text.length() == 0) return OverlayDelivery.Kind.FAILED;
        AccessibilityNodeInfo targetNode = findInsertTarget();
        try {
            if (tryInsertText(targetNode, text)) return OverlayDelivery.Kind.INSERTED;
        } finally {
            if (targetNode != null) release(targetNode);
        }
        return copyToClipboardFallback(this, text) ? OverlayDelivery.Kind.COPIED : OverlayDelivery.Kind.FAILED;
    }

    private AccessibilityNodeInfo findInsertTarget() {
        AccessibilityNodeInfo rootNode = null;
        try {
            rootNode = getRootInActiveWindow();
            if (rootNode != null) {
                AccessibilityNodeInfo target = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (target == null) target = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
                if (target != null) return target;
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Error finding focus node in active window", e);
        } finally {
            release(rootNode);
        }
        synchronized (this) {
            return mLastFocusedNode != null ? copyOf(mLastFocusedNode) : null;
        }
    }

    private boolean tryInsertText(AccessibilityNodeInfo targetNode, CharSequence text) {
        try {
            if (targetNode != null && targetNode.isEditable() && targetNode.isEnabled()) {
                boolean isPassword = targetNode.isPassword();
                String targetPkg = packageOf(targetNode);
                String ownPkg = ownPackageName();
                // A correction still pending on the previous insertion
                // is evaluated, not discarded, before this insertion
                // supersedes its window; flushing first also keeps the
                // paste's own text-changed event out of the old window.
                flushEditObservation();
                if (setClipboardSafely(this, text)
                        && targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
                    Log.i(TAG, "Inserted text via ACTION_PASTE");
                    observeInsertion(isPassword, targetPkg, ownPkg, text);
                    recordLastInsertion(isPassword, targetPkg, ownPkg, text);
                    return true;
                }
                if (insertWithSetText(targetNode, text)) {
                    Log.i(TAG, "Inserted text via ACTION_SET_TEXT at cursor");
                    observeInsertion(isPassword, targetPkg, ownPkg, text);
                    recordLastInsertion(isPassword, targetPkg, ownPkg, text);
                    return true;
                }
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Error performing accessibility action", e);
        }
        return false;
    }

    private static String packageOf(AccessibilityNodeInfo node) {
        CharSequence pkg = node.getPackageName();
        return pkg != null ? pkg.toString() : "";
    }

    private String ownPackageName() {
        try {
            return getPackageName();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private void observeInsertion(boolean isPassword, String targetPkg, String ownPkg,
                                  CharSequence text) {
        if (isPassword || targetPkg.isEmpty() || targetPkg.equals(ownPkg)) return;
        startEditObservation(text.toString(), targetPkg);
    }

    private void recordLastInsertion(boolean isPassword, String targetPkg, String ownPkg,
                                     CharSequence text) {
        if (isPassword || targetPkg.isEmpty() || targetPkg.equals(ownPkg)) return;
        synchronized (this) {
            mLastInsertedText = text.toString();
            mLastInsertedPackage = targetPkg;
        }
    }

    /**
     * Takes back the last insertion this service made into another
     * app's field — the bubble's answer to a dictation that IS the
     * scratch command. Only the recorded insertion can go: the focused
     * field must still belong to the same package and still hold the
     * inserted text in a shape {@link ScratchDeletion} accepts, so a
     * scratch can never delete text the user wrote or edited after
     * dictating. Returns whether anything was removed.
     */
    public static boolean scratchLastInsertion() {
        FloatingDictationAccessibilityService service = sInstance;
        if (service == null) return false;
        return service.performScratch();
    }

    private boolean performScratch() {
        final String insertedText;
        final String insertedPackage;
        synchronized (this) {
            insertedText = mLastInsertedText;
            insertedPackage = mLastInsertedPackage;
        }
        if (insertedText == null || insertedPackage == null) return false;
        AccessibilityNodeInfo targetNode = findInsertTarget();
        try {
            if (targetNode == null || !targetNode.isEditable() || !targetNode.isEnabled()
                    || targetNode.isPassword()) return false;
            if (!insertedPackage.equals(packageOf(targetNode))) return false;
            targetNode.refresh();
            CharSequence currentSeq = targetNode.getText();
            String current = currentSeq == null ? "" : currentSeq.toString();
            ScratchDeletion.Result removal =
                    ScratchDeletion.withoutLastInsertion(current, insertedText);
            if (removal == null) return false;
            // The removal is the command's doing, not a user edit: the
            // correction learner must not read it as a correction.
            cancelEditObservation();
            Bundle args = new Bundle();
            args.putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, removal.text);
            if (!targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                return false;
            }
            Bundle selArgs = new Bundle();
            selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT,
                    removal.caret);
            selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT,
                    removal.caret);
            targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs);
            synchronized (this) {
                if (insertedText.equals(mLastInsertedText)) {
                    mLastInsertedText = null;
                    mLastInsertedPackage = null;
                }
            }
            Log.i(TAG, "Scratch removed the last insertion");
            return true;
        } catch (RuntimeException e) {
            Log.e(TAG, "Error performing scratch removal", e);
            return false;
        } finally {
            if (targetNode != null) release(targetNode);
        }
    }

    private static boolean insertWithSetText(AccessibilityNodeInfo node, CharSequence text) {
        node.refresh();
        int selStart = node.getTextSelectionStart();
        int selEnd = node.getTextSelectionEnd();
        CharSequence existing = node.getText();
        String base = existing == null ? "" : existing.toString();
        CharSequence combined = insertAtSelection(base, selStart, selEnd, text.toString());
        int caret = caretAfterInsert(base, selStart, selEnd, text.length());
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined);
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false;
        Bundle selArgs = new Bundle();
        selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, caret);
        selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, caret);
        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs);
        return true;
    }

    private void startEditObservation(String insertedText, String targetPackage) {
        if (insertedText == null || insertedText.trim().isEmpty()) return;
        // The outgoing window is evaluated before it is superseded:
        // a correction the debounce has not flushed yet still teaches.
        flushEditObservation();
        synchronized (mEditLock) {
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
            mEditObservation = new CorrectionLearner.ObservationWindow(
                    insertedText, targetPackage, SystemClock.elapsedRealtime(),
                    CorrectionLearner.ACCESSIBILITY_OBSERVATION_WINDOW_MS, true, true);
        }
    }

    private void handleTextChangedEvent(AccessibilityEvent event, CharSequence eventPkg) {
        if (eventPkg == null) return;
        final long now = SystemClock.elapsedRealtime();
        synchronized (mEditLock) {
            if (mEditObservation == null) return;
            if (!mEditObservation.getTargetPackage().contentEquals(eventPkg)) return;
            if (mEditObservation.isExpired(now)) {
                mEditObservation.cancel();
                mEditObservation = null;
                mMainHandler.removeCallbacks(mEditDebounceRunnable);
                return;
            }
        }

        String updatedText = null;
        AccessibilityNodeInfo source = null;
        try {
            source = event.getSource();
            if (source != null) {
                if (source.isPassword() || !source.isEditable()) {
                    cancelEditObservation();
                    return;
                }
                CharSequence t = source.getText();
                if (t != null) updatedText = t.toString();
            }
        } catch (RuntimeException ignored) {
        } finally {
            release(source);
        }

        if (updatedText == null) {
            List<CharSequence> texts = event.getText();
            if (texts != null && !texts.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (CharSequence cs : texts) if (cs != null) sb.append(cs);
                updatedText = sb.toString();
            }
        }
        if (updatedText == null || updatedText.isEmpty()) return;

        synchronized (mEditLock) {
            if (mEditObservation != null && mEditObservation.onEdit(updatedText, now)) {
                mMainHandler.removeCallbacks(mEditDebounceRunnable);
                mMainHandler.postDelayed(mEditDebounceRunnable, CorrectionLearner.DEBOUNCE_MS);
            }
        }
    }

    private void flushEditObservation() {
        final CorrectionLearner.ObservationWindow window;
        synchronized (mEditLock) {
            mMainHandler.removeCallbacks(mEditDebounceRunnable);
            window = mEditObservation;
            mEditObservation = null;
        }
        if (window == null) return;
        final String observed = window.consumeForEvaluation();
        if (observed == null || mLearningExecutor.isShutdown()) return;
        final String original = window.getOriginalInserted();
        final Context appContext = getApplicationContext();
        try {
            mLearningExecutor.execute(() -> {
                if (new SettingsManager(appContext).isAutoLearnWordsEnabled()) {
                    new CorrectionLearner(appContext.getFilesDir())
                            .recordObservation(original, observed);
                }
            });
        } catch (RuntimeException ignored) {
        }
    }

    private void cancelEditObservation() {
        synchronized (mEditLock) {
            mMainHandler.removeCallbacks(mEditDebounceRunnable);
            if (mEditObservation != null) {
                mEditObservation.cancel();
                mEditObservation = null;
            }
        }
    }

    static String insertAtSelection(String existing, int selStart, int selEnd, String insert) {
        return TextFieldSelection.insertAtSelection(existing, selStart, selEnd, insert);
    }

    static int caretAfterInsert(String existing, int selStart, int selEnd, int insertLength) {
        return TextFieldSelection.caretAfterInsert(existing, selStart, selEnd, insertLength);
    }

    private static boolean setClipboardSafely(Context context, CharSequence text) {
        try {
            ClipboardManager cm =
                    (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return false;
            ClipData clip = ClipData.newPlainText(CLIP_LABEL, text);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                android.os.PersistableBundle extras = new android.os.PersistableBundle();
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
            }
            cm.setPrimaryClip(clip);
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not write to the clipboard", e);
            return false;
        }
    }

    public static boolean copyToClipboardFallback(Context context, CharSequence text) {
        if (context == null || text == null || text.length() == 0) return false;
        Context appContext = context.getApplicationContext();
        if (!setClipboardSafely(appContext, text)) {
            Log.e(TAG, "Neither accessibility insertion nor the clipboard write succeeded");
            toast(appContext, R.string.accessibility_paste_failed);
            return false;
        }
        toast(appContext, R.string.a11y_copied_to_clipboard);
        return true;
    }

    private static void toast(Context appContext, @StringRes int resId) {
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                UiNotify.shortToast(appContext, resId);
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not show the toast", e);
            }
        });
    }
}
