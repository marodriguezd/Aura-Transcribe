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

/**
 * Optional Accessibility service that inserts already-recognised dictation into
 * whichever text field the user was last editing in another app.
 *
 * <h3>Scope (deliberately minimal)</h3>
 * The service does exactly one thing: it remembers which <em>editable</em> node
 * currently holds input focus, and later writes the finished transcript into it.
 * It reads no other content, stores nothing (the node reference lives only for
 * the duration of the current session and is released on window change, unbind
 * and destroy), and never performs an action the user did not initiate through
 * the floating bubble. The narrow behaviour is reflected in
 * {@code res/xml/accessibility_service_config.xml}: only
 * {@code typeViewFocused}, {@code typeWindowStateChanged} and
 * {@code typeViewTextSelectionChanged} events are subscribed to (the last one
 * only to notice that the caret moved, so the floating pill can follow it), and
 * interactive-window enumeration is not requested.
 *
 * <p>The service also reports whether <em>some</em> editable field in another
 * app currently holds input focus. That single boolean is what lets the
 * floating bubble appear only next to a text field (see
 * {@link OverlayScopePolicy}); no window content, package names or text ever
 * leave this service, and the flag lives only in the overlay service's memory.
 *
 * <p>Users are told all of this before they are sent to Android's Accessibility
 * settings — see {@link AccessibilityDisclosureActivity}. Accessibility access is
 * never required: when it is unavailable, {@link #deliverText} falls back to
 * copying the transcript to the clipboard so the user can paste it themselves.
 * The result says which of the two happened, because the overlay tells the user
 * "Inserted" only when the text really landed in the field.
 */
public class FloatingDictationAccessibilityService extends AccessibilityService {

    private static final String TAG = "FloatingAccessibility";
    private static final String CLIP_LABEL = "transcribed_text";

    private static volatile FloatingDictationAccessibilityService sInstance = null;

    /**
     * The editable node that most recently held input focus in a window that is
     * not ours. Needed because once the floating panel takes focus,
     * {@code getRootInActiveWindow()} resolves to the overlay rather than the
     * user's field, so the target has to be remembered from before that.
     */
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

    /**
     * How long to wait before reading the real input focus after a focus
     * event that was not a text field, so the field the keyboard is attached
     * to has settled.
     */
    private static final long FOCUS_VERIFY_DELAY_MS = 150L;

    /**
     * Window of the focus event that was not a text field, or -1 when the
     * event carried no window. The verification pass only accepts a field in
     * that same window, so a field behind a dialog cannot keep the bubble
     * on screen.
     */
    private volatile int mPendingFocusWindowId = -1;
    private final Runnable mFocusVerifyRunnable = this::verifyInputFocus;

    public interface FocusChangeListener {
        void onFocusChanged(boolean isEditableFocused);
    }

    private static volatile FocusChangeListener sFocusListener = null;

    public static void setFocusListener(FocusChangeListener listener) {
        sFocusListener = listener;
    }

    /**
     * Tells the overlay whether this service is connected, so the pill can warn
     * the user instead of pretending it can type into the field.
     *
     * <p>{@link #isEnabled()} answers the question, but it only changes when
     * the service connects or is revoked, and neither of those is a focus
     * event: without this listener an overlay that is already on screen would
     * keep showing the old state until the user happens to move to another
     * field.
     */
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

    /**
     * Tells the overlay that the caret moved inside the field it is serving,
     * so the pill can follow it instead of staying where the caret was when
     * the field took focus.
     */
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

    /**
     * Enabled keyboard packages, read once when the service connects and
     * cached: {@code getEnabledInputMethodList()} is a binder call, and this
     * runs for every accessibility event. A freshly enabled keyboard shows up
     * on the next service reconnect, which is also when Android restarts this
     * service after an IME change.
     */
    private volatile Set<String> mInputMethodPackages = null;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        refreshInputMethodPackages();
        notifyAvailabilityListener();
        Log.i(TAG, "FloatingDictationAccessibilityService connected");
        // An overlay that is already up was waiting for this service to know
        // the focus state: report the field that is focused right now, so it
        // does not keep showing or hiding until the next focus change.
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

    /**
     * Whether {@code pkg} is one of the installed on-screen keyboards. The
     * keyboard is a separate window over the field, so its window changes and
     * key focus must never be read as the user leaving the text field.
     */
    private boolean isInputMethodPackage(CharSequence pkg) {
        if (pkg == null) return false;
        Set<String> packages = mInputMethodPackages;
        // Unreadable list: rather keep the bubble than hide it on a window
        // this service could not classify.
        return packages != null && packages.contains(pkg.toString());
    }

    /**
     * True when the changed window is one of our own activities. Our overlay's
     * window reports its root view class, so it is never mistaken for this.
     */
    private boolean isOwnActivityWindow(CharSequence className) {
        if (className == null) return false;
        String name = className.toString();
        return name.startsWith(getPackageName() + ".") && name.endsWith("Activity");
    }

    /**
     * Schedules a short verification pass after a focus event that was not a
     * text field, replacing any pass already queued.
     */
    private void scheduleInputFocusVerification(int windowId) {
        mPendingFocusWindowId = windowId;
        mMainHandler.removeCallbacks(mFocusVerifyRunnable);
        mMainHandler.postDelayed(mFocusVerifyRunnable, FOCUS_VERIFY_DELAY_MS);
    }

    /** Drops a queued verification pass, e.g. when the field itself reported focus. */
    private void cancelInputFocusVerification() {
        mMainHandler.removeCallbacks(mFocusVerifyRunnable);
        mPendingFocusWindowId = -1;
    }

    /**
     * Reads the node that actually holds input focus and reports it to the
     * overlay when it is a usable text field. Only runs after a focus event
     * that was not a field, so the common path costs no extra binder calls.
     */
    private void verifyInputFocus() {
        final int expectedWindowId = mPendingFocusWindowId;
        mPendingFocusWindowId = -1;
        AccessibilityNodeInfo field = null;
        try {
            field = findUsableInputField(expectedWindowId);
            if (field == null) return;
            Log.i(TAG, "input focus verified on a text field");
            // setLastFocusedNode keeps the node for a later insert and tells
            // the overlay a field is focused; the node is no longer ours to
            // release once it is remembered.
            setLastFocusedNode(field);
            field = null;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not verify the input focus", e);
        } finally {
            release(field);
        }
    }

    /**
     * The node that holds input focus and is a field the user can type into,
     * or {@code null} when the focused node is anything else. The caller owns
     * the returned node.
     *
     * @param expectedWindowId only accept a field in this window, or -1 to
     *                         accept any window
     */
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
            // A password field is editable and laid out like any other: the
            // pill must not offer dictation into one, so the heuristic drops
            // it here and every caller inherits the refusal.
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

    /**
     * Whether a usable text field holds input focus right now, or
     * {@code null} when that cannot be read (there is no active window).
     */
    private Boolean probeInputFieldFocus() {
        AccessibilityNodeInfo rootNode = null;
        AccessibilityNodeInfo field = null;
        try {
            rootNode = getRootInActiveWindow();
            if (rootNode == null) return null;
            // A window with nothing focused means no field, which is a state
            // this service can report; only an unreadable window is unknown.
            field = findUsableInputField(-1);
            return field != null;
        } finally {
            release(field);
            release(rootNode);
        }
    }

    /**
     * Snapshot for the overlay's start-up: whether a field the user can type
     * into holds input focus right now, or {@code null} when the service is
     * not connected or cannot read the focus. Lets the pill start hidden over
     * the home screen instead of waiting for the first focus event.
     */
    public static Boolean probeInputFieldFocused() {
        FloatingDictationAccessibilityService service = sInstance;
        if (service == null) return null;
        return service.probeInputFieldFocus();
    }

    /**
     * Where the caret of the focused field sits on screen, in screen pixels.
     *
     * <p>This is a position only, never any text: the overlay needs a spot to
     * put the pill next to, and nothing else. When the field publishes the
     * on-screen rectangle of its characters (TextView-based fields do), the
     * rectangle is the caret's own character and {@link #exact} is true; for
     * fields that do not (WebView, Compose), only the field's bounds are
     * known and the rectangle is the field's own top and bottom.
     */
    public static final class CaretAnchor {
        /** Left edge of the caret, or of the field when only the field is known. */
        public final float x;
        /** Top of the caret's line, or of the field when only the field is known. */
        public final float top;
        /** Bottom of the caret's line, or of the field when only the field is known. */
        public final float bottom;
        /** True when the rectangle is the caret itself, false for the field. */
        public final boolean exact;

        CaretAnchor(float x, float top, float bottom, boolean exact) {
            this.x = x;
            this.top = top;
            this.bottom = bottom;
            this.exact = exact;
        }
    }

    /**
     * Reads the caret position of the focused field for the overlay's anchor,
     * or {@code null} when the service is not connected, no usable field holds
     * focus, or the field's bounds cannot be read.
     */
    public static CaretAnchor probeCaretAnchor() {
        FloatingDictationAccessibilityService service = sInstance;
        if (service == null) return null;
        return service.readCaretAnchor();
    }

    /**
     * Snapshot of the focused field's caret for the overlay. The same
     * password and usability heuristic as every other path applies, so the
     * pill never anchors to a field the app refuses to dictate into.
     */
    private CaretAnchor readCaretAnchor() {
        AccessibilityNodeInfo field = null;
        try {
            // findUsableInputField() reads the active window itself, and this
            // runs once per focus change, so no extra binder round trip is
            // spent on a second getRootInActiveWindow().
            field = findUsableInputField(-1);
            if (field == null) return null;
            Rect bounds = new Rect();
            field.getBoundsInScreen(bounds);
            if (bounds.isEmpty()) return null;
            RectF caret = caretRect(field);
            if (caret != null) {
                return new CaretAnchor(caret.left, caret.top, caret.bottom, true);
            }
            // The field does not publish character locations: its own top and
            // bottom are the honest fallback, and the policy puts the pill
            // at its left edge instead of guessing a column.
            return new CaretAnchor(bounds.left, bounds.top, bounds.bottom, false);
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not read the caret position", e);
            return null;
        } finally {
            release(field);
        }
    }

    /**
     * The on-screen rectangle of the character the caret sits on, or
     * {@code null} when the field cannot report it.
     *
     * <p>Accessibility exposes character locations only on request through
     * {@link AccessibilityNodeInfo#refreshWithExtraData}, which is a round trip
     * into the app's own view. Only TextView-based fields answer it; a
     * WebView or a Compose field returns false and the caller falls back to
     * the field's bounds. The rectangle of the character <em>before</em> the
     * caret is what a caret hangs from, so an empty selection still has a
     * position; at the start of the field the first character is used.</p>
     */
    private RectF caretRect(AccessibilityNodeInfo field) {
        // Character locations arrived in API 26, which is this app's minSdk.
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
        // Characters that do not exist or are off screen come back as null
        // entries, not as empty rectangles.
        Parcelable location = locations[0];
        if (!(location instanceof RectF)) return null;
        RectF rect = new RectF((RectF) location);
        if (rect.isEmpty()) return null;
        return rect;
    }

    /**
     * Reads the per-character rectangles out of a field's extras.
     *
     * <p>The typed overload is API 33; the untyped one is deprecated there
     * but is the only form on API 26-32, and both return the same
     * {@link RectF} array. The suppression is for that deprecated call alone.
     */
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

    /**
     * Reports a caret move only when it happened in the field the overlay is
     * already anchored to.
     *
     * <p>A selection change carries no text, only the indices, and those are
     * ignored here: the event is used as a signal that the caret moved, not
     * as a source of anything. The package and window of the event must match
     * the remembered field, because a background editor that moves its own
     * selection (a field in another app, or another window of the same app)
     * must not drag the pill across the screen while the user types here.
     */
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
        // The event stream comes from every window on screen and can race with
        // windows closing. A single uncaught exception here crashes the whole
        // accessibility service, which the system then shows as "keeps stopping"
        // and repeatedly restarts — perceived as constant app crashes. Never let
        // an event take the service down.
        try {
            if (event == null) {
                return;
            }
            CharSequence eventPkg = event.getPackageName();
            int eventType = event.getEventType();
            if (eventPkg != null && getPackageName().contentEquals(eventPkg)) {
                // Our own windows are the overlay and the voice keyboard.
                // The overlay's own window changes must not look like the user
                // leaving a text field, but opening one of our activities is a
                // real change: the field in the other app is gone.
                if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        && isOwnActivityWindow(event.getClassName())) {
                    notifyFocusListener(false);
                }
                return;
            }
            // The on-screen keyboard is another app's window: opening it or
            // tapping its keys must not read as the text field losing focus,
            // or the bubble would disappear exactly when the user types.
            if (isInputMethodPackage(eventPkg)) {
                return;
            }

            // The focused window changed: the previously remembered node belongs
            // to a window that may already be gone. Release it so a later
            // performInsert() cannot target a stale/destroyed node.
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                flushEditObservation();
                clearLastFocusedNode();
                return;
            }

            if (eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                handleTextChangedEvent(event, eventPkg);
                return;
            }

            // The caret moved inside a field (a keystroke, an arrow key, a
            // tap): the pill belongs next to the new position, and the
            // overlay decides how often it may re-read it.
            if (eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) {
                handleSelectionChangedEvent(event, eventPkg);
                return;
            }

            if (eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                AccessibilityNodeInfo source = event.getSource();
                if (source == null) {
                    // Some fields report focus without an event source. Ask
                    // the active window afterwards which node holds focus
                    // instead of guessing from an event with no node.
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
                    // A button, a list row or a menu took focus: as far as
                    // this event says, the field lost the cursor. The
                    // remembered node stays (a later insert may still target
                    // it), but the overlay is told so a bubble scoped to text
                    // fields can step aside.
                    int sourceWindowId = -1;
                    try {
                        sourceWindowId = source.getWindowId();
                        Log.i(TAG, "focus left the field: " + source.getClassName());
                    } catch (RuntimeException ignored) {
                    }
                    release(source);
                    notifyFocusListener(false);
                    // Custom toolbars (Chrome's URL bar, for one) report the
                    // toolbar as accessible focus and never send a second
                    // event for the field itself, even though the field
                    // still holds input focus. Verify what the window's real
                    // input focus is before leaving the bubble hidden.
                    scheduleInputFocusVerification(sourceWindowId);
                }
            }
        } catch (RuntimeException t) {
            // Never crash the accessibility service from a single bad event.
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

    /**
     * Releases a node reference. {@code AccessibilityNodeInfo.recycle()} is a
     * no-op (and deprecated) from API 33, where these objects are ordinary
     * garbage-collected references; below that it is required to return the
     * pooled instance.
     */
    private static void release(AccessibilityNodeInfo node) {
        if (node == null) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                node.recycle();
            } catch (RuntimeException e) {
                // Already recycled — nothing to do.
            }
        }
    }

    /**
     * Copies a node reference so the cached node can be handed to the insertion
     * path without either side recycling the other's instance. Below API 33 this
     * must be a real {@code obtain()}; from API 33 the reference is simply shared.
     */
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

    /**
     * Thread-safe convenience wrapper that captures a bounded
     * {@link DictationContext} from the active accessibility service instance,
     * or returns {@link DictationContext#EMPTY} when the service is disabled.
     */
    public static DictationContext captureActiveContextSnapshot() {
        FloatingDictationAccessibilityService service = sInstance;
        return service != null ? service.captureContextSnapshot() : DictationContext.EMPTY;
    }

    /**
     * Thread-safe snapshot of the currently focused editable field in another
     * app (package name, text before cursor, and selected text).
     *
     * <p>Synchronized consistently with {@link #mLastFocusedNode} and never
     * retains any {@link AccessibilityNodeInfo} reference beyond this call.
     * Stale or recycled nodes degrade cleanly to {@link DictationContext#EMPTY}.</p>
     */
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

    /**
     * Pure helper that slices {@code fullText} into {@code textBeforeCursor}
     * and {@code selectedText} using the reported selection offsets.
     *
     * <p>Unknown or out-of-range offsets (some fields report {@code -1})
     * degrade to treating the full text as preceding context with no selection,
     * matching {@link #insertAtSelection}.</p>
     */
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

    /**
     * How a finished transcript reached the user's app: the overlay reports
     * what actually happened instead of calling every outcome an insertion.
     */
    public enum Delivery {
        /** The text was inserted at the cursor of the focused field. */
        INSERTED,
        /** Direct insertion was refused; the text is on the clipboard. */
        COPIED,
        /** Neither insertion nor the clipboard write worked. */
        FAILED
    }

    /**
     * Inserts {@code text} into the active focused text field, falling back to
     * the clipboard when that is not possible.
     *
     * @return which of the two mechanisms delivered the text, so the caller can
     *     tell the user the truth ("Inserted" or "Copied to clipboard").
     */
    public static Delivery deliverText(Context context, CharSequence text) {
        if (text == null || text.length() == 0) return Delivery.FAILED;
        FloatingDictationAccessibilityService service = sInstance;
        if (service != null) return service.performInsert(text);
        // The accessibility service is not connected (the user never enabled
        // it, or Android unbound it): the clipboard is the only mechanism
        // left, and the caller says so rather than claiming an insertion.
        return copyToClipboardFallback(context, text) ? Delivery.COPIED : Delivery.FAILED;
    }

    /**
     * Tiered text insertion into the currently focused window node:
     * <ol>
     *   <li>{@code ACTION_PASTE} via the clipboard (respects the cursor and the
     *       current selection, and notifies the field's own text watchers), then</li>
     *   <li>{@code ACTION_SET_TEXT} with an explicit inserted-at-cursor string and
     *       an explicit resulting selection, then</li>
     *   <li>clipboard write + toast.</li>
     * </ol>
     *
     * @return {@link Delivery#INSERTED} for the two insert actions,
     *     {@link Delivery#COPIED} for the clipboard fallback and
     *     {@link Delivery#FAILED} when nothing could be delivered.
     */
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
                // findFocus() hands back a new instance that we own and must
                // release; the cached node is only borrowed.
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

                // Priority 1: ACTION_PASTE inserts at the cursor and replaces the
                // selection, exactly like a user pressing Paste.
                if (setClipboardSafely(this, text) && targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
                    Log.i(TAG, "Inserted text via ACTION_PASTE");
                    if (!isPassword && !targetPkg.isEmpty() && !targetPkg.equals(ownPkg)) {
                        startEditObservation(text.toString(), targetPkg);
                    }
                    return Delivery.INSERTED;
                }

                // Priority 2: ACTION_SET_TEXT. The previous implementation
                // concatenated `existing + " " + text`, which ignored the cursor
                // and the selection entirely: dictating into the middle of a
                // sentence appended to the end, and dictating over a selection
                // destroyed the field's content order. Insert at the real
                // selection instead, and leave the caret after the inserted text.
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

        // Priority 3: fallback clipboard write. No focused field, a field that
        // refused both actions, or a password field: the text is copied and the
        // caller tells the user to paste it instead of pretending it landed.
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

    /**
     * Splices {@code insert} into {@code existing} at the current selection,
     * replacing only the selected range. Reversed selection bounds
     * ({@code selStart > selEnd}, e.g. from right-to-left handle drags) are
     * normalized to {@code [min, max]} to match {@link #extractContextFromText}.
     * Pure and side-effect free so the insertion contract is unit-testable
     * without a device.
     *
     * <p>An unknown or out-of-range selection (some fields report -1) degrades to
     * appending at the end, which is the previous behaviour for the cases where
     * the selection genuinely is not knowable.
     */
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

    /** Caret offset after {@link #insertAtSelection} has been applied. */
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

    /**
     * Writes to the clipboard without ever throwing. On Android 10+ a background
     * app cannot read the clipboard, but writing it is permitted, which is all
     * the paste path needs.
     */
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

    /**
     * Last-resort fallback: copy the transcript and tell the user, so the text is
     * never lost when direct insertion is impossible (no focused field, a field
     * that refuses the action, or a locked-down app).
     */
    public static boolean copyToClipboardFallback(Context context, CharSequence text) {
        if (context == null || text == null || text.length() == 0) {
            return false;
        }
        Context appContext = context.getApplicationContext();
        if (!setClipboardSafely(appContext, text)) {
            // Both targets failed: direct insertion was refused and the clipboard
            // write threw. There is no third mechanism, and returning false
            // silently dropped the transcript — the caller only learns that
            // nothing happened. Say so, so the user can read it off the overlay
            // panel and copy it by hand.
            Log.e(TAG, "Neither accessibility insertion nor the clipboard write succeeded");
            toast(appContext, R.string.accessibility_paste_failed);
            return false;
        }
        toast(appContext, R.string.a11y_copied_to_clipboard);
        return true;
    }

    /** Shows a toast from the main looper, never throwing (a background app can be
     *  refused the right to show it, which must not break the caller). */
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
