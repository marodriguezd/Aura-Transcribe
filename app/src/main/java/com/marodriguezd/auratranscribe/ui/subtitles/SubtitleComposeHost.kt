package com.marodriguezd.auratranscribe.ui.subtitles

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
 * Hosts a [ComposeView] inside the live-subtitle overlay window with a
 * hand-driven lifecycle — the bubble host's recipe
 * (`ui/bubble/BubbleComposeHost`, P4) carried to the subtitle service.
 *
 * A `Service` is not a `LifecycleOwner`, and the caption window is
 * attached straight to the `WindowManager`, so the host is all three
 * owners Compose looks up in the view tree, registers itself on the
 * [ComposeView] before `addView`, and drives the registry from the
 * view's attach state:
 *
 * ```
 * create()            performRestore(null) + ON_CREATE   (before addView)
 * view attached       ON_START, ON_RESUME                (window on screen)
 * view detached       ON_PAUSE, ON_STOP                  (removeView)
 * dispose()           ON_DESTROY + disposeComposition() + viewModelStore.clear()
 * ```
 *
 * Session shape: the subtitle service builds a fresh view per session
 * today (every `setupOverlay()` re-inflates and creates a new
 * stabilizer and segment buffer), so the host is **session-scoped** —
 * one host per session, created where the layout is inflated today and
 * disposed right after the stop path removes the view, mirroring
 * `removeOverlay()` + the service's teardown order. Nothing is reused
 * across sessions, so no state can leak from a dead session into a
 * restarted one (the service's generation guards keep doing their job
 * upstream of this host regardless).
 *
 * The theme arrives the bubble host's way: a pushed [darkTheme]
 * flow the service sets at setup from the app's `ThemePrefs`
 * marker, because the visual phase (DV-6.9) dresses the caption in
 * the house tinted glass, whose tint and text resolve from the
 * colour scheme — what the user picked in Settings is what the
 * strip wears, not the host app's night mode underneath it. Before
 * that phase the caption wore the fixed overlay scrim tokens and
 * needed no theme; the glass is what brought the flow here. What
 * the service pushes is the caption snapshot, wherever it calls
 * `setText` today, plus this one theme bit per session.
 */
class SubtitleComposeHost(context: Context) :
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

    /** What the caption surface paints; written by the owner (the
     * service, at its current `setText` sites), read by the composition. */
    val captionState = MutableStateFlow(SubtitleCaptionState.EMPTY)

    /** Dark theme for the caption's `AuraTheme`, following the
     * app's ThemePrefs marker: the service pushes it at setup,
     * before the view is added — the bubble host's pushed-theme
     * recipe (`ui/bubble/BubbleComposeHost`), carried here when
     * the visual phase gave the strip the house glass. */
    val darkTheme = MutableStateFlow(false)

    val view: ComposeView = ComposeView(context).apply {
        setViewTreeLifecycleOwner(this@SubtitleComposeHost)
        setViewTreeViewModelStoreOwner(this@SubtitleComposeHost)
        setViewTreeSavedStateRegistryOwner(this@SubtitleComposeHost)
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

    /** One-shot setup, before the view is added to the window. */
    fun create() {
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun setContent(content: @Composable () -> Unit) {
        view.setContent(content)
    }

    /** Terminal teardown: the caller removes the view from the window
     * first (the stop path's `removeView`), then this — destroy,
     * dispose, clear. Idempotent. */
    fun dispose() {
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        view.disposeComposition()
        store.clear()
    }

    /** Dispatches [event] only when it moves the registry forward from
     * a state where that event is legal, so attach/detach pairs in any
     * order stay a well-formed lifecycle (same guard as the bubble host). */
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
