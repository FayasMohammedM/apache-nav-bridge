package com.apache.navbridge;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;

import com.apache.navbridge.alerts.CallStateReceiver;
import com.apache.navbridge.ble.BleNavigationService;
import com.apache.navbridge.nav.MapsNotificationListener;
import com.apache.navbridge.ui.ThemeManager;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * App settings screen with Appearance (System / Light / Dark),
 * bonded-bike MAC picker, and Background/Battery shortcuts.
 */
public class SettingsActivity extends AppCompatActivity {

    private MaterialButtonToggleGroup themeToggleGroup;
    private TextView txtBikeMac;
    private MaterialSwitch switchCallAlerts;
    private MaterialSwitch switchMsgAlerts;
    private boolean updatingToggle = false;

    private final ActivityResultLauncher<String[]> callPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                boolean phoneOk = Boolean.TRUE.equals(result.get(Manifest.permission.READ_PHONE_STATE));
                CallStateReceiver.setCallAlertsEnabled(this, phoneOk);
                updatingToggle = true;
                switchCallAlerts.setChecked(phoneOk);
                updatingToggle = false;
                if (!phoneOk) {
                    Toast.makeText(this, "Phone permission required for Call Alerts", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        themeToggleGroup = findViewById(R.id.themeToggleGroup);
        txtBikeMac = findViewById(R.id.txtBikeMac);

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

        findViewById(R.id.btnPickBike).setOnClickListener(v -> showBondedBikePicker());
        findViewById(R.id.btnSettingsNotifAccess).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        findViewById(R.id.btnSettingsBattery).setOnClickListener(v -> openBatteryOptimization());

        switchCallAlerts = findViewById(R.id.switchCallAlerts);
        switchMsgAlerts = findViewById(R.id.switchMsgAlerts);

        switchCallAlerts.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingToggle) return;
            if (isChecked) {
                ensureCallPermissionsAndEnable();
            } else {
                CallStateReceiver.setCallAlertsEnabled(this, false);
            }
        });

        switchMsgAlerts.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingToggle) return;
            MapsNotificationListener.setMessageAlertsEnabled(this, isChecked);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncThemeSelection();
        txtBikeMac.setText("Target MAC: " + BleNavigationService.getTargetMac(this));
        updatingToggle = true;
        switchCallAlerts.setChecked(CallStateReceiver.isCallAlertsEnabled(this));
        switchMsgAlerts.setChecked(MapsNotificationListener.isMessageAlertsEnabled(this));
        updatingToggle = false;
    }

    private void ensureCallPermissionsAndEnable() {
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_PHONE_STATE);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_CALL_LOG);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_CONTACTS);
        }
        if (!needed.isEmpty()) {
            callPermLauncher.launch(needed.toArray(new String[0]));
        } else {
            CallStateReceiver.setCallAlertsEnabled(this, true);
        }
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

    @SuppressLint("MissingPermission")
    private void showBondedBikePicker() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Grant Bluetooth permission via Connect Bike first", Toast.LENGTH_SHORT).show();
            return;
        }
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
        if (adapter == null) {
            Toast.makeText(this, "Bluetooth unavailable", Toast.LENGTH_SHORT).show();
            return;
        }
        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        if (bonded == null || bonded.isEmpty()) {
            Toast.makeText(this, "No paired Bluetooth devices found", Toast.LENGTH_SHORT).show();
            return;
        }
        List<BluetoothDevice> devices = new ArrayList<>(bonded);
        String[] labels = new String[devices.size()];
        for (int i = 0; i < devices.size(); i++) {
            BluetoothDevice d = devices.get(i);
            String name = d.getName() != null ? d.getName() : "Unknown";
            labels[i] = name + "\n" + d.getAddress();
        }
        new AlertDialog.Builder(this)
                .setTitle("Select Paired Bike")
                .setItems(labels, (dialog, which) -> {
                    String mac = devices.get(which).getAddress();
                    BleNavigationService.setTargetMac(this, mac);
                    txtBikeMac.setText("Target MAC: " + mac);
                    Toast.makeText(this, "Target bike updated", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void openBatteryOptimization() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "Battery optimization already disabled", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            startActivity(intent);
        } catch (Exception e) {
            Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(fallback);
        }
    }
}
