package com.apache.navbridge;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.apache.navbridge.ble.BleNavigationService;
import com.apache.navbridge.manual.FuelLogEntry;
import com.apache.navbridge.manual.FuelLogStore;
import com.apache.navbridge.protocol.ManeuverType;
import com.apache.navbridge.protocol.TvsPacketEncoder;
import com.apache.navbridge.protocol.TvsTelemetryDecoder;
import com.apache.navbridge.ui.RouteProgressView;
import com.apache.navbridge.ui.ShiftLightView;
import com.apache.navbridge.ui.SpeedGaugeView;
import com.apache.navbridge.ui.ThemeManager;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Ride-focused control panel for Apache Nav Bridge.
 */
public class MainActivity extends AppCompatActivity {

    private static final long ARRIVAL_AUTO_DISMISS_MS = 60_000L;

    private TextView txtStatusPill;
    private TextView txtBleStatus;
    private ShiftLightView shiftLightView;
    private SpeedGaugeView speedGaugeView;
    private TextView txtGearBadge;
    private TextView txtEcoBadge;
    private TextView txtRpmValue;

    private LinearLayout navCard;
    private ImageView imgNavArrow;
    private TextView txtNavDistance;
    private TextView txtNavInstruction;
    private TextView txtNavOpcodeTag;
    private RouteProgressView routeProgressView;
    private TextView txtRouteDone;
    private TextView txtRouteEta;

    private LinearLayout arrivalCard;
    private TextView txtSummaryDist;
    private TextView txtSummaryTime;
    private TextView txtSummaryAvg;
    private TextView txtSummaryTop;

    private View[] fuelSegments;
    private TextView txtTileBatt;
    private TextView txtTileTemp;
    private TextView txtOdoReadout;
    private TextView txtTripReadout;
    private TextView txtServiceAlertBadge;
    private TextView txtParkedTitle;
    private TextView txtParkedDetails;
    private TextView btnFindBike;
    private TextView txtLastHex;
    private TextView txtOpcodeValue;
    private TextView btnToggleDebug;
    private LinearLayout debugContainer;
    private Button btnConnectToggle;
    private Button btnNotifSettings;
    private ImageButton btnThemeToggle;
    private ImageButton btnSettings;

    private boolean isConnected = false;
    private double sessionStartOdoKm = 0.0;
    private int sessionStartDteKm = 0;
    private int currentTestOpcode = ManeuverType.RIGHT.getOpcode();
    private int currentTestNavState = 0x01;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable dismissArrivalRunnable = this::hideArrivalCard;

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                boolean allGranted = true;
                for (Boolean granted : result.values()) {
                    if (!Boolean.TRUE.equals(granted)) {
                        allGranted = false;
                        break;
                    }
                }
                if (allGranted) {
                    startBleConnect();
                } else {
                    Toast.makeText(this, "BLE permissions are required to connect to the bike", Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<String> locationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (Boolean.TRUE.equals(granted)) {
                    pinCurrentSpotNow();
                } else {
                    Toast.makeText(this, "Location permission needed to pin bike GPS", Toast.LENGTH_SHORT).show();
                }
            });

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (BleNavigationService.ACTION_RIDE_ARRIVED.equals(action)) {
                int distM = intent.getIntExtra(BleNavigationService.EXTRA_SUMMARY_DIST_M, 0);
                long timeSec = intent.getLongExtra(BleNavigationService.EXTRA_SUMMARY_TIME_SEC, 0L);
                int avgSpd = intent.getIntExtra(BleNavigationService.EXTRA_SUMMARY_AVG_SPD, 0);
                int topSpd = intent.getIntExtra(BleNavigationService.EXTRA_SUMMARY_TOP_SPD, 0);
                showArrivalCard(distM, timeSec, avgSpd, topSpd);
                return;
            }
            if (!BleNavigationService.ACTION_STATUS_UPDATE.equals(action)) {
                return;
            }

            isConnected = intent.getBooleanExtra(BleNavigationService.EXTRA_IS_CONNECTED, false);
            String state = intent.getStringExtra(BleNavigationService.EXTRA_STATE_TEXT);
            String hex = intent.getStringExtra(BleNavigationService.EXTRA_LAST_HEX);

            txtBleStatus.setText(state != null ? state : "Unknown");
            txtStatusPill.setText(isConnected ? "CONNECTED" : "OFFLINE");
            txtStatusPill.setTextColor(ContextCompat.getColor(
                    MainActivity.this,
                    isConnected ? R.color.accent_green : R.color.text_muted
            ));
            btnConnectToggle.setText(isConnected ? "Disconnect" : "Connect Bike");
            btnConnectToggle.setBackgroundColor(ContextCompat.getColor(
                    MainActivity.this,
                    isConnected ? R.color.pill_bg : R.color.accent_red
            ));
            if (!isConnected) {
                updateParkedCard();
            }

            // Hero nav card & route progress
            String navInstr = intent.getStringExtra(BleNavigationService.EXTRA_NAV_INSTRUCTION);
            int navDist = intent.getIntExtra(BleNavigationService.EXTRA_NAV_DIST_M, -1);
            int navTotal = intent.getIntExtra(BleNavigationService.EXTRA_NAV_TOTAL_M, 0);
            int routeStart = intent.getIntExtra(BleNavigationService.EXTRA_ROUTE_START_M, 0);
            String etaText = intent.getStringExtra(BleNavigationService.EXTRA_NAV_ETA_TEXT);
            int navOp = intent.getIntExtra(BleNavigationService.EXTRA_NAV_OPCODE, -1);

            if (navDist >= 0) {
                hideArrivalCard();
                int displayDist = TvsPacketEncoder.stepDisplayDistance(navDist);
                txtNavDistance.setText(displayDist >= 1000
                        ? String.format(Locale.US, "%.1f km", displayDist / 1000.0)
                        : (displayDist + " m"));
                txtNavInstruction.setText(navInstr != null ? navInstr : "Navigating");
                imgNavArrow.setImageResource(arrowDrawableForOpcode(navOp));
                txtNavOpcodeTag.setText(String.format("0x%02X", navOp));

                float progress = 0f;
                double doneKm = 0.0;
                if (routeStart > 0) {
                    int remaining = Math.max(0, Math.min(routeStart, navTotal));
                    progress = 1f - (remaining / (float) routeStart);
                    doneKm = (routeStart - remaining) / 1000.0;
                }
                routeProgressView.setProgress(progress);
                txtRouteDone.setText(String.format(Locale.US, "%.1f km done", doneKm));
                txtRouteEta.setText(etaText != null && !etaText.isEmpty() ? ("ETA " + etaText) : "ETA --");
            } else {
                txtNavDistance.setText("Idle");
                txtNavInstruction.setText("Start Google Maps to mirror turns");
                imgNavArrow.setImageResource(R.drawable.ic_turn_straight);
                txtNavOpcodeTag.setText("--");
                routeProgressView.setProgress(0f);
                txtRouteDone.setText("0.0 km done");
                txtRouteEta.setText("ETA --");
            }

            // Speed gauge, shift light, gear, RPM, fuel, batt, temp
            if (isConnected) {
                int gear = intent.getIntExtra(BleNavigationService.EXTRA_GEAR, 0);
                int speed = intent.getIntExtra(BleNavigationService.EXTRA_SPEED, 0);
                int rpm = intent.getIntExtra(BleNavigationService.EXTRA_RPM, 0);
                int fuelBars = intent.getIntExtra(BleNavigationService.EXTRA_FUEL_BARS, 0);
                double batt = intent.getDoubleExtra(BleNavigationService.EXTRA_BATT_V, 0.0);
                int temp = intent.getIntExtra(BleNavigationService.EXTRA_TEMP_C, 0);
                double odoKm = intent.getDoubleExtra(BleNavigationService.EXTRA_ODO_KM, 0.0);
                double tripA = intent.getDoubleExtra(BleNavigationService.EXTRA_TRIP_A_KM, 0.0);
                double tripB = intent.getDoubleExtra(BleNavigationService.EXTRA_TRIP_B_KM, 0.0);
                int dteKm = intent.getIntExtra(BleNavigationService.EXTRA_DTE_KM, 0);

                if (sessionStartOdoKm <= 0.0 && odoKm > 0.0) {
                    sessionStartOdoKm = odoKm;
                }
                if (sessionStartDteKm <= 0 && dteKm > 0) {
                    sessionStartDteKm = dteKm;
                }

                speedGaugeView.setSpeed(speed);
                shiftLightView.setRpm(rpm);
                txtGearBadge.setText(gear == 0 ? "N" : String.valueOf(gear));
                updateEcoBadge(rpm, gear, speed);
                txtRpmValue.setText(String.format(Locale.US, "%.1fk", rpm / 1000.0));
                updateFuelBars(fuelBars, true);
                txtTileBatt.setText(batt > 0 ? String.format(Locale.US, "%.1fV", batt) : "--");
                txtTileBatt.setTextColor(ContextCompat.getColor(
                        MainActivity.this,
                        (batt > 0 && batt < 12.4) ? R.color.accent_amber : R.color.text_primary
                ));
                txtTileTemp.setText(temp != 0 ? (temp + "°C") : "--");
                if (odoKm > 0) {
                    txtOdoReadout.setText(String.format(Locale.US, "ODO: %.1f km", odoKm));
                }
                StringBuilder tripSb = new StringBuilder();
                tripSb.append(String.format(Locale.US, "A: %.1f · B: %.1f", tripA, tripB));
                if (dteKm > 0) {
                    tripSb.append(" · DTE: ").append(dteKm).append(" km");
                    if (sessionStartOdoKm > 0.0 && (odoKm - sessionStartOdoKm) >= 0.5 && sessionStartDteKm > 0) {
                        int trend = (int) Math.round((dteKm - sessionStartDteKm) + (odoKm - sessionStartOdoKm));
                        if (trend != 0) {
                            tripSb.append(trend > 0 ? (" (+" + trend + ")") : (" (" + trend + ")"));
                        }
                    }
                }
                txtTripReadout.setText(tripSb.toString());
                updateServiceAlertBadge();
            } else {
                sessionStartOdoKm = 0.0;
                sessionStartDteKm = 0;
                speedGaugeView.setSpeed(0);
                shiftLightView.setRpm(0);
                txtGearBadge.setText("N");
                updateEcoBadge(0, 0, 0);
                txtRpmValue.setText("0.0k");
                updateFuelBars(0, false);
                txtTileBatt.setText("--");
                txtTileBatt.setTextColor(ContextCompat.getColor(MainActivity.this, R.color.text_primary));
                txtTileTemp.setText("--");
                updateDisconnectedMileageLabel();
            }

            if (hex != null) {
                txtLastHex.setText("Last TX:\n" + hex);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        txtStatusPill = findViewById(R.id.txtStatusPill);
        txtBleStatus = findViewById(R.id.txtBleStatus);
        shiftLightView = findViewById(R.id.shiftLightView);
        speedGaugeView = findViewById(R.id.speedGaugeView);
        txtGearBadge = findViewById(R.id.txtGearBadge);
        txtEcoBadge = findViewById(R.id.txtEcoBadge);
        txtRpmValue = findViewById(R.id.txtRpmValue);

        navCard = findViewById(R.id.navCard);
        imgNavArrow = findViewById(R.id.imgNavArrow);
        txtNavDistance = findViewById(R.id.txtNavDistance);
        txtNavInstruction = findViewById(R.id.txtNavInstruction);
        txtNavOpcodeTag = findViewById(R.id.txtNavOpcodeTag);
        routeProgressView = findViewById(R.id.routeProgressView);
        txtRouteDone = findViewById(R.id.txtRouteDone);
        txtRouteEta = findViewById(R.id.txtRouteEta);

        arrivalCard = findViewById(R.id.arrivalCard);
        txtSummaryDist = findViewById(R.id.txtSummaryDist);
        txtSummaryTime = findViewById(R.id.txtSummaryTime);
        txtSummaryAvg = findViewById(R.id.txtSummaryAvg);
        txtSummaryTop = findViewById(R.id.txtSummaryTop);

        fuelSegments = new View[]{
                findViewById(R.id.fuelSeg1),
                findViewById(R.id.fuelSeg2),
                findViewById(R.id.fuelSeg3),
                findViewById(R.id.fuelSeg4)
        };
        txtTileBatt = findViewById(R.id.txtTileBatt);
        txtTileTemp = findViewById(R.id.txtTileTemp);
        txtOdoReadout = findViewById(R.id.txtOdoReadout);
        txtTripReadout = findViewById(R.id.txtTripReadout);
        txtServiceAlertBadge = findViewById(R.id.txtServiceAlertBadge);
        findViewById(R.id.odoStripCard).setOnClickListener(v ->
                startActivity(new Intent(this, MaintenanceActivity.class)));
        txtParkedTitle = findViewById(R.id.txtParkedTitle);
        txtParkedDetails = findViewById(R.id.txtParkedDetails);
        btnFindBike = findViewById(R.id.btnFindBike);
        btnFindBike.setOnClickListener(v -> handleFindBikeTap());
        txtLastHex = findViewById(R.id.txtLastHex);
        txtOpcodeValue = findViewById(R.id.txtOpcodeValue);
        btnToggleDebug = findViewById(R.id.btnToggleDebug);
        debugContainer = findViewById(R.id.debugContainer);
        btnConnectToggle = findViewById(R.id.btnConnectToggle);
        btnNotifSettings = findViewById(R.id.btnNotifSettings);
        btnThemeToggle = findViewById(R.id.btnThemeToggle);
        btnSettings = findViewById(R.id.btnSettings);

        btnThemeToggle.setOnClickListener(v -> {
            if (isNightModeActive()) {
                ThemeManager.setMode(this, AppCompatDelegate.MODE_NIGHT_NO);
            } else {
                ThemeManager.setMode(this, AppCompatDelegate.MODE_NIGHT_YES);
            }
        });
        findViewById(R.id.btnMaintenance).setOnClickListener(v ->
                startActivity(new Intent(this, MaintenanceActivity.class)));
        btnSettings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));

        Button btnTestRight = findViewById(R.id.btnTestRight);
        Button btnClearNav = findViewById(R.id.btnClearNav);
        Button btnOpcodeMinus = findViewById(R.id.btnOpcodeMinus);
        Button btnOpcodePlus = findViewById(R.id.btnOpcodePlus);
        Button btnSendOpcode = findViewById(R.id.btnSendOpcode);

        findViewById(R.id.rootScroll).setOnClickListener(v -> hideArrivalCard());
        arrivalCard.setOnClickListener(v -> hideArrivalCard());

        btnConnectToggle.setOnClickListener(v -> {
            if (isConnected) {
                Intent intent = new Intent(this, BleNavigationService.class);
                intent.setAction(BleNavigationService.ACTION_DISCONNECT);
                startService(intent);
            } else {
                ensurePermissionsAndConnect();
            }
        });

        btnNotifSettings.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));

        btnToggleDebug.setOnClickListener(v -> {
            boolean visible = debugContainer.getVisibility() == View.VISIBLE;
            debugContainer.setVisibility(visible ? View.GONE : View.VISIBLE);
            btnToggleDebug.setText(visible
                    ? "Hardware Test & Opcode Stepper   ▼"
                    : "Hardware Test & Opcode Stepper   ▲");
        });

        btnTestRight.setOnClickListener(v -> sendTestNav("Turn right", 200, 234, ManeuverType.RIGHT.getOpcode()));
        btnClearNav.setOnClickListener(v -> {
            Intent intent = new Intent(this, BleNavigationService.class);
            intent.setAction(BleNavigationService.ACTION_CLEAR_NAV);
            startService(intent);
        });

        btnOpcodeMinus.setOnClickListener(v -> {
            currentTestOpcode = (currentTestOpcode - 1 + 0x48) % 0x48;
            updateOpcodeLabel();
        });
        btnOpcodePlus.setOnClickListener(v -> {
            currentTestOpcode = (currentTestOpcode + 1) % 0x48;
            updateOpcodeLabel();
        });
        btnSendOpcode.setOnClickListener(v ->
                sendTestNav("Test op 0x" + String.format("%02X", currentTestOpcode), 150, 200, currentTestOpcode));

        findViewById(R.id.btnDist50).setOnClickListener(v -> sendTestNav("Turn right", 50, 50, currentTestOpcode, true));
        findViewById(R.id.btnDist100).setOnClickListener(v -> sendTestNav("Turn right", 100, 100, currentTestOpcode, true));
        findViewById(R.id.btnDist150).setOnClickListener(v -> sendTestNav("Turn right", 150, 150, currentTestOpcode, true));
        findViewById(R.id.btnDist200).setOnClickListener(v -> sendTestNav("Turn right", 200, 200, currentTestOpcode, true));
        findViewById(R.id.btnDist9).setOnClickListener(v -> sendTestNav("Turn right", 9, 9, currentTestOpcode, true));
        findViewById(R.id.btnDist12).setOnClickListener(v -> sendTestNav("Turn right", 12, 12, currentTestOpcode, true));
        findViewById(R.id.btnDist33).setOnClickListener(v -> sendTestNav("Turn right", 33, 33, currentTestOpcode, true));
        findViewById(R.id.btnDist65).setOnClickListener(v -> sendTestNav("Turn right", 65, 65, currentTestOpcode, true));
        Button btnNavState = findViewById(R.id.btnNavStateCycle);
        btnNavState.setOnClickListener(v -> {
            if (currentTestNavState == 0x01) {
                currentTestNavState = 0x03;
            } else if (currentTestNavState == 0x03) {
                currentTestNavState = 0x04;
            } else {
                currentTestNavState = 0x01;
            }
            btnNavState.setText(String.format("St:%02X", currentTestNavState));
        });

        updateOpcodeLabel();
    }

    @Override
    protected void onResume() {
        super.onResume();
        BleNavigationService.setUiActive(true);
        updateThemeToggleIcon();
        updateServiceAlertBadge();
        updateParkedCard();
        if (!isConnected) {
            updateDisconnectedMileageLabel();
        }
        boolean listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(this)
                .contains(getPackageName());
        btnNotifSettings.setText(listenerEnabled ? "Maps: Enabled" : "Enable Maps");
        btnNotifSettings.setTextColor(ContextCompat.getColor(
                this,
                listenerEnabled ? R.color.accent_green : R.color.accent_amber
        ));

        IntentFilter filter = new IntentFilter();
        filter.addAction(BleNavigationService.ACTION_STATUS_UPDATE);
        filter.addAction(BleNavigationService.ACTION_RIDE_ARRIVED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(statusReceiver, filter);
        }

        if (BleNavigationService.isRunning()) {
            Intent query = new Intent(this, BleNavigationService.class);
            query.setAction(BleNavigationService.ACTION_QUERY_STATE);
            startService(query);
        }
    }

    private boolean isNightModeActive() {
        int nightMask = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return nightMask == Configuration.UI_MODE_NIGHT_YES;
    }

    private void updateThemeToggleIcon() {
        btnThemeToggle.setImageResource(isNightModeActive() ? R.drawable.ic_sun : R.drawable.ic_moon);
    }

    private void updateServiceAlertBadge() {
        android.content.SharedPreferences prefs = getApplicationContext()
                .getSharedPreferences("apache_nav_prefs", Context.MODE_PRIVATE);
        int odo = prefs.getInt("odo_km", 0);
        if (odo > 0 && txtOdoReadout.getText().toString().contains("--")) {
            txtOdoReadout.setText("ODO: " + odo + " km");
        }
        int lastOil = prefs.getInt("last_done_oil_replace", 0);
        int lastChain = prefs.getInt("last_done_chain_lube", 0);
        if (odo <= 0) {
            txtServiceAlertBadge.setText("Set ODO");
            txtServiceAlertBadge.setTextColor(ContextCompat.getColor(this, R.color.text_muted));
            return;
        }
        int oilLeft = (lastOil + 6000) - odo;
        int chainLeft = (lastChain + 500) - odo;
        if (oilLeft <= 0) {
            txtServiceAlertBadge.setText("Service Due");
            txtServiceAlertBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_red));
        } else if (chainLeft <= 0) {
            txtServiceAlertBadge.setText("Chain Lube Due");
            txtServiceAlertBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_amber));
        } else if (oilLeft <= 200 || chainLeft <= 50) {
            txtServiceAlertBadge.setText("Service Soon");
            txtServiceAlertBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_amber));
        } else {
            txtServiceAlertBadge.setText("Service OK");
            txtServiceAlertBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_green));
        }
    }

    @Override
    protected void onPause() {
        BleNavigationService.setUiActive(false);
        unregisterReceiver(statusReceiver);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(dismissArrivalRunnable);
        super.onDestroy();
    }

    private void showArrivalCard(int distMeters, long timeSec, int avgSpeed, int topSpeed) {
        txtSummaryDist.setText(String.format(Locale.US, "%.1f km", distMeters / 1000.0));
        long mins = timeSec / 60;
        long secs = timeSec % 60;
        txtSummaryTime.setText(mins > 0 ? (mins + "m " + secs + "s") : (secs + "s"));
        txtSummaryAvg.setText(avgSpeed + " km/h");
        txtSummaryTop.setText(topSpeed + " km/h");

        navCard.setVisibility(View.GONE);
        arrivalCard.setVisibility(View.VISIBLE);
        uiHandler.removeCallbacks(dismissArrivalRunnable);
        uiHandler.postDelayed(dismissArrivalRunnable, ARRIVAL_AUTO_DISMISS_MS);
    }

    private void hideArrivalCard() {
        uiHandler.removeCallbacks(dismissArrivalRunnable);
        if (arrivalCard.getVisibility() == View.VISIBLE) {
            arrivalCard.setVisibility(View.GONE);
            navCard.setVisibility(View.VISIBLE);
            if (BleNavigationService.isRunning()) {
                Intent dismiss = new Intent(this, BleNavigationService.class);
                dismiss.setAction(BleNavigationService.ACTION_DISMISS_ARRIVAL);
                startService(dismiss);
            }
        }
    }

    private void updateFuelBars(int fuelBars, boolean connected) {
        int lit = Math.max(0, Math.min(4, fuelBars));
        int litColor = ContextCompat.getColor(
                this,
                (connected && lit <= 1) ? R.color.accent_amber : R.color.accent_green
        );
        int unlit = ContextCompat.getColor(this, R.color.border_subtle);
        for (int i = 0; i < fuelSegments.length; i++) {
            fuelSegments[i].setBackgroundColor(i < lit ? litColor : unlit);
        }
    }

    private void updateOpcodeLabel() {
        txtOpcodeValue.setText(String.format("0x%02X (%d)", currentTestOpcode, currentTestOpcode));
    }

    private int arrowDrawableForOpcode(int opcode) {
        if (opcode >= 65 && opcode <= 71) {
            return R.drawable.ic_turn_roundabout;
        }
        switch (opcode) {
            case 0x00:
            case 0x01:
                return R.drawable.ic_turn_left;
            case 0x02:
                return R.drawable.ic_turn_slight_left;
            case 0x03:
            case 0x04:
                return R.drawable.ic_turn_right;
            case 0x05:
                return R.drawable.ic_turn_slight_right;
            case 0x06:
            case 41:
                return R.drawable.ic_turn_uturn;
            case 0x08:
                return R.drawable.ic_turn_arrive;
            default:
                return R.drawable.ic_turn_straight;
        }
    }

    private void sendTestNav(String text, int distMeters, int totalMeters, int opcode) {
        sendTestNav(text, distMeters, totalMeters, opcode, false);
    }

    private void sendTestNav(String text, int distMeters, int totalMeters, int opcode, boolean rawDistance) {
        Intent intent = new Intent(this, BleNavigationService.class);
        intent.setAction(BleNavigationService.ACTION_SEND_NAV);
        intent.putExtra(BleNavigationService.EXTRA_INSTRUCTION, text);
        intent.putExtra(BleNavigationService.EXTRA_DISTANCE_METERS, distMeters);
        intent.putExtra(BleNavigationService.EXTRA_TOTAL_METERS, totalMeters);
        intent.putExtra(BleNavigationService.EXTRA_ARROW_OPCODE, opcode);
        intent.putExtra(BleNavigationService.EXTRA_NAV_STATE, currentTestNavState);
        intent.putExtra(BleNavigationService.EXTRA_RAW_DISTANCE, rawDistance);
        startForegroundService(intent);
    }

    private void ensurePermissionsAndConnect() {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_SCAN);
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }

        if (!needed.isEmpty()) {
            permissionLauncher.launch(needed.toArray(new String[0]));
        } else {
            startBleConnect();
        }
    }

    private void updateEcoBadge(int rpm, int gear, int speed) {
        String zone = TvsTelemetryDecoder.evaluateEcoZone(rpm, gear, speed);
        txtEcoBadge.setText(zone);
        int colorRes;
        if ("ECO".equals(zone)) {
            colorRes = R.color.accent_green;
        } else if ("LUG".equals(zone)) {
            colorRes = R.color.accent_amber;
        } else if ("HIGH".equals(zone)) {
            colorRes = R.color.accent_red;
        } else {
            colorRes = R.color.text_muted;
        }
        txtEcoBadge.setTextColor(ContextCompat.getColor(this, colorRes));
    }

    private void updateDisconnectedMileageLabel() {
        SharedPreferences prefs = getApplicationContext()
                .getSharedPreferences("apache_nav_prefs", Context.MODE_PRIVATE);
        List<FuelLogEntry> logs = FuelLogStore.deserialize(prefs.getString("fuel_log_v1", ""));
        double avgKmpl = FuelLogStore.averageMileageKmpl(logs);
        if (avgKmpl > 0.0) {
            txtTripReadout.setText(String.format(Locale.US, "Avg Mileage: %.1f km/L · Tap for Fuel Log", avgKmpl));
        } else {
            txtTripReadout.setText("Trip A: -- · Trip B: -- · DTE: --");
        }
    }

    private void startBleConnect() {
        Intent intent = new Intent(this, BleNavigationService.class);
        intent.setAction(BleNavigationService.ACTION_CONNECT);
        startForegroundService(intent);
    }

    private void updateParkedCard() {
        SharedPreferences prefs = getApplicationContext()
                .getSharedPreferences("apache_nav_prefs", Context.MODE_PRIVATE);
        long timeMs = prefs.getLong("parked_time_ms", 0L);
        String lat = prefs.getString("parked_lat", null);
        String lng = prefs.getString("parked_lng", null);

        if (timeMs <= 0L && lat == null) {
            txtParkedTitle.setText("Last Parked");
            txtParkedDetails.setText("Auto-saves when bike disconnects");
            btnFindBike.setText("Pin Spot");
            return;
        }

        if (timeMs > 0L) {
            String when = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                    .format(new Date(timeMs));
            txtParkedTitle.setText("Parked · " + when);
        } else {
            txtParkedTitle.setText("Parked Spot Saved");
        }

        float odo = prefs.getFloat("parked_odo_km", 0f);
        int fuel = prefs.getInt("parked_fuel_bars", 0);
        StringBuilder details = new StringBuilder();
        if (odo > 0f) {
            details.append(String.format(Locale.US, "ODO %.1f km", odo));
        }
        if (fuel > 0) {
            if (details.length() > 0) details.append(" · ");
            details.append("Fuel ").append(fuel).append("/4");
        }
        if (lat != null && lng != null) {
            if (details.length() > 0) details.append(" · ");
            details.append("GPS pinned");
            btnFindBike.setText("Find Bike");
        } else {
            if (details.length() > 0) details.append(" · ");
            details.append("No GPS pin");
            btnFindBike.setText("Pin Spot");
        }
        txtParkedDetails.setText(details.toString());
    }

    private void handleFindBikeTap() {
        SharedPreferences prefs = getApplicationContext()
                .getSharedPreferences("apache_nav_prefs", Context.MODE_PRIVATE);
        String lat = prefs.getString("parked_lat", null);
        String lng = prefs.getString("parked_lng", null);
        if (lat != null && lng != null) {
            Uri uri = Uri.parse("geo:" + lat + "," + lng + "?q=" + lat + "," + lng + "(Apache+RTR+160)");
            Intent mapIntent = new Intent(Intent.ACTION_VIEW, uri);
            if (mapIntent.resolveActivity(getPackageManager()) != null) {
                startActivity(mapIntent);
            } else {
                Toast.makeText(this, "Parked at " + lat + ", " + lng, Toast.LENGTH_LONG).show();
            }
            return;
        }
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION);
        } else {
            pinCurrentSpotNow();
        }
    }

    @SuppressWarnings("MissingPermission")
    private void pinCurrentSpotNow() {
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
        if (best == null) {
            Toast.makeText(this, "No recent GPS fix available yet", Toast.LENGTH_SHORT).show();
            return;
        }
        SharedPreferences prefs = getApplicationContext()
                .getSharedPreferences("apache_nav_prefs", Context.MODE_PRIVATE);
        prefs.edit()
                .putLong("parked_time_ms", System.currentTimeMillis())
                .putString("parked_lat", String.format(Locale.US, "%.6f", best.getLatitude()))
                .putString("parked_lng", String.format(Locale.US, "%.6f", best.getLongitude()))
                .apply();
        updateParkedCard();
        Toast.makeText(this, "Bike parking spot pinned", Toast.LENGTH_SHORT).show();
    }
}
