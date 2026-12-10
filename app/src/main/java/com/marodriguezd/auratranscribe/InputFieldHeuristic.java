package com.marodriguezd.auratranscribe;

import android.text.InputType;

final class InputFieldHeuristic {
    static final int MIN_VISIBLE_PX = 8;

    private InputFieldHeuristic() {
    }

    static boolean isUsableTextField(boolean ownPackage,
                                     boolean editable,
                                     boolean enabled,
                                     boolean password,
                                     int inputType,
                                     int widthPx,
                                     int heightPx) {
        if (ownPackage) return false;
        if (!editable || !enabled) return false;
        if (password) return false;
        if (isDigitalField(inputType)) return false;
        return widthPx >= MIN_VISIBLE_PX && heightPx >= MIN_VISIBLE_PX;
    }

    static boolean isDigitalField(int inputType) {
        int cls = inputType & InputType.TYPE_MASK_CLASS;
        return cls == InputType.TYPE_CLASS_NUMBER
                || cls == InputType.TYPE_CLASS_PHONE
                || cls == InputType.TYPE_CLASS_DATETIME;
    }
}
