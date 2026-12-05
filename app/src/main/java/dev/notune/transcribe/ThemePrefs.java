package dev.notune.transcribe;

import android.content.Context;
import android.content.res.Configuration;

import androidx.appcompat.app.AppCompatDelegate;

public final class ThemePrefs {
    private static final String TAG = "ThemePrefs";
    private static final String FILE_NAME = "theme_mode";

    private ThemePrefs() {}

    public static int getMode(Context context) {
        int mode = MarkerFileHelper.readInt(context, FILE_NAME, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        if (mode == AppCompatDelegate.MODE_NIGHT_NO
                || mode == AppCompatDelegate.MODE_NIGHT_YES
                || mode == AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM) {
            return mode;
        }
        return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    public static void setMode(Context context, int mode) {
        MarkerFileHelper.writeInt(context, FILE_NAME, mode);
        AppCompatDelegate.setDefaultNightMode(mode);
    }

    public static void apply(Context context) {
        AppCompatDelegate.setDefaultNightMode(getMode(context));
    }

    public static Context wrapForNight(Context base, int mode) {
        int night;
        if (mode == AppCompatDelegate.MODE_NIGHT_YES) {
            night = Configuration.UI_MODE_NIGHT_YES;
        } else if (mode == AppCompatDelegate.MODE_NIGHT_NO) {
            night = Configuration.UI_MODE_NIGHT_NO;
        } else {
            return base;
        }
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
        return base.createConfigurationContext(config);
    }

    public static boolean isNight(Context context) {
        int flags = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return flags == Configuration.UI_MODE_NIGHT_YES;
    }
}
