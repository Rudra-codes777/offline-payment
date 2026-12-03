# Test plan

## Automated backend tests

Run:

```bash
cd backend
mvn test
```

Flyway creates the H2 schema before Hibernate validates it. The backend test suite covers:
- Signed relay acceptance.
- Identical duplicate delivery, including timestamp precision loss during persistence.
- Concurrent identical retries for the same intent ID.
- Conflicting payload reuse of an intent ID.
- Rejection of a changed public key for an already pinned sender ID.
- Tampered signatures.
- Persistence of expired intents as EXPIRED.

CI runs the backend tests against both H2 and PostgreSQL, then assembles both Android applications. A green CI build does not replace physical BLE testing.

## Relay outbox and sender handoff — physical devices required

1. Install the relay app on a physical Android device.
2. Configure a reachable HTTPS backend URL (HTTP is acceptable only on a trusted local test LAN and debug build).
3. Send a valid intent over BLE. Confirm the sender requests a larger MTU and inspect the negotiated value; the application payload limit is `min(480, negotiated MTU - 3)`.
4. Confirm the GATT write succeeds only after SQLite persistence. If the negotiated MTU is too small, confirm the sender refuses the write and retains its queued copy.
5. Confirm the sender removes its local queued copy only after the GATT write callback reports success. On failure or disconnect before acknowledgement, the sender copy must remain.
6. Disable network connectivity before sending. Confirm the relay pending count increases and the app does not claim backend acceptance.
7. Restore connectivity. Confirm WorkManager uploads the item and the backend stores it.
8. Kill the relay process and reboot the phone while an item is pending. Confirm WorkManager resumes the upload.
9. Send the same intent twice. Confirm the outbox deduplicates it and backend idempotency prevents duplicate records.
10. Send the same ID with a different payload. Confirm the local outbox rejects the conflicting payload.
11. Return HTTP 400/409/410 and confirm the item becomes FAILED; return HTTP 408/429/500 and confirm automatic retry.
12. Test malformed JSON, missing IDs, payloads over 480 bytes, Bluetooth permission denial, out-of-range disconnects, and Bluetooth disabled.

## Database migration checks

- Run the Flyway migrations against a clean H2 database and verify Hibernate schema validation passes.
- Run the migrations against a clean PostgreSQL database before enabling the production profile.
- For a pre-existing database, inspect and baseline the schema deliberately; do not disable validation to hide drift.

## Evidence requirements

Record device model, Android version, negotiated MTU, backend response, and observed result for every physical-device test. WorkManager scheduling can be delayed by OEM battery restrictions. BLE advertising remains foreground-only. Do not claim physical tests were run unless you have recorded them.
