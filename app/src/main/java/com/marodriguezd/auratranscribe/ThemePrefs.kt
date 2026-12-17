package com.marodriguezd.auratranscribe

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate

object ThemePrefs {

    private const val FILE_NAME = MarkerStore.THEME_MODE

    @JvmStatic
    fun getMode(context: Context): Int {
        val mode = MarkerFileHelper.readInt(context, FILE_NAME, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        if (mode == AppCompatDelegate.MODE_NIGHT_NO
            || mode == AppCompatDelegate.MODE_NIGHT_YES
            || mode == AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        ) {
            return mode
        }
        return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    }

    @JvmStatic
    fun setMode(context: Context, mode: Int) {
        MarkerFileHelper.writeInt(context, FILE_NAME, mode)
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    @JvmStatic
    fun apply(context: Context) {
        AppCompatDelegate.setDefaultNightMode(getMode(context))
    }

    @JvmStatic
    fun wrapForNight(base: Context, mode: Int): Context {
        val night: Int
        if (mode == AppCompatDelegate.MODE_NIGHT_YES) {
            night = Configuration.UI_MODE_NIGHT_YES
        } else if (mode == AppCompatDelegate.MODE_NIGHT_NO) {
            night = Configuration.UI_MODE_NIGHT_NO
        } else {
            return base
        }
        val config = Configuration(base.resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        return base.createConfigurationContext(config)
    }

    @JvmStatic
    fun isNight(context: Context): Boolean {
        val flags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return flags == Configuration.UI_MODE_NIGHT_YES
    }
}
