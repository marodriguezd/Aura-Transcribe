package com.marodriguezd.auratranscribe

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Collections
import java.util.LinkedHashMap

object LocalePrefs {

    const val AUTO = "auto"
    const val EN = "en"
    const val DE = "de"
    const val ES = "es"
    const val FR = "fr"
    const val IT = "it"
    const val ZH_HANS = "zh-Hans"

    @JvmField
    val SUPPORTED: List<String> = Collections.unmodifiableList(
        listOf(EN, ES, DE, FR, IT, ZH_HANS)
    )

    private val NATIVE_NAMES: Map<String, String> = Collections.unmodifiableMap(
        LinkedHashMap<String, String>().apply {
            put(EN, "English")
            put(ES, "Español")
            put(DE, "Deutsch")
            put(FR, "Français")
            put(IT, "Italiano")
            put(ZH_HANS, "中文（简体）")
        }
    )

    private const val FILE_NAME = MarkerStore.APP_UI_LANGUAGE

    @JvmStatic
    fun nativeName(tag: String): String {
        val name = NATIVE_NAMES[tag]
        return if (name != null) name else tag
    }

    @JvmStatic
    fun isSupported(tag: String?): Boolean {
        return tag != null && SUPPORTED.contains(tag.trim())
    }

    @JvmStatic
    fun getTag(context: Context): String {
        var tag: String? = MarkerFileHelper.readString(context, FILE_NAME, AUTO)
        if (tag == null) return AUTO
        tag = tag.trim()
        if (tag.isEmpty() || AUTO == tag) return AUTO
        return if (SUPPORTED.contains(tag)) tag else AUTO
    }

    @JvmStatic
    fun setTag(context: Context, tag: String?) {
        var normalized = if (tag == null) AUTO else tag.trim()
        if (AUTO != normalized && !SUPPORTED.contains(normalized)) normalized = AUTO
        MarkerFileHelper.writeString(context, FILE_NAME, normalized)
        apply(context)
    }

    @JvmStatic
    fun apply(context: Context) {
        val tag = getTag(context)
        if (AUTO == tag) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        } else {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }
    }
}
