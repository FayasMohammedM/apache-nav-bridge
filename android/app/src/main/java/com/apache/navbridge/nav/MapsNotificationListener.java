package com.apache.navbridge.nav;

import android.app.Notification;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import com.apache.navbridge.ble.BleNavigationService;
import com.apache.navbridge.protocol.ManeuverType;

import java.util.Locale;

/**
 * Listens for active Google Maps navigation notifications and incoming message
 * notifications, forwarding them to BleNavigationService.
 */
public class MapsNotificationListener extends NotificationListenerService {

    private static final String TAG = "MapsNavListener";
    public static final String MAPS_PACKAGE = "com.google.android.apps.maps";
    private static final String PREFS_NAME = "apache_nav_prefs";
    public static final String KEY_MSG_ALERTS = "msg_alerts_enabled";
    private static final long DUPLICATE_SUPPRESS_MS = 5000L;
    private static final long THROTTLE_MS = 800L;
    private static final long MSG_COOLDOWN_MS = 3000L;

    public static boolean isMessageAlertsEnabled(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_MSG_ALERTS, false);
    }

    public static void setMessageAlertsEnabled(Context ctx, boolean enabled) {
        ctx.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_MSG_ALERTS, enabled)
                .apply();
    }

    private String lastSignature = "";
    private int lastOpcode = -1;
    private long lastSentAtMs = 0L;
    private long lastMsgSentMs = 0L;

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) {
            return;
        }
        Notification notification = sbn.getNotification();
        if (notification == null || notification.extras == null || !BleNavigationService.isRunning()) {
            return;
        }

        if (!MAPS_PACKAGE.equals(sbn.getPackageName())) {
            handleMessageNotification(sbn, notification);
            return;
        }

        // Ignore non-ongoing summary/promotional notifications or if BLE service isn't active
        if ((notification.flags & Notification.FLAG_ONGOING_EVENT) == 0 || !BleNavigationService.isRunning()) {
            return;
        }

        Bundle extras = notification.extras;
        String title = charSeqToString(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = charSeqToString(extras.getCharSequence(Notification.EXTRA_TEXT));
        String subText = charSeqToString(extras.getCharSequence(Notification.EXTRA_SUB_TEXT));
        String bigText = charSeqToString(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));

        ManeuverType iconFallback = null;
        if (ManeuverType.fromInstructionOrNull(text) == null
                && ManeuverType.fromInstructionOrNull(title) == null) {
            iconFallback = MapsIconClassifier.classify(this, notification);
        }
        NavUpdate update = MapsNotificationParser.parse(title, text, subText, bigText, iconFallback);
        if (update == null) {
            return;
        }

        long now = System.currentTimeMillis();
        String sig = update.instruction + "|" + update.distanceMeters + "|" + update.etaMinutes + "|" + update.maneuver.getOpcode();
        boolean opcodeChanged = update.maneuver.getOpcode() != lastOpcode;
        if (!opcodeChanged) {
            if (sig.equals(lastSignature) && (now - lastSentAtMs) < DUPLICATE_SUPPRESS_MS) {
                return;
            }
            if ((now - lastSentAtMs) < THROTTLE_MS) {
                return;
            }
        }
        lastSignature = sig;
        lastOpcode = update.maneuver.getOpcode();
        lastSentAtMs = now;

        Log.d(TAG, "Parsed Maps nav: " + update.instruction + " | " + update.distanceMeters + "m | etaMin=" + update.etaMinutes + " | opcode=" + update.maneuver.getOpcode());
        Intent intent = new Intent(this, BleNavigationService.class);
        intent.setAction(BleNavigationService.ACTION_SEND_NAV);
        intent.putExtra(BleNavigationService.EXTRA_INSTRUCTION, update.instruction);
        intent.putExtra(BleNavigationService.EXTRA_DISTANCE_METERS, update.distanceMeters);
        intent.putExtra(BleNavigationService.EXTRA_ETA_MINUTES, update.etaMinutes);
        intent.putExtra(BleNavigationService.EXTRA_TOTAL_METERS, update.totalRemainingMeters);
        intent.putExtra(BleNavigationService.EXTRA_ARROW_OPCODE, update.maneuver.getOpcode());
        intent.putExtra(BleNavigationService.EXTRA_ETA_TEXT, update.etaText);
        startService(intent);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null || !MAPS_PACKAGE.equals(sbn.getPackageName())) {
            return;
        }
        Notification notification = sbn.getNotification();
        if (notification != null && (notification.flags & Notification.FLAG_ONGOING_EVENT) != 0) {
            Log.d(TAG, "Maps ongoing navigation ended; clearing cluster nav");
            lastSignature = "";
            lastOpcode = -1;
            if (!BleNavigationService.isRunning()) {
                return;
            }
            Intent intent = new Intent(this, BleNavigationService.class);
            intent.setAction(BleNavigationService.ACTION_CLEAR_NAV);
            startService(intent);
        }
    }

    private void handleMessageNotification(StatusBarNotification sbn, Notification notification) {
        if (!isMessageAlertsEnabled(this)) {
            return;
        }
        if ((notification.flags & Notification.FLAG_ONGOING_EVENT) != 0
                || (notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return;
        }
        String pkg = sbn.getPackageName();
        boolean isMsgCategory = Notification.CATEGORY_MESSAGE.equals(notification.category)
                || "com.google.android.apps.messaging".equals(pkg)
                || "com.android.mms".equals(pkg)
                || "com.whatsapp".equals(pkg);
        if (!isMsgCategory) {
            return;
        }

        long now = System.currentTimeMillis();
        if ((now - lastMsgSentMs) < MSG_COOLDOWN_MS) {
            return;
        }
        lastMsgSentMs = now;

        String sender = charSeqToString(notification.extras.getCharSequence(Notification.EXTRA_TITLE)).trim();
        String payload = sender.isEmpty() ? "NEW MESSAGE" : ("SMS FROM " + sender.toUpperCase(Locale.US));

        Intent intent = new Intent(this, BleNavigationService.class);
        intent.setAction(BleNavigationService.ACTION_SEND_SMS_ALERT);
        intent.putExtra(BleNavigationService.EXTRA_ALERT_TEXT, payload);
        startService(intent);
    }

    private static String charSeqToString(CharSequence cs) {
        return cs != null ? cs.toString() : "";
    }
}
