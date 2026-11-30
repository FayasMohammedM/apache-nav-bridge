package com.apache.navbridge;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.apache.navbridge.ble.BleNavigationService;
import com.apache.navbridge.protocol.ManeuverType;

import java.util.ArrayList;
import java.util.List;

/**
 * Ride-focused control panel for Apache Nav Bridge.
 */
public class MainActivity extends AppCompatActivity {

    private TextView txtStatusPill;
    private TextView txtBleStatus;
    private TextView txtNavArrow;
    private TextView txtNavDistance;
    private TextView txtNavInstruction;
    private TextView txtNavOpcodeTag;
    private TextView txtTileGear;
    private TextView txtTileSpeed;
    private TextView txtTileBatt;
    private TextView txtTileTemp;
    private TextView txtLastHex;
    private TextView txtOpcodeValue;
    private TextView btnToggleDebug;
    private LinearLayout debugContainer;
    private Button btnConnectToggle;
    private Button btnNotifSettings;

    private boolean isConnected = false;
    private int currentTestOpcode = ManeuverType.RIGHT.getOpcode();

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

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!BleNavigationService.ACTION_STATUS_UPDATE.equals(intent.getAction())) {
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

            // Hero nav card
            String navInstr = intent.getStringExtra(BleNavigationService.EXTRA_NAV_INSTRUCTION);
            int navDist = intent.getIntExtra(BleNavigationService.EXTRA_NAV_DIST_M, -1);
            int navOp = intent.getIntExtra(BleNavigationService.EXTRA_NAV_OPCODE, -1);
            if (navDist >= 0) {
                txtNavDistance.setText(navDist + " m");
                txtNavInstruction.setText(navInstr != null ? navInstr : "Navigating");
                txtNavArrow.setText(arrowGlyphForOpcode(navOp));
                txtNavOpcodeTag.setText(String.format("0x%02X", navOp));
            } else {
                txtNavDistance.setText("Idle");
                txtNavInstruction.setText("Start Google Maps to mirror turns");
                txtNavArrow.setText("↑");
                txtNavOpcodeTag.setText("--");
            }

            // Telemetry tiles
            if (isConnected) {
                int gear = intent.getIntExtra(BleNavigationService.EXTRA_GEAR, 0);
                int speed = intent.getIntExtra(BleNavigationService.EXTRA_SPEED, 0);
                double batt = intent.getDoubleExtra(BleNavigationService.EXTRA_BATT_V, 0.0);
                int temp = intent.getIntExtra(BleNavigationService.EXTRA_TEMP_C, 0);
                txtTileGear.setText(gear == 0 ? "N" : String.valueOf(gear));
                txtTileSpeed.setText(speed + " km/h");
                txtTileBatt.setText(batt > 0 ? String.format("%.1fV", batt) : "--");
                txtTileTemp.setText(temp != 0 ? (temp + "°C") : "--");
            } else {
                txtTileGear.setText("--");
                txtTileSpeed.setText("--");
                txtTileBatt.setText("--");
                txtTileTemp.setText("--");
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
        txtNavArrow = findViewById(R.id.txtNavArrow);
        txtNavDistance = findViewById(R.id.txtNavDistance);
        txtNavInstruction = findViewById(R.id.txtNavInstruction);
        txtNavOpcodeTag = findViewById(R.id.txtNavOpcodeTag);
        txtTileGear = findViewById(R.id.txtTileGear);
        txtTileSpeed = findViewById(R.id.txtTileSpeed);
        txtTileBatt = findViewById(R.id.txtTileBatt);
        txtTileTemp = findViewById(R.id.txtTileTemp);
        txtLastHex = findViewById(R.id.txtLastHex);
        txtOpcodeValue = findViewById(R.id.txtOpcodeValue);
        btnToggleDebug = findViewById(R.id.btnToggleDebug);
        debugContainer = findViewById(R.id.debugContainer);
        btnConnectToggle = findViewById(R.id.btnConnectToggle);
        btnNotifSettings = findViewById(R.id.btnNotifSettings);

        Button btnTestRight = findViewById(R.id.btnTestRight);
        Button btnClearNav = findViewById(R.id.btnClearNav);
        Button btnOpcodeMinus = findViewById(R.id.btnOpcodeMinus);
        Button btnOpcodePlus = findViewById(R.id.btnOpcodePlus);
        Button btnSendOpcode = findViewById(R.id.btnSendOpcode);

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

        updateOpcodeLabel();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(this)
                .contains(getPackageName());
        btnNotifSettings.setText(listenerEnabled ? "Maps: Enabled" : "Enable Maps");
        btnNotifSettings.setTextColor(ContextCompat.getColor(
                this,
                listenerEnabled ? R.color.accent_green : R.color.accent_amber
        ));

        IntentFilter filter = new IntentFilter(BleNavigationService.ACTION_STATUS_UPDATE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(statusReceiver, filter);
        }
    }

    @Override
    protected void onPause() {
        unregisterReceiver(statusReceiver);
        super.onPause();
    }

    private void updateOpcodeLabel() {
        txtOpcodeValue.setText(String.format("0x%02X (%d)", currentTestOpcode, currentTestOpcode));
    }

    private String arrowGlyphForOpcode(int opcode) {
        switch (opcode) {
            case 0x00:
            case 0x01:
                return "↰";
            case 0x02:
                return "↖";
            case 0x03:
            case 0x04:
                return "↱";
            case 0x05:
                return "↗";
            case 0x06:
            case 41:
                return "↺";
            case 0x08:
                return "⚑";
            default:
                return "↑";
        }
    }

    private void sendTestNav(String text, int distMeters, int totalMeters, int opcode) {
        Intent intent = new Intent(this, BleNavigationService.class);
        intent.setAction(BleNavigationService.ACTION_SEND_NAV);
        intent.putExtra(BleNavigationService.EXTRA_INSTRUCTION, text);
        intent.putExtra(BleNavigationService.EXTRA_DISTANCE_METERS, distMeters);
        intent.putExtra(BleNavigationService.EXTRA_TOTAL_METERS, totalMeters);
        intent.putExtra(BleNavigationService.EXTRA_ARROW_OPCODE, opcode);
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

    private void startBleConnect() {
        Intent intent = new Intent(this, BleNavigationService.class);
        intent.setAction(BleNavigationService.ACTION_CONNECT);
        startForegroundService(intent);
    }
}
