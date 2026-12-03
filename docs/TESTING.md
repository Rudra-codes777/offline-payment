# Test plan

## Automated backend tests

Run:

```bash
cd backend
mvn test
```

The backend test suite covers:
- Signed relay acceptance.
- Identical duplicate delivery, including timestamps with sub-microsecond precision.
- Conflicting payload reuse of an intent ID.
- Rejection of a changed public key for an already pinned sender ID.
- Tampered signatures.
- Persistence of expired intents as EXPIRED.

CI also assembles both Android applications. A green CI build does not replace physical BLE testing.

## Relay outbox behavior — physical devices required

1. Install the relay app on a physical Android device.
2. Configure a reachable HTTPS backend URL (HTTP is acceptable only on a trusted local test LAN).
3. Send a valid intent over BLE and confirm the GATT write succeeds only after SQLite persistence.
4. Disable network connectivity before sending. Confirm the pending count increases and the app does not claim backend acceptance.
5. Restore connectivity. Confirm WorkManager uploads the item and the backend stores it.
6. Kill the relay process and reboot the phone while an item is pending. Confirm WorkManager resumes the upload.
7. Send the same intent twice. Confirm the outbox deduplicates it and backend idempotency prevents duplicate records.
8. Send the same ID with a different payload. Confirm the local outbox rejects the conflicting payload.
9. Return HTTP 400/409/410 and confirm the item becomes FAILED; return HTTP 408/429/500 and confirm automatic retry.
10. Test malformed JSON, missing IDs, payloads over 480 bytes, Bluetooth permission denial, out-of-range disconnects, and Bluetooth disabled.

## Evidence requirements

Record device model, Android version, backend response, and observed result for every physical-device test. WorkManager scheduling can be delayed by OEM battery restrictions. BLE advertising remains foreground-only. Do not claim physical tests were run unless you have recorded them.
