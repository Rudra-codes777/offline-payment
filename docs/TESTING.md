# Test plan

## Backend automated tests

Run:

```bash
cd backend
mvn test
```

Current automated integration tests cover:
- A valid signed relay request is accepted.
- Repeating the same signed request is idempotent.
- Reusing an intent ID with a different amount returns HTTP 409.
- Tampering with a signed field causes signature verification to fail.

Additional backend tests still needed:
- Expired intent behavior and persistence.
- Invalid/malformed Base64 keys and signatures.
- Missing fields, invalid amount precision, oversized identifiers and cryptographic fields.
- Concurrent duplicate submissions and database uniqueness behavior.
- Database restart/persistence using PostgreSQL rather than only in-memory H2.

## Manual two-phone BLE test

1. Install sender and relay apps on two physical Android phones with BLE enabled.
2. Start the backend on a computer reachable from the relay phone.
3. Configure the relay URL to the computer's LAN address and start relay advertising.
4. Create a signed intent on the sender and transfer it over BLE.
5. Confirm the relay reports the backend response and verify the stored intent through the API.
6. Stop the backend or disable relay network access. Confirm that the relay reports forwarding failure. A successful GATT write alone must not be treated as backend acceptance.
7. Test out-of-range disconnects, app backgrounding/termination, Bluetooth disabled, permissions denied, duplicate writes, malformed JSON, and payloads over 480 bytes.

## Evidence and limitations

The BLE checklist requires physical-device execution; a successful Android build does not prove radio interoperability. Record Android versions/device models, test date, backend response, and observed result when running these tests. Do not claim tests were performed unless you have run and recorded them.