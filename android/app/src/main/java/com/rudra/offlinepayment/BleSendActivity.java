package com.rudra.offlinepayment;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.*;
import com.rudra.offlinepayment.ble.BleContract;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

public class BleSendActivity extends Activity {
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private TextView status;
    private String payload;
    private boolean scanning;
    private int negotiatedMtu = 23;

    private boolean hasScanPermissions() {
        return Build.VERSION.SDK_INT < 31 ||
            (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
            && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED);
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int callbackType, ScanResult result) {
            if (!scanning) return;
            scanning = false;
            if (scanner != null) scanner.stopScan(this);
            runOnUiThread(() -> status.setText("Relay found. Connecting…"));
            try {
                gatt = result.getDevice().connectGatt(BleSendActivity.this, false, gattCallback);
            } catch (SecurityException error) {
                runOnUiThread(() -> status.setText("Bluetooth permission was revoked."));
            }
        }

        @Override public void onScanFailed(int errorCode) {
            scanning = false;
            runOnUiThread(() -> status.setText("BLE scan failed: " + errorCode));
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt bluetoothGatt,
                int statusCode, int newState) {
            if (statusCode != BluetoothGatt.GATT_SUCCESS) {
                runOnUiThread(() -> status.setText("BLE connection error: " + statusCode));
                return;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                // A 480-byte single write requires an ATT MTU of at least 483 bytes.
                boolean requested = bluetoothGatt.requestMtu(512);
                if (!requested) bluetoothGatt.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                runOnUiThread(() -> status.setText(
                    "Disconnected. If not acknowledged, the sender item remains queued."));
            }
        }

        @Override public void onMtuChanged(BluetoothGatt bluetoothGatt, int mtu, int statusCode) {
            if (statusCode == BluetoothGatt.GATT_SUCCESS) negotiatedMtu = mtu;
            bluetoothGatt.discoverServices();
        }

        @Override public void onServicesDiscovered(BluetoothGatt bluetoothGatt, int statusCode) {
            if (statusCode != BluetoothGatt.GATT_SUCCESS) {
                runOnUiThread(() -> status.setText("Could not discover relay services."));
                return;
            }
            BluetoothGattService service = bluetoothGatt.getService(BleContract.SERVICE);
            BluetoothGattCharacteristic characteristic = service == null ? null
                : service.getCharacteristic(BleContract.PAYMENT);
            if (characteristic == null) {
                runOnUiThread(() -> status.setText("Relay protocol service not found."));
                return;
            }

            byte[] bytes = payload == null ? new byte[0] : payload.getBytes(StandardCharsets.UTF_8);
            int maximumWriteBytes = Math.min(BleContract.MAX_PAYLOAD_BYTES, negotiatedMtu - 3);
            if (bytes.length == 0 || bytes.length > maximumWriteBytes) {
                runOnUiThread(() -> status.setText("Intent is " + bytes.length +
                    " bytes, but this connection supports " + maximumWriteBytes +
                    " bytes per write. BLE fragmentation is not implemented; sender copy remains queued."));
                return;
            }

            characteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            characteristic.setValue(bytes);
            boolean started = bluetoothGatt.writeCharacteristic(characteristic);
            runOnUiThread(() -> status.setText(started
                ? "Sending intent to relay…"
                : "BLE write could not start."));
        }

        @Override public void onCharacteristicWrite(BluetoothGatt bluetoothGatt,
                BluetoothGattCharacteristic characteristic, int statusCode) {
            if (statusCode == BluetoothGatt.GATT_SUCCESS) {
                try {
                    String id = new JSONObject(payload).getString("id");
                    getSharedPreferences("offline_queue", MODE_PRIVATE).edit().remove(id).apply();
                    runOnUiThread(() -> status.setText(
                        "Relay durably stored the intent. Sender copy removed; backend delivery is still pending."));
                } catch (Exception error) {
                    runOnUiThread(() -> status.setText(
                        "Relay acknowledged the write, but sender queue cleanup failed: " + error.getMessage()));
                }
            } else {
                runOnUiThread(() -> status.setText("Relay write failed: " + statusCode +
                    ". The sender copy remains queued."));
            }
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        payload = getIntent().getStringExtra("payload");
        LinearLayout layout = new LinearLayout(this);
        layout.setPadding(28, 32, 28, 20);
        layout.setOrientation(LinearLayout.VERTICAL);
        setContentView(layout);

        status = new TextView(this);
        status.setText("Ready to find a nearby relay.");
        layout.addView(status);

        Button start = new Button(this);
        start.setText("Find relay and transfer");
        layout.addView(start);
        start.setOnClickListener(view -> startScan());
    }

    private void startScan() {
        if (!hasScanPermissions()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT}, 4);
            return;
        }

        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            status.setText("Enable Bluetooth on this phone.");
            return;
        }

        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            status.setText("BLE scanning is unavailable on this phone.");
            return;
        }

        ScanFilter filter = new ScanFilter.Builder()
            .setServiceUuid(new android.os.ParcelUuid(BleContract.SERVICE)).build();
        ScanSettings settings = new ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        try {
            scanning = true;
            scanner.startScan(Collections.singletonList(filter), settings, scanCallback);
            status.setText("Scanning for relay (15 seconds)…");
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (scanning) {
                    scanning = false;
                    if (scanner != null) scanner.stopScan(scanCallback);
                    status.setText("No relay found. Keep relay app open nearby and retry.");
                }
            }, 15000);
        } catch (SecurityException error) {
            scanning = false;
            status.setText("Bluetooth scan permission was revoked.");
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == 4 && hasScanPermissions()) startScan();
        else if (request == 4) status.setText("Bluetooth scan/connect permissions are required.");
    }

    @Override protected void onDestroy() {
        if (scanner != null && scanning && hasScanPermissions()) scanner.stopScan(scanCallback);
        if (gatt != null) {
            gatt.disconnect();
            gatt.close();
            gatt = null;
        }
        super.onDestroy();
    }
}
