package com.marodriguezd.auratranscribe;

import android.view.View;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

final class SystemBars {
    private SystemBars() {
    }

    static void pad(View rootView) {
        apply(rootView, false);
    }

    static void padKeepingBasePadding(View rootView) {
        apply(rootView, true);
    }

    private static void apply(View rootView, boolean keepBasePadding) {
        if (rootView == null) return;
        final int baseLeft = keepBasePadding ? rootView.getPaddingLeft() : 0;
        final int baseTop = keepBasePadding ? rootView.getPaddingTop() : 0;
        final int baseRight = keepBasePadding ? rootView.getPaddingRight() : 0;
        final int baseBottom = keepBasePadding ? rootView.getPaddingBottom() : 0;
        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(
                    baseLeft + insets.left,
                    baseTop + insets.top,
                    baseRight + insets.right,
                    baseBottom + insets.bottom);
            return windowInsets;
        });
    }
}
