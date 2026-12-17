package com.marodriguezd.auratranscribe

import android.text.InputType

object InputFieldHeuristic {
    const val MIN_VISIBLE_PX: Int = 8

    @JvmStatic
    fun isUsableTextField(
        ownPackage: Boolean,
        editable: Boolean,
        enabled: Boolean,
        password: Boolean,
        inputType: Int,
        widthPx: Int,
        heightPx: Int,
    ): Boolean {
        if (ownPackage) return false
        if (!editable || !enabled) return false
        if (password) return false
        if (isDigitalField(inputType)) return false
        return widthPx >= MIN_VISIBLE_PX && heightPx >= MIN_VISIBLE_PX
    }

    @JvmStatic
    fun isDigitalField(inputType: Int): Boolean {
        val cls = inputType and InputType.TYPE_MASK_CLASS
        return cls == InputType.TYPE_CLASS_NUMBER
            || cls == InputType.TYPE_CLASS_PHONE
            || cls == InputType.TYPE_CLASS_DATETIME
    }
}
