package com.marodriguezd.auratranscribe.ui.components

import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.marodriguezd.auratranscribe.ui.theme.DialogGlassFrost

/**
 * Routes the window of the Compose dialog this is composed
 * inside through the glass kit's DIALOG verdict
 * ([DialogGlassFrost]) — the Compose half of the polish pass's
 * route D. A dialog is its own platform window: the composition
 * that paints it is hosted by the `DialogLayout` the `Dialog`
 * installs, which is the [DialogWindowProvider]; the walk starts
 * at the composition's own view and climbs until it finds that
 * provider, so the helper works whatever view hierarchy a future
 * Compose version puts in between.
 *
 * Composed inside a dialog's content it hands that window to the
 * policy once composed, and re-hands it on every recomposition —
 * the application is idempotent, and a runtime change of the
 * device's blur state is followed while the dialog lives.
 * Composed anywhere else it finds no provider and does nothing,
 * so previews and tests are untouched. The dialog's own material
 * is not painted here: blur is a window property, not a paint
 * property — this only hands the window over, exactly as the IME
 * service hands over its own.
 */
@Composable
fun FrostedDialogWindow() {
    val context = LocalContext.current
    val window = dialogWindowOf(LocalView.current)
    SideEffect {
        DialogGlassFrost.apply(context, window)
    }
}

private fun dialogWindowOf(view: View): Window? {
    var current: View? = view
    while (current != null) {
        if (current is DialogWindowProvider) return current.window
        current = current.parent as? View
    }
    return null
}
