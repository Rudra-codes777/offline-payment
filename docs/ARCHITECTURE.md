# Architecture and limitations

## Current flow

1. The sender app creates an intent, signs its canonical representation with an ECDSA P-256 key held by Android Keystore, and commits the JSON to its local SharedPreferences queue. The suggested sender ID is derived from the public-key fingerprint by default.
2. The sender scans for a relay, connects over BLE, and requests an ATT MTU of 512 before sending one characteristic write. A 480-byte application payload requires an MTU of at least 483 bytes because ATT write payload capacity is MTU minus 3.
3. If the negotiated MTU cannot carry the entire payload, the sender refuses the write and retains its local queue item. Fragmentation/reassembly is not implemented.
4. The relay validates the JSON envelope and durably inserts it into a local SQLite outbox before returning a successful GATT write response.
5. Only after that GATT acknowledgement does the sender remove its local copy. This transfers retry responsibility to the relay; it does not mean the backend accepted the intent.
6. Android WorkManager schedules relay upload when network connectivity is available. It retries transient network/HTTP failures with persisted exponential backoff.
7. The Spring Boot API verifies the signature, pins the sender ID to its first-use public key, and persists the intent. Identical retries are idempotent; reusing an ID with a different signed payload is rejected.
8. On a 2xx backend response the relay removes the item from its outbox. Permanent 4xx responses are retained as FAILED for diagnosis rather than retried forever.

## Components

- `android/`: sender UI, SharedPreferences queue, Keystore signing, public-key-fingerprint sender ID, BLE scanner/client, MTU negotiation, direct HTTP sync.
- `android-relay/`: GATT server/advertiser, SQLite durable outbox, WorkManager network-constrained uploader.
- `backend/`: Spring Boot REST API, signature verification, first-use sender-key pinning, JPA persistence, Flyway schema migrations, H2 default database and optional PostgreSQL profile.
- `protocol/`: JSON Schema for the signed request body.

## Delivery semantics

A successful GATT write response means the relay committed the payload to its local SQLite database. The sender then removes its copy. It does **not** mean the backend accepted the intent. The relay uploads asynchronously and retries transient failures after connectivity returns. The sender still has no end-to-end receipt channel and cannot yet display authoritative backend acceptance.

WorkManager upload work is chained so newly queued messages are not silently ignored while a prior upload job is running. The relay persists its configured endpoint in app-private preferences shared with the worker. The outbox is at-least-once delivery: a process/device failure after the backend commits but before the relay deletes its row can cause a retry. Backend idempotency is therefore essential. Permanent HTTP 4xx failures remain in FAILED state and need operator inspection; this version does not yet expose a failed-items management screen.

## Database lifecycle

Flyway migrations create the payment-intent and sender-key tables. Hibernate runs in schema-validation mode rather than applying implicit production schema changes. The PostgreSQL profile uses the same migrations. Existing non-empty databases created before Flyway was introduced must be inspected and baselined deliberately before enabling migrations.

## Security and trust boundaries

The backend verifies the signature against the public key included in the request and pins the first valid public key seen for each sender ID. The app suggests a sender ID derived from the public-key fingerprint, but the field is editable and no authenticated account enrollment exists. This trust-on-first-use check prevents silent key replacement but does not authenticate the first claimant or prove account ownership. The relay endpoint has no device authentication. BLE payloads have no application-layer encryption. The sender requests MTU 512 for a single write, but devices can negotiate a smaller value; the app rejects payloads that exceed the actual negotiated capacity. Debug builds permit cleartext HTTP for a controlled local demo; release builds disallow cleartext traffic and require HTTPS.

## Non-goals

This is an educational payment-intent relay simulation, not UPI, a wallet, payment processor, or settlement system. Backend ACCEPTED means only that the demo API accepted and stored an intent. It does not authorize or transfer funds.

## Remaining work before production-like use

Do not use this prototype for real money or sensitive financial data. A substantially different security design is required: authenticated user/device enrollment, key-to-account binding and revocation, relay authentication, encrypted transport, authenticated end-to-end receipts, BLE fragmentation/reassembly, sender-visible delivery status, schema migration rehearsal, rate limits, audit logs, monitoring, and independent security review.
