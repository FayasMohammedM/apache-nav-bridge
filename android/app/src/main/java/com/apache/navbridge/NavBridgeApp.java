package com.apache.navbridge;

import android.app.Application;

import com.apache.navbridge.ui.ThemeManager;

/**
 * Application entry point that applies the saved theme before any Activity is created.
 */
public class NavBridgeApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        ThemeManager.apply(this);
    }
}
