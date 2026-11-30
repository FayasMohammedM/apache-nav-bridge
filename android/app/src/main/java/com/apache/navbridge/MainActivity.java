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
import android.widget.Button;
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
 * Main control panel for Apache Nav Bridge (Java).
 */
public class MainActivity extends AppCompatActivity {

    private TextView txtBleStatus;
    private TextView txtListenerStatus;
    private TextView txtTelemetry;
    private TextView txtLastHex;
    private TextView txtOpcodeValue;
    private Button btnConnect;
    private Button btnDisconnect;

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
            if (BleNavigationService.ACTION_STATUS_UPDATE.equals(intent.getAction())) {
                String state = intent.getStringExtra(BleNavigationService.EXTRA_STATE_TEXT);
                String hex = intent.getStringExtra(BleNavigationService.EXTRA_LAST_HEX);
                String telem = intent.getStringExtra(BleNavigationService.EXTRA_TELEMETRY_TEXT);
                boolean connected = intent.getBooleanExtra(BleNavigationService.EXTRA_IS_CONNECTED, false);
                txtBleStatus.setText("BLE: " + (state != null ? state : "Unknown"));
                if (telem != null) {
                    txtTelemetry.setText("Bike: " + telem);
                }
                if (hex != null) {
                    txtLastHex.setText("Last TX:\n" + hex);
                }
                btnConnect.setEnabled(!connected);
                btnDisconnect.setEnabled(connected);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        txtBleStatus = findViewById(R.id.txtBleStatus);
        txtListenerStatus = findViewById(R.id.txtListenerStatus);
        txtTelemetry = findViewById(R.id.txtTelemetry);
        txtLastHex = findViewById(R.id.txtLastHex);
        txtOpcodeValue = findViewById(R.id.txtOpcodeValue);
        btnConnect = findViewById(R.id.btnConnect);
        btnDisconnect = findViewById(R.id.btnDisconnect);

        Button btnNotifSettings = findViewById(R.id.btnNotifSettings);
        Button btnTestRight = findViewById(R.id.btnTestRight);
        Button btnClearNav = findViewById(R.id.btnClearNav);
        Button btnOpcodeMinus = findViewById(R.id.btnOpcodeMinus);
        Button btnOpcodePlus = findViewById(R.id.btnOpcodePlus);
        Button btnSendOpcode = findViewById(R.id.btnSendOpcode);

        btnConnect.setOnClickListener(v -> ensurePermissionsAndConnect());
        btnDisconnect.setOnClickListener(v -> {
            Intent intent = new Intent(this, BleNavigationService.class);
            intent.setAction(BleNavigationService.ACTION_DISCONNECT);
            startService(intent);
        });

        btnNotifSettings.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));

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
        txtListenerStatus.setText("Maps Listener: " + (listenerEnabled ? "ENABLED" : "DISABLED (tap below)"));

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
