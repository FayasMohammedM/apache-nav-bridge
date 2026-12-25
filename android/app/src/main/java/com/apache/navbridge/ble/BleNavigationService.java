package com.apache.navbridge.ble;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.apache.navbridge.MainActivity;
import com.apache.navbridge.R;
import com.apache.navbridge.protocol.TvsPacketEncoder;
import com.apache.navbridge.protocol.TvsTelemetryDecoder;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.UUID;

/**
 * Foreground BLE service maintaining the connection to TVS2305250458 (C0:63:80:0A:A9:3A),
 * sending the 2-second 5B 4A + 5A F1 heartbeat, and writing 5A 4E / 5B 4F navigation frames.
 */
public class BleNavigationService extends Service {

    private static final String TAG = "BleNavService";
    private static final String CHANNEL_ID = "apache_nav_bridge_ble";
    private static final int NOTIFICATION_ID = 1001;

    public static final String TARGET_MAC = "C0:63:80:0A:A9:3A";
    private static final String PREFS_NAME = "apache_nav_prefs";
    private static final String KEY_BIKE_MAC = "bike_mac";

    public static String getTargetMac(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_BIKE_MAC, TARGET_MAC);
    }

    public static void setTargetMac(Context ctx, String mac) {
        if (mac == null || mac.trim().isEmpty()) {
            return;
        }
        ctx.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_BIKE_MAC, mac.trim().toUpperCase())
                .apply();
    }
    public static final UUID TVS_SERVICE_UUID = UUID.fromString("5456534d-5647-5341-5342-454e544f5251");
    public static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    public static final String ACTION_CONNECT = "com.apache.navbridge.ACTION_CONNECT";
    public static final String ACTION_DISCONNECT = "com.apache.navbridge.ACTION_DISCONNECT";
    public static final String ACTION_SEND_NAV = "com.apache.navbridge.ACTION_SEND_NAV";
    public static final String ACTION_CLEAR_NAV = "com.apache.navbridge.ACTION_CLEAR_NAV";
    public static final String ACTION_QUERY_STATE = "com.apache.navbridge.ACTION_QUERY_STATE";
    public static final String ACTION_DISMISS_ARRIVAL = "com.apache.navbridge.ACTION_DISMISS_ARRIVAL";
    public static final String ACTION_SEND_CALL_ALERT = "com.apache.navbridge.ACTION_SEND_CALL_ALERT";
    public static final String ACTION_CLEAR_CALL_ALERT = "com.apache.navbridge.ACTION_CLEAR_CALL_ALERT";
    public static final String ACTION_SEND_SMS_ALERT = "com.apache.navbridge.ACTION_SEND_SMS_ALERT";
    public static final String EXTRA_ALERT_TEXT = "alert_text";

    private static volatile boolean serviceRunning = false;
    private static volatile boolean uiActive = false;

    public static boolean isRunning() {
        return serviceRunning;
    }

    public static void setUiActive(boolean active) {
        uiActive = active;
    }

    public static final String EXTRA_INSTRUCTION = "instruction";
    public static final String EXTRA_DISTANCE_METERS = "distance_meters";
    public static final String EXTRA_ETA_MINUTES = "eta_minutes";
    public static final String EXTRA_TOTAL_METERS = "total_meters";
    public static final String EXTRA_ARROW_OPCODE = "arrow_opcode";
    public static final String EXTRA_NAV_STATE = "nav_state";
    public static final String EXTRA_RAW_DISTANCE = "raw_distance";
    public static final String EXTRA_ETA_TEXT = "eta_text";

    public static final String ACTION_STATUS_UPDATE = "com.apache.navbridge.STATUS_UPDATE";
    public static final String EXTRA_STATE_TEXT = "state_text";
    public static final String EXTRA_LAST_HEX = "last_hex";
    public static final String EXTRA_TELEMETRY_TEXT = "telemetry_text";
    public static final String EXTRA_NAV_INSTRUCTION = "nav_instruction";
    public static final String EXTRA_NAV_DIST_M = "nav_dist_m";
    public static final String EXTRA_NAV_TOTAL_M = "nav_total_m";
    public static final String EXTRA_ROUTE_START_M = "route_start_m";
    public static final String EXTRA_NAV_ETA_TEXT = "nav_eta_text";
    public static final String EXTRA_NAV_OPCODE = "nav_opcode";
    public static final String EXTRA_SPEED = "speed";
    public static final String EXTRA_RPM = "rpm";
    public static final String EXTRA_FUEL_BARS = "fuel_bars";
    public static final String EXTRA_GEAR = "gear";
    public static final String EXTRA_BATT_V = "batt_v";
    public static final String EXTRA_TEMP_C = "temp_c";
    public static final String EXTRA_ODO_KM = "odo_km";
    public static final String EXTRA_TRIP_A_KM = "trip_a_km";
    public static final String EXTRA_TRIP_B_KM = "trip_b_km";
    public static final String EXTRA_DTE_KM = "dte_km";
    public static final String EXTRA_IS_CONNECTED = "is_connected";
    public static final String ACTION_RIDE_ARRIVED = "com.apache.navbridge.RIDE_ARRIVED";
    public static final String EXTRA_SUMMARY_DIST_M = "summary_dist_m";
    public static final String EXTRA_SUMMARY_TIME_SEC = "summary_time_sec";
    public static final String EXTRA_SUMMARY_AVG_SPD = "summary_avg_spd";
    public static final String EXTRA_SUMMARY_TOP_SPD = "summary_top_spd";

    private static final long HEARTBEAT_INTERVAL_MS = 2000L;
    private static final long NAV_REFRESH_INTERVAL_MS = 1000L;
    private static final long SECONDARY_SYNC_DELAY_MS = 150L;
    private static final long RECONNECT_DELAY_MS = 3000L;
    private static final long WRITE_TIMEOUT_MS = 2000L;
    private static final long TELEMETRY_BROADCAST_MIN_MS = 250L;
    private static final int MAX_QUEUE_SIZE = 16;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Queue<byte[]> writeQueue = new ArrayDeque<>();
    private final TvsTelemetryDecoder.TelemetrySnapshot telemetry = new TvsTelemetryDecoder.TelemetrySnapshot();
    private boolean gattBusy = false;
    private boolean autoReconnect = false;

    private BluetoothGatt bluetoothGatt;
    private BluetoothGattCharacteristic writeChar;
    private BluetoothGattCharacteristic notifyChar;
    private PowerManager powerManager;
    private PowerManager.WakeLock wakeLock;
    private BatteryManager batteryManager;
    private NotificationManager notificationManager;
    private SharedPreferences prefs;
    private boolean isConnected = false;
    private String lastStateText = "Disconnected";
    private String lastHex = "-";
    private String lastNavInstruction = "No active route";
    private int lastNavDistM = -1;
    private int lastNavTotalM = 0;
    private int routeStartMeters = 0;
    private String lastNavEtaText = "";
    private int lastNavOpcode = -1;
    private byte[] lastNavMetricsFrame;
    private byte[] lastNavTextFrame;

    private boolean routeActive = false;
    private long routeStartTimeMs = 0L;
    private double routeStartOdoKm = 0.0;
    private int lastSavedOdoKm = -1;
    private long speedSamplesSum = 0L;
    private int speedSamplesCount = 0;
    private int topSpeedKmh = 0;

    private boolean arrivalShowing = false;
    private int lastArrivalDistM = 0;
    private long lastArrivalTimeSec = 0L;
    private int lastArrivalAvgSpd = 0;
    private int lastArrivalTopSpd = 0;

    private String lastNotifiedStateText = "";
    private long lastTelemetryBroadcastMs = 0L;

    private final Runnable reconnectRunnable = this::connectToBike;

    private final Runnable writeTimeoutRunnable = () -> {
        if (gattBusy) {
            Log.w(TAG, "BLE write timed out; resetting gattBusy");
            gattBusy = false;
            drainNextWrite();
        }
    };

    private final Runnable speedSamplerRunnable = new Runnable() {
        @Override
        public void run() {
            if (routeActive) {
                int spd = Math.max(0, telemetry.speedKmh);
                speedSamplesSum += spd;
                speedSamplesCount++;
                if (spd > topSpeedKmh) {
                    topSpeedKmh = spd;
                }
                handler.postDelayed(this, 1000L);
            }
        }
    };

    private final Runnable navRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (routeActive && isConnected && writeChar != null
                    && lastNavMetricsFrame != null && lastNavTextFrame != null) {
                if (writeQueue.size() <= 4) {
                    enqueueWrite(lastNavMetricsFrame);
                    enqueueWrite(lastNavTextFrame);
                }
                handler.postDelayed(this, NAV_REFRESH_INTERVAL_MS);
            }
        }
    };

    private final Runnable secondarySyncRunnable = () -> {
        if (isConnected && writeChar != null) {
            enqueueWrite(TvsPacketEncoder.encodeSecondarySync());
        }
    };

    private final Runnable telemetryBroadcastRunnable = () ->
            updateStatus(isConnected, lastStateText, lastHex);

    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (isConnected && writeChar != null) {
                acquireWakeLock();
                enqueueWrite(TvsPacketEncoder.encodeCurrentClockHeartbeat(4, getPhoneBatteryBars()));
                handler.removeCallbacks(secondarySyncRunnable);
                handler.postDelayed(secondarySyncRunnable, SECONDARY_SYNC_DELAY_MS);
                handler.postDelayed(this, HEARTBEAT_INTERVAL_MS);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        serviceRunning = true;
        powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        batteryManager = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        prefs = getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, buildForegroundNotification(lastStateText));

        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            switch (action) {
                case ACTION_CONNECT:
                    autoReconnect = true;
                    handler.removeCallbacks(reconnectRunnable);
                    connectToBike();
                    break;
                case ACTION_DISCONNECT:
                    autoReconnect = false;
                    handler.removeCallbacks(reconnectRunnable);
                    disconnectFromBike();
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    stopSelf();
                    break;
                case ACTION_SEND_NAV:
                    String instruction = intent.getStringExtra(EXTRA_INSTRUCTION);
                    int dist = intent.getIntExtra(EXTRA_DISTANCE_METERS, 0);
                    int etaMin = intent.getIntExtra(EXTRA_ETA_MINUTES, 0);
                    int total = intent.getIntExtra(EXTRA_TOTAL_METERS, dist);
                    int opcode = intent.getIntExtra(EXTRA_ARROW_OPCODE, 0x03);
                    int navState = intent.getIntExtra(EXTRA_NAV_STATE, 0x01);
                    boolean rawDist = intent.getBooleanExtra(EXTRA_RAW_DISTANCE, false);
                    String etaText = intent.getStringExtra(EXTRA_ETA_TEXT);
                    sendNavigationFrames(instruction, dist, etaMin, total, opcode, navState, rawDist, etaText);
                    break;
                case ACTION_CLEAR_NAV:
                    sendClearNavFrame();
                    break;
                case ACTION_QUERY_STATE:
                    updateStatus(isConnected, lastStateText, lastHex);
                    if (arrivalShowing) {
                        broadcastArrivalSummary();
                    }
                    break;
                case ACTION_DISMISS_ARRIVAL:
                    arrivalShowing = false;
                    break;
                case ACTION_SEND_CALL_ALERT:
                    String caller = intent.getStringExtra(EXTRA_ALERT_TEXT);
                    sendAlertFrame(TvsPacketEncoder.encodeCallerAlert(caller));
                    break;
                case ACTION_CLEAR_CALL_ALERT:
                    sendAlertFrame(TvsPacketEncoder.encodeCallerAlert(""));
                    break;
                case ACTION_SEND_SMS_ALERT:
                    String smsText = intent.getStringExtra(EXTRA_ALERT_TEXT);
                    sendAlertFrame(TvsPacketEncoder.encodeSmsAlert(smsText));
                    break;
            }
        }
        return START_STICKY;
    }

    @SuppressLint("MissingPermission")
    private void connectToBike() {
        if (bluetoothGatt != null) {
            bluetoothGatt.close();
            bluetoothGatt = null;
        }
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
        if (adapter == null || !adapter.isEnabled()) {
            updateStatus(false, "Bluetooth disabled", lastHex);
            scheduleReconnect();
            return;
        }

        String targetMac = getTargetMac(this);
        BluetoothDevice device = adapter.getRemoteDevice(targetMac);
        updateStatus(false, "Connecting to " + targetMac + "...", lastHex);
        bluetoothGatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        if (bluetoothGatt == null) {
            scheduleReconnect();
        }
    }

    @SuppressLint("MissingPermission")
    private void disconnectFromBike() {
        if (isConnected) {
            saveParkedSpot();
        }
        handler.removeCallbacks(heartbeatRunnable);
        handler.removeCallbacks(secondarySyncRunnable);
        handler.removeCallbacks(navRefreshRunnable);
        handler.removeCallbacks(speedSamplerRunnable);
        handler.removeCallbacks(writeTimeoutRunnable);
        handler.removeCallbacks(telemetryBroadcastRunnable);
        releaseWakeLock();
        writeQueue.clear();
        gattBusy = false;
        isConnected = false;
        writeChar = null;
        notifyChar = null;
        if (bluetoothGatt != null) {
            bluetoothGatt.disconnect();
            bluetoothGatt.close();
            bluetoothGatt = null;
        }
        updateStatus(false, "Disconnected", lastHex);
    }

    private void sendNavigationFrames(
            String instruction,
            int distanceMeters,
            int etaMinutes,
            int totalMeters,
            int arrowOpcode,
            int navState,
            boolean rawDistance,
            String etaText
    ) {
        if (!routeActive) {
            arrivalShowing = false;
            routeActive = true;
            routeStartMeters = Math.max(totalMeters, distanceMeters);
            routeStartOdoKm = telemetry.odoKm;
            routeStartTimeMs = System.currentTimeMillis();
            speedSamplesSum = 0L;
            speedSamplesCount = 0;
            topSpeedKmh = 0;
            handler.removeCallbacks(speedSamplerRunnable);
            handler.post(speedSamplerRunnable);
        } else if (routeStartMeters <= 0 && totalMeters > 0) {
            routeStartMeters = totalMeters;
        }

        lastNavInstruction = (instruction != null && !instruction.isEmpty()) ? instruction : "Navigating";
        lastNavDistM = distanceMeters;
        lastNavTotalM = totalMeters;
        lastNavEtaText = etaText != null ? etaText : "";
        lastNavOpcode = arrowOpcode;
        int clusterDist = rawDistance
                ? Math.max(0, distanceMeters)
                : TvsPacketEncoder.clusterSafeDistance(distanceMeters);
        String clusterText = TvsPacketEncoder.formatClusterNavText(instruction, distanceMeters);
        byte[] metrics = TvsPacketEncoder.encodeNavMetrics(clusterDist, etaMinutes, totalMeters, arrowOpcode, navState);
        byte[] text = TvsPacketEncoder.encodeNavText(clusterText);
        lastNavMetricsFrame = metrics;
        lastNavTextFrame = text;
        lastHex = TvsPacketEncoder.bytesToHex(metrics) + "\n" + TvsPacketEncoder.bytesToHex(text);
        if (isConnected && writeChar != null) {
            enqueueWrite(metrics);
            enqueueWrite(text);
        }
        handler.removeCallbacks(navRefreshRunnable);
        handler.postDelayed(navRefreshRunnable, NAV_REFRESH_INTERVAL_MS);
        updateStatus(isConnected, lastStateText, lastHex);
    }

    private void sendClearNavFrame() {
        boolean wasActive = routeActive;
        int summaryDist = Math.max(0, routeStartMeters);
        if (wasActive && routeStartOdoKm > 0.0 && telemetry.odoKm > routeStartOdoKm) {
            summaryDist = (int) Math.round((telemetry.odoKm - routeStartOdoKm) * 1000.0);
        }
        long summaryTimeSec = wasActive ? Math.max(1L, (System.currentTimeMillis() - routeStartTimeMs) / 1000L) : 0L;
        int summaryAvg = (speedSamplesCount > 0) ? Math.round(speedSamplesSum / (float) speedSamplesCount) : 0;
        int summaryTop = topSpeedKmh;

        routeActive = false;
        handler.removeCallbacks(speedSamplerRunnable);
        handler.removeCallbacks(navRefreshRunnable);
        lastNavMetricsFrame = null;
        lastNavTextFrame = null;
        routeStartMeters = 0;
        lastNavInstruction = "No active route";
        lastNavDistM = -1;
        lastNavTotalM = 0;
        lastNavEtaText = "";
        lastNavOpcode = -1;

        byte[] clear = TvsPacketEncoder.encodeClearNav();
        lastHex = TvsPacketEncoder.bytesToHex(clear);
        if (isConnected && writeChar != null) {
            enqueueWrite(clear);
        }
        updateStatus(isConnected, lastStateText, lastHex);

        if (wasActive) {
            arrivalShowing = true;
            lastArrivalDistM = summaryDist;
            lastArrivalTimeSec = summaryTimeSec;
            lastArrivalAvgSpd = summaryAvg;
            lastArrivalTopSpd = summaryTop;
            broadcastArrivalSummary();
        }
    }

    private void sendAlertFrame(byte[] frame) {
        lastHex = TvsPacketEncoder.bytesToHex(frame);
        if (isConnected && writeChar != null) {
            enqueueWrite(frame);
        }
        updateStatus(isConnected, lastStateText, lastHex);
    }

    private void broadcastArrivalSummary() {
        Intent arrived = new Intent(ACTION_RIDE_ARRIVED);
        arrived.setPackage(getPackageName());
        arrived.putExtra(EXTRA_SUMMARY_DIST_M, lastArrivalDistM);
        arrived.putExtra(EXTRA_SUMMARY_TIME_SEC, lastArrivalTimeSec);
        arrived.putExtra(EXTRA_SUMMARY_AVG_SPD, lastArrivalAvgSpd);
        arrived.putExtra(EXTRA_SUMMARY_TOP_SPD, lastArrivalTopSpd);
        sendBroadcast(arrived);
    }

    private void enqueueWrite(byte[] payload) {
        if (writeQueue.size() >= MAX_QUEUE_SIZE) {
            writeQueue.poll();
        }
        writeQueue.add(payload);
        if (!gattBusy) {
            drainNextWrite();
        }
    }

    @SuppressLint("MissingPermission")
    private void drainNextWrite() {
        handler.removeCallbacks(writeTimeoutRunnable);
        if (bluetoothGatt == null || writeChar == null) {
            writeQueue.clear();
            gattBusy = false;
            return;
        }
        byte[] next = writeQueue.poll();
        if (next == null) {
            gattBusy = false;
            return;
        }
        gattBusy = true;
        handler.postDelayed(writeTimeoutRunnable, WRITE_TIMEOUT_MS);
        boolean ok;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            int res = bluetoothGatt.writeCharacteristic(
                    writeChar,
                    next,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            );
            ok = (res == android.bluetooth.BluetoothStatusCodes.SUCCESS);
        } else {
            writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            writeChar.setValue(next);
            ok = bluetoothGatt.writeCharacteristic(writeChar);
        }
        if (!ok) {
            Log.w(TAG, "writeCharacteristic failed immediately");
            handler.removeCallbacks(writeTimeoutRunnable);
            gattBusy = false;
            drainNextWrite();
        }
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            if (gatt != bluetoothGatt) {
                return;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                Log.i(TAG, "Connected to GATT server, discovering services...");
                updateStatus(false, "Discovering services...", lastHex);
                gatt.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                Log.i(TAG, "Disconnected from GATT server (status=" + status + ")");
                handler.post(() -> {
                    if (gatt != bluetoothGatt) {
                        return;
                    }
                    if (isConnected) {
                        saveParkedSpot();
                    }
                    handler.removeCallbacks(heartbeatRunnable);
                    handler.removeCallbacks(secondarySyncRunnable);
                    handler.removeCallbacks(navRefreshRunnable);
                    handler.removeCallbacks(writeTimeoutRunnable);
                    handler.removeCallbacks(telemetryBroadcastRunnable);
                    releaseWakeLock();
                    writeQueue.clear();
                    gattBusy = false;
                    isConnected = false;
                    writeChar = null;
                    notifyChar = null;
                    if (bluetoothGatt != null) {
                        bluetoothGatt.close();
                        bluetoothGatt = null;
                    }
                    updateStatus(false, "Disconnected (status " + status + ")", lastHex);
                    scheduleReconnect();
                });
            }
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (gatt != bluetoothGatt) {
                return;
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                updateStatus(false, "Service discovery failed: " + status, lastHex);
                return;
            }
            BluetoothGattService tvsService = gatt.getService(TVS_SERVICE_UUID);
            if (tvsService == null) {
                updateStatus(false, "TVS service not found", lastHex);
                return;
            }
            for (BluetoothGattCharacteristic c : tvsService.getCharacteristics()) {
                int shortUuid = (int) ((c.getUuid().getMostSignificantBits() >> 32) & 0xFFFF);
                if (shortUuid == 0x5352) {
                    writeChar = c;
                } else if (shortUuid == 0x5354) {
                    notifyChar = c;
                }
            }
            if (writeChar == null) {
                updateStatus(false, "Characteristic 0x5352 not found", lastHex);
                return;
            }

            if (notifyChar != null) {
                gatt.setCharacteristicNotification(notifyChar, true);
                BluetoothGattDescriptor cccd = notifyChar.getDescriptor(CCCD_UUID);
                if (cccd != null) {
                    gattBusy = true;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    } else {
                        cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                        gatt.writeDescriptor(cccd);
                    }
                    return;
                }
            }
            onReadyForTraffic();
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
            if (gatt != bluetoothGatt) {
                return;
            }
            handler.post(() -> {
                gattBusy = false;
                onReadyForTraffic();
            });
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            if (gatt != bluetoothGatt) {
                return;
            }
            handler.post(BleNavigationService.this::drainNextWrite);
        }

        @SuppressWarnings("deprecation")
        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            if (gatt != bluetoothGatt) {
                return;
            }
            byte[] val = characteristic.getValue();
            handleTelemetryFrame(val);
        }

        @Override
        public void onCharacteristicChanged(
                BluetoothGatt gatt,
                BluetoothGattCharacteristic characteristic,
                byte[] value
        ) {
            if (gatt != bluetoothGatt) {
                return;
            }
            handleTelemetryFrame(value);
        }
    };

    private void handleTelemetryFrame(byte[] raw) {
        if (TvsTelemetryDecoder.decodeInto(raw, telemetry)) {
            if (telemetry.odoKm > 0.0) {
                int roundedOdo = (int) Math.round(telemetry.odoKm);
                if (roundedOdo != lastSavedOdoKm) {
                    lastSavedOdoKm = roundedOdo;
                    if (prefs != null) {
                        prefs.edit().putInt("odo_km", roundedOdo).apply();
                    }
                }
            }
            if (uiActive) {
                long now = System.currentTimeMillis();
                if ((now - lastTelemetryBroadcastMs) >= TELEMETRY_BROADCAST_MIN_MS) {
                    lastTelemetryBroadcastMs = now;
                    handler.post(telemetryBroadcastRunnable);
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void saveParkedSpot() {
        if (prefs == null) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit();
        editor.putLong("parked_time_ms", System.currentTimeMillis());
        double odo = telemetry.odoKm > 0.0 ? telemetry.odoKm : prefs.getInt("odo_km", 0);
        editor.putFloat("parked_odo_km", (float) odo);
        editor.putInt("parked_fuel_bars", telemetry.fuelBars);

        boolean hasFine = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (hasFine || hasCoarse) {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            if (lm != null) {
                for (String provider : new String[]{
                        LocationManager.GPS_PROVIDER,
                        LocationManager.NETWORK_PROVIDER,
                        LocationManager.PASSIVE_PROVIDER
                }) {
                    try {
                        Location loc = lm.getLastKnownLocation(provider);
                        if (loc != null && (best == null || loc.getTime() > best.getTime())) {
                            best = loc;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            if (best != null) {
                editor.putString("parked_lat", String.format(java.util.Locale.US, "%.6f", best.getLatitude()));
                editor.putString("parked_lng", String.format(java.util.Locale.US, "%.6f", best.getLongitude()));
            } else {
                editor.remove("parked_lat");
                editor.remove("parked_lng");
            }
        }
        editor.apply();
    }

    private void scheduleReconnect() {
        if (autoReconnect) {
            handler.removeCallbacks(reconnectRunnable);
            handler.postDelayed(reconnectRunnable, RECONNECT_DELAY_MS);
        }
    }

    private void onReadyForTraffic() {
        isConnected = true;
        acquireWakeLock();
        updateStatus(true, "Connected to TVS2305250458", lastHex);
        handler.removeCallbacks(heartbeatRunnable);
        handler.post(heartbeatRunnable);
        if (!routeActive) {
            enqueueWrite(TvsPacketEncoder.encodeClearNav());
        } else if (lastNavMetricsFrame != null && lastNavTextFrame != null) {
            handler.removeCallbacks(navRefreshRunnable);
            handler.post(navRefreshRunnable);
        }
    }

    private int getPhoneBatteryBars() {
        if (batteryManager == null) {
            return 4;
        }
        int pct = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if (pct <= 0) {
            return 0;
        }
        return Math.min(4, (pct + 24) / 25);
    }

    @SuppressLint("WakelockTimeout")
    private void acquireWakeLock() {
        if (wakeLock == null && powerManager != null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ApacheNavBridge:BleRide");
            wakeLock.setReferenceCounted(false);
        }
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire(30 * 60 * 1000L);
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
    }

    private void updateStatus(boolean connected, String stateText, String hex) {
        isConnected = connected;
        lastStateText = stateText;
        lastHex = hex;

        if (!stateText.equals(lastNotifiedStateText)) {
            lastNotifiedStateText = stateText;
            if (notificationManager != null) {
                notificationManager.notify(NOTIFICATION_ID, buildForegroundNotification(stateText));
            }
        }

        if (!uiActive) {
            return;
        }

        Intent bc = new Intent(ACTION_STATUS_UPDATE);
        bc.setPackage(getPackageName());
        bc.putExtra(EXTRA_IS_CONNECTED, connected);
        bc.putExtra(EXTRA_STATE_TEXT, stateText);
        bc.putExtra(EXTRA_LAST_HEX, hex);
        bc.putExtra(EXTRA_TELEMETRY_TEXT, telemetry.formatSummary());
        bc.putExtra(EXTRA_NAV_INSTRUCTION, lastNavInstruction);
        bc.putExtra(EXTRA_NAV_DIST_M, lastNavDistM);
        bc.putExtra(EXTRA_NAV_TOTAL_M, lastNavTotalM);
        bc.putExtra(EXTRA_ROUTE_START_M, routeStartMeters);
        bc.putExtra(EXTRA_NAV_ETA_TEXT, lastNavEtaText);
        bc.putExtra(EXTRA_NAV_OPCODE, lastNavOpcode);
        bc.putExtra(EXTRA_SPEED, telemetry.speedKmh);
        bc.putExtra(EXTRA_RPM, telemetry.rpm);
        bc.putExtra(EXTRA_FUEL_BARS, telemetry.fuelBars);
        bc.putExtra(EXTRA_GEAR, telemetry.gear);
        bc.putExtra(EXTRA_BATT_V, telemetry.batteryVolts);
        bc.putExtra(EXTRA_TEMP_C, telemetry.engineTempC);
        bc.putExtra(EXTRA_ODO_KM, telemetry.odoKm);
        bc.putExtra(EXTRA_TRIP_A_KM, telemetry.tripAKm);
        bc.putExtra(EXTRA_TRIP_B_KM, telemetry.tripBKm);
        bc.putExtra(EXTRA_DTE_KM, telemetry.dteKm);
        sendBroadcast(bc);
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Apache BLE Navigation Bridge",
                NotificationManager.IMPORTANCE_LOW
        );
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildForegroundNotification(String status) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
        );
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Apache Nav Bridge")
                .setContentText(status)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        serviceRunning = false;
        disconnectFromBike();
        super.onDestroy();
    }
}
