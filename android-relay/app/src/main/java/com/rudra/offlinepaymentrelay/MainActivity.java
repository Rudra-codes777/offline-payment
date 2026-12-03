package com.rudra.offlinepaymentrelay;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.*;
import androidx.work.*;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final UUID SERVICE = UUID.fromString("6d8f0001-8a5b-4b7d-9c2e-6e6f666c696e");
    static final UUID PAYMENT = UUID.fromString("6d8f0002-8a5b-4b7d-9c2e-6e6f666c696e");

    private BluetoothGattServer server;
    private BluetoothLeAdvertiser advertiser;
    private TextView log;
    private EditText api;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setPadding(24, 28, 24, 20);
        layout.setOrientation(LinearLayout.VERTICAL);
        setContentView(layout);

        TextView title = new TextView(this);
        title.setText("Offline Payment Relay — durable demo");
        title.setTextSize(22);
        layout.addView(title);

        api = new EditText(this);
        api.setText(getSharedPreferences("relay", MODE_PRIVATE).getString("endpoint",
            "http://10.0.2.2:8080/api/v1/payments/relay"));
        api.setHint("Backend relay URL");
        layout.addView(api);

        Button start = new Button(this);
        start.setText("Start relay");
        layout.addView(start);
        Button stop = new Button(this);
        stop.setText("Stop relay");
        layout.addView(stop);
        log = new TextView(this);
        layout.addView(log);

        start.setOnClickListener(v -> startRelay());
        stop.setOnClickListener(v -> stopRelay());
        showQueueStatus();
        scheduleUpload();
    }

    private boolean hasBluetoothPermissions() {
        return Build.VERSION.SDK_INT < 31 ||
            (checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
            && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED);
    }

    private void startRelay() {
        if (!hasBluetoothPermissions()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT}, 7);
            return;
        }

        String endpoint = api.getText().toString().trim();
        if (!(endpoint.startsWith("https://") || endpoint.startsWith("http://"))) {
            log.setText("Enter a valid HTTP(S) backend URL.");
            return;
        }
        getSharedPreferences("relay", MODE_PRIVATE).edit().putString("endpoint", endpoint).apply();

        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            log.setText("Enable Bluetooth first.");
            return;
        }

        server = manager.openGattServer(this, callback);
        if (server == null) {
            log.setText("Could not open GATT server.");
            return;
        }

        BluetoothGattService service = new BluetoothGattService(SERVICE,
            BluetoothGattService.SERVICE_TYPE_PRIMARY);
        BluetoothGattCharacteristic characteristic = new BluetoothGattCharacteristic(PAYMENT,
            BluetoothGattCharacteristic.PROPERTY_WRITE | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE);
        service.addCharacteristic(characteristic);

        advertiser = adapter.getBluetoothLeAdvertiser();
        if (advertiser == null) {
            log.setText("BLE advertising is not supported.");
            stopRelay();
            return;
        }

        // Advertising starts only after Android confirms the GATT service is registered.
        if (!server.addService(service)) {
            log.setText("Could not register the BLE GATT service.");
            stopRelay();
            return;
        }
        log.setText("Registering BLE service…");
    }

    private void startAdvertising() {
        if (advertiser == null) return;
        AdvertiseSettings settings = new AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setConnectable(true).setTimeout(0).build();
        AdvertiseData data = new AdvertiseData.Builder()
            .addServiceUuid(new android.os.ParcelUuid(SERVICE))
            .setIncludeDeviceName(false).build();
        advertiser.startAdvertising(settings, data, advertiseCallback);
    }

    private final BluetoothGattServerCallback callback = new BluetoothGattServerCallback() {
        @Override public void onServiceAdded(int status, BluetoothGattService service) {
            if (!SERVICE.equals(service.getUuid())) return;
            if (status == BluetoothGatt.GATT_SUCCESS) {
                runOnUiThread(MainActivity.this::startAdvertising);
            } else {
                runOnUiThread(() -> {
                    log.setText("GATT service registration failed: " + status);
                    stopRelay();
                });
            }
        }

        @Override public void onCharacteristicWriteRequest(BluetoothDevice device, int requestId,
                BluetoothGattCharacteristic characteristic, boolean prepared, boolean responseNeeded,
                int offset, byte[] value) {
            if (!PAYMENT.equals(characteristic.getUuid()) || prepared || offset != 0 ||
                    value == null || value.length == 0 || value.length > 480) {
                respond(device, requestId, responseNeeded, BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH);
                return;
            }

            final String payload = new String(value, StandardCharsets.UTF_8);
            io.execute(() -> {
                int result = BluetoothGatt.GATT_SUCCESS;
                try {
                    JSONObject json = new JSONObject(payload);
                    if (!json.has("id")) throw new IllegalArgumentException("Missing intent id");
                    RelayDatabase database = new RelayDatabase(MainActivity.this);
                    try {
                        database.enqueue(payload);
                    } finally {
                        database.close();
                    }
                    scheduleUpload();
                    runOnUiThread(() -> log.setText("Persisted BLE intent. " +
                        pendingCount() + " pending upload(s). BLE receipt means stored locally, not backend accepted."));
                } catch (Exception error) {
                    result = BluetoothGatt.GATT_FAILURE;
                    runOnUiThread(() -> log.setText("Intent was not queued: " + error.getMessage()));
                }
                respond(device, requestId, responseNeeded, result);
            });
        }
    };

    private void respond(BluetoothDevice device, int requestId, boolean needed, int status) {
        if (!needed || server == null) return;
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return;
        try {
            server.sendResponse(device, requestId, status, 0, null);
        } catch (SecurityException ignored) {
            // Permission may have been revoked while the database operation was running.
        }
    }

    private final AdvertiseCallback advertiseCallback = new AdvertiseCallback() {
        @Override public void onStartSuccess(AdvertiseSettings settings) {
            runOnUiThread(() -> log.setText("Relay advertising. Pending uploads: " + pendingCount()));
        }
        @Override public void onStartFailure(int error) {
            runOnUiThread(() -> log.setText("Advertising failed: " + error));
        }
    };

    private void scheduleUpload() {
        if (pendingCount() == 0) return;
        String endpoint = getSharedPreferences("relay", MODE_PRIVATE).getString("endpoint", "");
        if (endpoint == null || endpoint.trim().isEmpty()) return;

        Constraints constraints = new Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(RelayUploadWorker.class)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15,
                java.util.concurrent.TimeUnit.SECONDS)
            .build();
        WorkManager.getInstance(getApplicationContext()).enqueueUniqueWork(
            "relay-outbox-upload", ExistingWorkPolicy.APPEND_OR_REPLACE, request);
    }

    private int pendingCount() {
        RelayDatabase database = new RelayDatabase(this);
        try {
            return database.pendingCount();
        } finally {
            database.close();
        }
    }

    private void showQueueStatus() {
        log.setText("Durable pending uploads: " + pendingCount() +
            ". Failed permanent rejections remain recorded locally.");
    }

    private void stopRelay() {
        if (advertiser != null) {
            if (Build.VERSION.SDK_INT < 31 ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED) {
                advertiser.stopAdvertising(advertiseCallback);
            }
            advertiser = null;
        }
        if (server != null) {
            server.close();
            server = null;
        }
        if (log != null) {
            log.setText("Relay stopped. Persisted pending uploads continue when network is available.");
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == 7 && hasBluetoothPermissions()) {
            startRelay();
        } else if (request == 7) {
            log.setText("Bluetooth advertise/connect permissions required.");
        }
    }

    @Override protected void onDestroy() {
        stopRelay();
        io.shutdown();
        super.onDestroy();
    }
}
