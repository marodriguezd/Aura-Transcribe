package com.marodriguezd.auratranscribe.ui.ime

import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Hosts a [ComposeView] as an `InputMethodService`'s input view with a
 * hand-driven lifecycle — the P4 bubble host's recipe
 * (`ui/bubble/BubbleComposeHost`, production since PR #176) carried to
 * the IME window.
 *
 * An `InputMethodService` is a `Service`, not a `LifecycleOwner`, and
 * the input view is attached by the IME framework to the keyboard
 * window — no Activity, no `ComponentActivity`. Compose needs three
 * owners discoverable from the view tree before it will compose; this
 * host is all three, and they are registered at **two** levels,
 * because Compose looks them up at two different heights:
 *
 * - On the [ComposeView] itself, before the view leaves
 *   `onCreateInputView`: the composition-time lookups
 *   (`LocalLifecycleOwner` and friends) walk up from inside the
 *   composition and pass the view, so its own tags answer them.
 * - On the window's **content child**, at attach time, by
 *   [ImeInputAnchorFrame] — the frame around the [ComposeView] that
 *   the service actually returns. Creating the composition resolves
 *   the window recomposer first, and that resolution anchors at the
 *   direct child of `android.R.id.content` (the framework's
 *   `parentPanel` in the IME window, **above** the returned view) and
 *   walks up from there only: tags on the `ComposeView` are below the
 *   anchor and invisible to it, and no platform code installs owners
 *   on a service window's decor chain. Without the frame the lookup
 *   throws `ViewTreeLifecycleOwner not found from …/parentPanel`
 *   inside `setInputView` — the 1.3.0 device crash this split fixes.
 *   The overlay hosts (bubble, subtitles) need no frame: their view
 *   is added straight to the `WindowManager`, so it **is** its own
 *   anchor and the first level suffices.
 *
 * ```
 * create()            performRestore(null) + ON_CREATE   (before the return)
 * view attached       ON_START, ON_RESUME                (framework attaches)
 * view detached       ON_PAUSE, ON_STOP                  (framework detaches)
 * dispose()           ON_DESTROY + disposeComposition() + viewModelStore.clear()
 * ```
 *
 * The deltas against the overlay host are about *who drives the
 * attachment*:
 *
 * - The overlay service adds and removes its view itself; here the
 *   **framework** attaches/detaches the returned view on its own
 *   schedule. The recipe does not care: attach/detach still arrive as
 *   the view's `OnAttachStateChangeListener`, and the transitions stay
 *   guarded by current state.
 * - Hiding the keyboard does **not** detach the input view (the IME
 *   window is hidden, the view stays attached), so the composition
 *   remains RESUMED while hidden. The View era pays nothing there —
 *   a hidden view does not draw. The composition must not run its
 *   level animation into a hidden window either, so the service
 *   pushes [windowVisible] from `onWindowShown`/`onWindowHidden`
 *   (it already tracks exactly that, including the static
 *   `isWindowVisible()` the bubble reads) and the record surface
 *   gates its animation on it.
 * - The service re-creates the input view on a theme change
 *   (`onStartInputView` → `setInputView(onCreateInputView())`). Each
 *   re-creation builds a **new host**; the old host's [dispose] is the
 *   service's job at replacement time — detach alone only disposes
 *   the composition (the pinned strategy), it does not destroy the
 *   registry or clear the store.
 *
 * Composition disposal is pinned to
 * [ViewCompositionStrategy.DisposeOnDetachedFromWindow], as in the
 * overlay: detach is the IME's teardown signal for an input view.
 * [dispose] remains the hard stop and is idempotent.
 *
 * State flows live here, not in the composable: the service pushes an
 * [ImeUiState] wherever it wrote the views' fields in the View era,
 * the live audio level wherever it called the classic level
 * view's `setLevel` (the view was retired in wave 6)
 * (`onAudioLevel`, already posted to the main handler), and the
 * window visibility from its show/hide overrides. The composition
 * only reads. Everything is main-thread confined, exactly like the
 * service that owns this host.
 */
class ImeComposeHost(context: Context) :
    LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val viewModelStore: ViewModelStore
        get() = store

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    /** What the keyboard paints; written by the service, read by the composition. */
    val uiState = MutableStateFlow(ImeUiState.INITIAL)

    /** Latest engine audio level in `[0, 1]`; the record halo's only input. */
    val audioLevel = MutableStateFlow(0f)

    /** Whether the IME window is on screen. Pushed from
     * `onWindowShown`/`onWindowHidden`: hiding does not detach the
     * input view, so this flow is what pauses the halo's animation
     * while the keyboard is away (the overlay host's R4 mitigation,
     * same shape). */
    val windowVisible = MutableStateFlow(false)

    /** Dark theme for the keyboard's `AuraTheme`, following the app's
     * ThemePrefs marker (the overlay's R2 decision): pushed at input
     * view creation, where the View era wrapped the inflation context
     * for night. */
    val darkTheme = MutableStateFlow(false)

    val view: ComposeView = ComposeView(context).apply {
        setViewTreeLifecycleOwner(this@ImeComposeHost)
        setViewTreeViewModelStoreOwner(this@ImeComposeHost)
        setViewTreeSavedStateRegistryOwner(this@ImeComposeHost)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                moveTo(Lifecycle.Event.ON_START)
                moveTo(Lifecycle.Event.ON_RESUME)
            }

            override fun onViewDetachedFromWindow(v: View) {
                moveTo(Lifecycle.Event.ON_PAUSE)
                moveTo(Lifecycle.Event.ON_STOP)
            }
        })
    }

    /** The view the service returns from `onCreateInputView`: [view]
     * inside the anchor frame that installs this host's owners on the
     * window's content child at attach time (see the class doc for
     * why the bare [view] cannot be returned). Everything else the
     * service and the composition touch is [view]; only the
     * framework-facing hand-off goes through the frame. */
    val inputView: View = ImeInputAnchorFrame(context, this, view)

    /** One-shot setup, before the view is returned from
     * `onCreateInputView`. Restores the (empty, in an IME) saved-state
     * registry and moves the lifecycle to CREATED; the framework's
     * attach does the rest. */
    fun create() {
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun setContent(content: @Composable () -> Unit) {
        view.setContent(content)
    }

    /** Pushes a new snapshot and keeps the view's `keepScreenOn` in
     * step with the work state — held while a dictation is live or a
     * result is in flight ([ImeUiState.statePanelVisible]), so the
     * screen cannot sleep during the processing stretch either; the
     * View era set it on the input view inside
     * `updateRecordButtonUI`; the flag lives on the view, not in
     * the composition, so it is applied here, at the single push
     * point. */
    fun pushState(state: ImeUiState) {
        uiState.value = state
        view.keepScreenOn = state.statePanelVisible
    }

    /** Terminal teardown: destroy the lifecycle, drop the composition
     * synchronously and clear the store, so a destroyed (or replaced)
     * input view leaves nothing composed behind. Idempotent. */
    fun dispose() {
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        view.disposeComposition()
        store.clear()
    }

    /** Dispatches [event] only when it moves the registry forward from
     * a state where that event is legal, so attach/detach pairs in any
     * order stay a well-formed lifecycle. */
    private fun moveTo(event: Lifecycle.Event) {
        val current = lifecycleRegistry.currentState
        val legal = when (event) {
            Lifecycle.Event.ON_START -> current == Lifecycle.State.CREATED
            Lifecycle.Event.ON_RESUME -> current == Lifecycle.State.STARTED
            Lifecycle.Event.ON_PAUSE -> current == Lifecycle.State.RESUMED
            Lifecycle.Event.ON_STOP -> current == Lifecycle.State.STARTED
            else -> false
        }
        if (legal) lifecycleRegistry.handleLifecycleEvent(event)
    }
}
