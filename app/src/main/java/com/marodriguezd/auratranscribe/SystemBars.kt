package com.marodriguezd.auratranscribe

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

object SystemBars {

    @JvmStatic
    fun pad(rootView: View?) {
        apply(rootView, false)
    }

    @JvmStatic
    fun padKeepingBasePadding(rootView: View?) {
        apply(rootView, true)
    }

    private fun apply(rootView: View?, keepBasePadding: Boolean) {
        if (rootView == null) return
        val baseLeft = if (keepBasePadding) rootView.paddingLeft else 0
        val baseTop = if (keepBasePadding) rootView.paddingTop else 0
        val baseRight = if (keepBasePadding) rootView.paddingRight else 0
        val baseBottom = if (keepBasePadding) rootView.paddingBottom else 0
        ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(
                baseLeft + insets.left,
                baseTop + insets.top,
                baseRight + insets.right,
                baseBottom + insets.bottom
            )
            windowInsets
        }
    }
}
