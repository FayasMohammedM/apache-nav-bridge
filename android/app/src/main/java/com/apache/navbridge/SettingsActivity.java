package com.apache.navbridge;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import com.apache.navbridge.ui.ThemeManager;
import com.google.android.material.button.MaterialButtonToggleGroup;

/**
 * App settings screen with Appearance (System / Light / Dark) theme selector.
 */
public class SettingsActivity extends AppCompatActivity {

    private MaterialButtonToggleGroup themeToggleGroup;
    private boolean updatingToggle = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        themeToggleGroup = findViewById(R.id.themeToggleGroup);

        themeToggleGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked || updatingToggle) {
                return;
            }
            if (checkedId == R.id.btnThemeLight) {
                ThemeManager.setMode(this, AppCompatDelegate.MODE_NIGHT_NO);
            } else if (checkedId == R.id.btnThemeDark) {
                ThemeManager.setMode(this, AppCompatDelegate.MODE_NIGHT_YES);
            } else {
                ThemeManager.setMode(this, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncThemeSelection();
    }

    private void syncThemeSelection() {
        updatingToggle = true;
        int mode = ThemeManager.getMode(this);
        int targetId;
        if (mode == AppCompatDelegate.MODE_NIGHT_NO) {
            targetId = R.id.btnThemeLight;
        } else if (mode == AppCompatDelegate.MODE_NIGHT_YES) {
            targetId = R.id.btnThemeDark;
        } else {
            targetId = R.id.btnThemeSystem;
        }
        themeToggleGroup.check(targetId);
        updatingToggle = false;
    }
}
