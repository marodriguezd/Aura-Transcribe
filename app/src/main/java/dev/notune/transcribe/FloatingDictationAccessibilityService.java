package dev.notune.transcribe;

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
import android.widget.Toast;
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
            if (fieldFocused != null) {
                notifyFocusListener(fieldFocused);
            }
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
            if (caret != null) {
                return new CaretAnchor(caret.left, caret.top, caret.bottom, true);
            }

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
        if (sInstance == this) {
            sInstance = null;
        }
        cancelEditObservation();
        clearLastFocusedNode();
        notifyAvailabilityListener();
        Log.i(TAG, "FloatingDictationAccessibilityService unbound");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (sInstance == this) {
            sInstance = null;
        }
        cancelEditObservation();
        mLearningExecutor.shutdown();
        clearLastFocusedNode();
        notifyAvailabilityListener();
        super.onDestroy();
        Log.i(TAG, "FloatingDictationAccessibilityService destroyed");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            if (event == null) {
                return;
            }
            CharSequence eventPkg = event.getPackageName();
            int eventType = event.getEventType();
            if (eventPkg != null && getPackageName().contentEquals(eventPkg)) {
                if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        && isOwnActivityWindow(event.getClassName())) {
                    notifyFocusListener(false);
                }
                return;
            }

            if (isInputMethodPackage(eventPkg)) {
                return;
            }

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

            if (eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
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
                } else {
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
            }
        } catch (RuntimeException t) {
            Log.w(TAG, "Error handling accessibility event", t);
        }
    }

    @Override
    public void onInterrupt() {
        Log.w(TAG, "FloatingDictationAccessibilityService interrupted");
    }

    private void setLastFocusedNode(AccessibilityNodeInfo node) {
        synchronized (this) {
            if (mLastFocusedNode != null) {
                release(mLastFocusedNode);
            }
            mLastFocusedNode = node;
        }
        if (node != null) {
            notifyFocusListener(true);
        }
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
        if (cleared) {
            notifyFocusListener(false);
        }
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
                if (focusedNode == null) {
                    focusedNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
                }
                if (focusedNode != null) {
                    DictationContext fromActive = extractContextFromNode(focusedNode, ownPackage);
                    if (!fromActive.isEmpty()) {
                        return fromActive;
                    }
                }
            }
        } catch (RuntimeException ignored) {
        } finally {
            release(focusedNode);
            release(rootNode);
        }

        synchronized (this) {
            if (mLastFocusedNode == null) {
                return DictationContext.EMPTY;
            }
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
        if (ownPackage != null && ownPackage.equals(pkg)) {
            return DictationContext.EMPTY;
        }
        if (!node.isEditable() || !node.isEnabled()) {
            return DictationContext.EMPTY;
        }
        if (node.isPassword()) {
            return DictationContext.of(pkg, "", "");
        }
        CharSequence textSeq = node.getText();
        String fullText = textSeq != null ? textSeq.toString() : "";
        int selStart = node.getTextSelectionStart();
        int selEnd = node.getTextSelectionEnd();
        return extractContextFromText(pkg, fullText, selStart, selEnd);
    }

    static DictationContext extractContextFromText(
            String appPackage, String fullText, int selStart, int selEnd) {
        String text = fullText != null ? fullText : "";
        int len = text.length();
        if (selStart >= 0 && selEnd >= 0 && selStart <= len && selEnd <= len) {
            int start = Math.min(selStart, selEnd);
            int end = Math.max(selStart, selEnd);
            String before = text.substring(0, start);
            String selected = end > start ? text.substring(start, end) : "";
            return DictationContext.of(appPackage, before, selected);
        }
        return DictationContext.of(appPackage, text, "");
    }

    public enum Delivery {
        INSERTED,

        COPIED,

        FAILED
    }

    public static Delivery deliverText(Context context, CharSequence text) {
        if (text == null || text.length() == 0) return Delivery.FAILED;
        FloatingDictationAccessibilityService service = sInstance;
        if (service != null) return service.performInsert(text);

        return copyToClipboardFallback(context, text) ? Delivery.COPIED : Delivery.FAILED;
    }

    public Delivery performInsert(CharSequence text) {
        if (text == null || text.length() == 0) {
            return Delivery.FAILED;
        }

        AccessibilityNodeInfo rootNode = null;
        AccessibilityNodeInfo targetNode = null;
        boolean targetIsOwned = false;

        try {
            rootNode = getRootInActiveWindow();
            if (rootNode != null) {
                targetNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (targetNode == null) {
                    targetNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
                }
                targetIsOwned = targetNode != null;
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Error finding focus node in active window", e);
        } finally {
            release(rootNode);
        }

        if (targetNode == null) {
            synchronized (this) {
                if (mLastFocusedNode != null) {
                    targetNode = copyOf(mLastFocusedNode);
                    targetIsOwned = targetNode != null;
                }
            }
        }

        try {
            if (targetNode != null && targetNode.isEditable() && targetNode.isEnabled()) {
                boolean isPassword = targetNode.isPassword();
                CharSequence targetPkgSeq = targetNode.getPackageName();
                String targetPkg = targetPkgSeq != null ? targetPkgSeq.toString() : "";
                String ownPkg = "";
                try {
                    ownPkg = getPackageName();
                } catch (RuntimeException ignored) {
                }
                cancelEditObservation();

                if (setClipboardSafely(this, text) && targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
                    Log.i(TAG, "Inserted text via ACTION_PASTE");
                    if (!isPassword && !targetPkg.isEmpty() && !targetPkg.equals(ownPkg)) {
                        startEditObservation(text.toString(), targetPkg);
                    }
                    return Delivery.INSERTED;
                }

                targetNode.refresh();
                int selStart = targetNode.getTextSelectionStart();
                int selEnd = targetNode.getTextSelectionEnd();
                CharSequence existing = targetNode.getText();
                String base = existing == null ? "" : existing.toString();

                CharSequence combined = insertAtSelection(base, selStart, selEnd, text.toString());
                int caret = caretAfterInsert(base, selStart, selEnd, text.length());

                Bundle args = new Bundle();
                args.putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined);
                if (targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    Bundle selArgs = new Bundle();
                    selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, caret);
                    selArgs.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, caret);
                    targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs);
                    Log.i(TAG, "Inserted text via ACTION_SET_TEXT at cursor");
                    if (!isPassword && !targetPkg.isEmpty() && !targetPkg.equals(ownPkg)) {
                        startEditObservation(text.toString(), targetPkg);
                    }
                    return Delivery.INSERTED;
                }
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Error performing accessibility action", e);
        } finally {
            if (targetIsOwned) {
                release(targetNode);
            }
        }

        return copyToClipboardFallback(this, text) ? Delivery.COPIED : Delivery.FAILED;
    }

    private void startEditObservation(String insertedText, String targetPackage) {
        if (insertedText == null || insertedText.trim().isEmpty()) return;
        synchronized (mEditLock) {
            mMainHandler.removeCallbacks(mEditDebounceRunnable);
            if (mEditObservation != null) {
                mEditObservation.cancel();
            }
            mEditObservation = new CorrectionLearner.ObservationWindow(
                    insertedText, targetPackage, SystemClock.elapsedRealtime());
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
                if (t != null) {
                    updatedText = t.toString();
                }
            }
        } catch (RuntimeException ignored) {
        } finally {
            release(source);
        }

        if (updatedText == null) {
            List<CharSequence> texts = event.getText();
            if (texts != null && !texts.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (CharSequence cs : texts) {
                    if (cs != null) sb.append(cs);
                }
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
        String base = existing == null ? "" : existing;
        String addition = insert == null ? "" : insert;
        int start;
        int end;
        if (selStart >= 0 && selEnd >= 0 && selStart <= base.length() && selEnd <= base.length()) {
            start = Math.min(selStart, selEnd);
            end = Math.max(selStart, selEnd);
        } else {
            start = base.length();
            end = base.length();
        }
        return base.substring(0, start) + addition + base.substring(end);
    }

    static int caretAfterInsert(String existing, int selStart, int selEnd, int insertLength) {
        String base = existing == null ? "" : existing;
        int start;
        if (selStart >= 0 && selEnd >= 0 && selStart <= base.length() && selEnd <= base.length()) {
            start = Math.min(selStart, selEnd);
        } else {
            start = base.length();
        }
        return start + Math.max(insertLength, 0);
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
        if (context == null || text == null || text.length() == 0) {
            return false;
        }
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
                Toast.makeText(appContext, resId, Toast.LENGTH_SHORT).show();
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not show the toast", e);
            }
        });
    }
}
