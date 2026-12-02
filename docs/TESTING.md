# Test plan

## Backend automated tests

Run:

```bash
cd backend
mvn test
```

Current backend integration tests cover successful signed relay acceptance, identical duplicate delivery, conflicting payload reuse, tampered signatures, and persistence of expired intents. Additional tests should cover malformed Base64, invalid amount precision, concurrent duplicate submissions, and PostgreSQL restart persistence.

## Relay outbox behavior

1. Install the relay app on a physical Android device.
2. Configure a reachable HTTPS backend URL (HTTP is acceptable only on a trusted local test LAN).
3. Send a valid intent over BLE and confirm the GATT write succeeds only after SQLite persistence.
4. Disable network connectivity before sending. Confirm the pending count increases and the app does not claim backend acceptance.
5. Restore connectivity. Confirm WorkManager uploads the item and the backend stores it.
6. Kill the relay process and reboot the phone while an item is pending. Confirm WorkManager resumes the upload.
7. Send the same intent twice. Confirm one outbox row is retained and backend idempotency prevents duplicate records.
8. Send the same ID with a different payload. Confirm the local outbox rejects the conflicting payload.
9. Return HTTP 400/409/410 and confirm the item becomes FAILED; return HTTP 500 and confirm automatic retry.
10. Test malformed JSON, missing IDs, payloads over 480 bytes, Bluetooth permission denial, out-of-range disconnects, and Bluetooth disabled.

## Limitations and evidence

WorkManager provides persisted scheduling, but OEM battery restrictions can delay execution. This app still requires a foreground screen for BLE advertising and has no sender-facing end-to-end receipt. Record device model, Android version, backend response, and observed result for every physical-device test. Do not claim tests were run unless you have recorded them.
