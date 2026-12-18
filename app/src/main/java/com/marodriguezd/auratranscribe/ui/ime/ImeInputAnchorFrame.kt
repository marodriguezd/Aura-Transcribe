package com.marodriguezd.auratranscribe.ui.ime

import android.content.Context
import android.view.View
import android.view.ViewParent
import android.widget.FrameLayout
import androidx.core.viewtree.getParentOrViewTreeDisjointParent
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * The view `RustInputMethodService` returns from `onCreateInputView`:
 * the host's `ComposeView` inside a plain frame whose single job runs
 * at attach time — installing the host as the three ViewTree owners
 * on the window's **content child**, the view Compose anchors the
 * window's recomposer at.
 *
 * Why this exists (device crash, 1.3.0, A059): the tags
 * [ImeComposeHost] sets on its `ComposeView` answer the
 * *composition-time* lookups, which walk up from inside the
 * composition and pass the `ComposeView`. But creating the
 * composition at attach resolves the parent context through the
 * *window recomposer* (`WindowRecomposer_androidKt.getWindowRecomposer`),
 * and that resolution does not start at the `ComposeView`: it climbs
 * to the direct child of `android.R.id.content` — in the IME window
 * the framework's own `parentPanel` `LinearLayout`, one level **above**
 * the returned view — and looks the lifecycle owner up from there,
 * upward only. An `InputMethodService` is a `Service`; unlike a
 * `ComponentActivity`, nothing installs owners on the IME window's
 * decor/content chain, so the lookup found no owner anywhere and
 * threw `IllegalStateException: ViewTreeLifecycleOwner not found
 * from …/parentPanel` inside `setInputView`, on every show.
 *
 * The frame is the one point under our control that runs **before**
 * that resolution: `ViewGroup.dispatchAttachedToWindow` completes the
 * parent's own attach (this `onAttachedToWindow` included) before
 * dispatching to children, and by then the parent chain is fully
 * linked, so the anchor can be derived from the real hierarchy and
 * tagged here. The child's attach — and its composition creation —
 * runs immediately after, against an anchor that now resolves.
 *
 * The installation repeats on every attach: `setInputView` re-adds
 * the input view on every show, a configuration change can rebuild
 * the window (and its anchor) under the same view, and a theme
 * re-creation swaps in a new host whose frame overwrites the anchor's
 * tags with the live host — the anchor outlives any one host, so the
 * tags must follow the host, not be set once.
 *
 * Nothing else changes: the frame is a pass-through `FrameLayout`,
 * the `ComposeView` inside keeps `MATCH_PARENT` × `WRAP_CONTENT` —
 * the exact geometry `setInputView` imposed on it directly before —
 * and it intercepts no touch, focus or inset the child did not
 * already see.
 */
class ImeInputAnchorFrame<O>(
    context: Context,
    private val owner: O,
    child: View,
) : FrameLayout(context)
    where O : LifecycleOwner,
          O : ViewModelStoreOwner,
          O : SavedStateRegistryOwner {

    init {
        addView(
            child,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val anchor = windowAnchor()
        anchor.setViewTreeLifecycleOwner(owner)
        anchor.setViewTreeViewModelStoreOwner(owner)
        anchor.setViewTreeSavedStateRegistryOwner(owner)
    }

    /**
     * The view Compose anchors the window recomposer at, derived
     * exactly as `WindowRecomposer_androidKt.getContentChild` derives
     * it: climb parents — the first hop through the view-tree helper,
     * so a disjoint parent counts, the rest plain — until the view
     * whose parent is `android.R.id.content`; if the chain ends
     * first, the topmost view. Tagging that view (or any ancestor of
     * it) is what the upward lookup from it can see; tagging anything
     * below it is invisible to the lookup.
     */
    private fun windowAnchor(): View {
        var view: View = this
        var parent: ViewParent? = view.getParentOrViewTreeDisjointParent()
        while (parent is View) {
            if (parent.id == android.R.id.content) return view
            view = parent
            parent = view.parent
        }
        return view
    }
}
