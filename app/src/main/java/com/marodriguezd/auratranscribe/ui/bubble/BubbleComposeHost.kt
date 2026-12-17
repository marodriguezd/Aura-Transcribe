package com.marodriguezd.auratranscribe.ui.bubble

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
 * SPIKE (P4) — hosts a [ComposeView] inside the floating bubble's
 * accessibility-overlay window with a hand-driven lifecycle.
 *
 * A `Service` is not a `LifecycleOwner`, and the overlay window is
 * attached straight to the `WindowManager` — no Activity, no
 * `ComponentActivity`, no window token from an app window. Compose
 * needs three owners discoverable from the view tree before it will
 * compose: a [LifecycleOwner], a [ViewModelStoreOwner] and a
 * [SavedStateRegistryOwner]. This host is all three, sets itself on
 * the [ComposeView] before the view is attached (the view-tree lookup
 * checks the view's own tags first), and drives the registry from the
 * view's attach state, which is the only lifecycle the overlay window
 * actually has:
 *
 * ```
 * create()            performRestore(null) + ON_CREATE   (before addView)
 * view attached       ON_START, ON_RESUME                (window on screen)
 * view detached       ON_PAUSE, ON_STOP                  (removeView / hide cycle)
 * dispose()           ON_DESTROY + disposeComposition() + viewModelStore.clear()
 * ```
 *
 * The transitions are guarded by current state, so a detach that
 * arrives while merely CREATED (window never shown) cannot run the
 * registry backwards. Everything is main-thread confined, exactly like
 * the service that owns this host.
 *
 * Composition disposal is pinned explicitly to
 * [ViewCompositionStrategy.DisposeOnDetachedFromWindow]: today's
 * overlay tears its view down on `removeView` (theme re-inflation,
 * destroy), and the Compose host keeps that contract instead of the
 * strategy default, which would follow the lifecycle instead.
 * [dispose] is still the hard stop: it destroys the lifecycle, drops
 * the composition synchronously and clears the store, so a destroyed
 * service leaves nothing composed behind.
 *
 * State flows live here, not in the composable: the service (the
 * implementation PR) pushes a new [BubblePillState] wherever it calls
 * `updatePillGlyph()` today, and the live audio level wherever it
 * calls `WaveformView.setLevel` today (`onAudioLevel`, already posted
 * to the main handler). The composition only reads.
 */
class BubbleComposeHost(context: Context) :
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

    /** What the pill paints; written by the owner, read by the composition. */
    val pillState = MutableStateFlow(BubblePillState.RESTING)

    /** Latest engine audio level in `[0, 1]`; the waveform's only input. */
    val audioLevel = MutableStateFlow(0f)

    val view: ComposeView = ComposeView(context).apply {
        setViewTreeLifecycleOwner(this@BubbleComposeHost)
        setViewTreeViewModelStoreOwner(this@BubbleComposeHost)
        setViewTreeSavedStateRegistryOwner(this@BubbleComposeHost)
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

    /** One-shot setup, before the view is added to the window. Restores
     * the (empty, in the overlay) saved-state registry and moves the
     * lifecycle to CREATED; attach does the rest. */
    fun create() {
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun setContent(content: @Composable () -> Unit) {
        view.setContent(content)
    }

    /** Terminal teardown, mirroring the service's `onDestroy` order for
     * the view today: detach first (the caller removes the view from
     * the window), then this — destroy, dispose, clear. Idempotent. */
    fun dispose() {
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        view.disposeComposition()
        store.clear()
    }

    /** Dispatches [event] only when it moves the registry forward from
     * a state where that event is legal, so attach/detach pairs in any
     * order (hide = GONE keeps the view attached and never reaches
     * here; removeView does) stay a well-formed lifecycle. */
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
