package com.apache.navbridge.alerts;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.telephony.TelephonyManager;

import androidx.core.content.ContextCompat;

import com.apache.navbridge.ble.BleNavigationService;

/**
 * Listens for incoming phone calls and forwards caller name/number (5B 43)
 * to the Apache cluster when Call Alerts are enabled.
 */
public class CallStateReceiver extends BroadcastReceiver {

    private static final String PREFS_NAME = "apache_nav_prefs";
    public static final String KEY_CALL_ALERTS = "call_alerts_enabled";

    public static boolean isCallAlertsEnabled(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_CALL_ALERTS, false);
    }

    public static void setCallAlertsEnabled(Context ctx, boolean enabled) {
        ctx.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_CALL_ALERTS, enabled)
                .apply();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) {
            return;
        }
        if (!isCallAlertsEnabled(context) || !BleNavigationService.isRunning()) {
            return;
        }

        String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (TelephonyManager.EXTRA_STATE_RINGING.equals(state)) {
            String number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
            String display = resolveCallerDisplay(context, number);

            Intent svc = new Intent(context, BleNavigationService.class);
            svc.setAction(BleNavigationService.ACTION_SEND_CALL_ALERT);
            svc.putExtra(BleNavigationService.EXTRA_ALERT_TEXT, display);
            context.startService(svc);
        } else if (TelephonyManager.EXTRA_STATE_IDLE.equals(state)
                || TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state)) {
            Intent svc = new Intent(context, BleNavigationService.class);
            svc.setAction(BleNavigationService.ACTION_CLEAR_CALL_ALERT);
            context.startService(svc);
        }
    }

    private static String resolveCallerDisplay(Context context, String number) {
        if (number == null || number.trim().isEmpty()) {
            return "Incoming call";
        }
        String cleanNumber = number.trim();
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED) {
            try {
                Uri uri = Uri.withAppendedPath(
                        ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                        Uri.encode(cleanNumber)
                );
                try (Cursor c = context.getContentResolver().query(
                        uri,
                        new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME},
                        null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        String name = c.getString(0);
                        if (name != null && !name.trim().isEmpty()) {
                            return name.trim().toUpperCase();
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return cleanNumber;
    }
}
