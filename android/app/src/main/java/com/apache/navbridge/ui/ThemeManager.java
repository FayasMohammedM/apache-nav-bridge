package com.apache.navbridge.ui;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * Persists and applies the user's selected night mode preference.
 */
public final class ThemeManager {

    private static final String PREFS_NAME = "apache_nav_prefs";
    private static final String KEY_THEME_MODE = "theme_mode";

    private ThemeManager() {}

    public static void apply(Context c) {
        AppCompatDelegate.setDefaultNightMode(getMode(c));
    }

    public static int getMode(Context c) {
        SharedPreferences prefs = c.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    public static void setMode(Context c, int m) {
        SharedPreferences prefs = c.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putInt(KEY_THEME_MODE, m).apply();
        AppCompatDelegate.setDefaultNightMode(m);
    }
}
