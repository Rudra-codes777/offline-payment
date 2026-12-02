# Architecture and limitations

## Current flow

1. The sender app creates an intent, signs its canonical representation with an ECDSA P-256 key held by Android Keystore, and stores the JSON in SharedPreferences.
2. The sender sends the signed JSON to a nearby relay over BLE. The current BLE characteristic accepts one write of at most 480 bytes.
3. The relay validates the JSON envelope and durably inserts it into a local SQLite outbox before returning a successful GATT write response (when the client requested one).
4. Android WorkManager schedules upload when network connectivity is available. It retries transient network/5xx failures with persisted exponential backoff.
5. The Spring Boot API verifies the signature and persists the intent. Identical retries are idempotent; reusing an ID with a different payload is rejected.
6. On a 2xx backend response the relay removes the item from its outbox. Permanent 4xx responses are retained as FAILED for diagnosis rather than retried forever.

## Components

- `android/`: sender UI, SharedPreferences queue, Keystore signing, BLE scanner/client, direct HTTP sync.
- `android-relay/`: GATT server/advertiser, SQLite durable outbox, WorkManager network-constrained uploader.
- `backend/`: Spring Boot REST API, signature verification, JPA persistence, H2 default database and optional PostgreSQL profile.
- `protocol/`: JSON Schema for the signed request body.

## Delivery semantics

A successful GATT write response now means the relay committed the payload to its local SQLite database. It does **not** mean the backend accepted the intent. The relay uploads asynchronously and retries transient failures after connectivity returns. The sender still has no end-to-end receipt channel and cannot yet display authoritative backend acceptance.

WorkManager upload work is chained so newly queued messages are not silently ignored while a prior upload job is running. The relay persists its configured endpoint in app-private preferences shared with the worker. The outbox is at-least-once delivery: a process/device failure after the backend commits but before the relay deletes its row can cause a retry. Backend idempotency is therefore essential. Permanent HTTP 4xx failures remain in FAILED state and need operator inspection; this version does not yet expose a failed-items management screen.

## Security and trust boundaries

The backend verifies the signature against the public key included in the request. There is no authenticated enrollment or server-side sender-key registry, so the signature does not authenticate the claimed sender ID. The relay endpoint has no device authentication. BLE payloads have no application-layer encryption. Sample Android manifests permit cleartext HTTP for local LAN demonstrations; use HTTPS outside a controlled local demo.

## Non-goals

This is an educational payment-intent relay simulation, not UPI, a wallet, payment processor, or settlement system. Backend ACCEPTED means only that the demo API accepted and stored an intent. It does not authorize or transfer funds.

## Remaining work before production-like use

Do not use this prototype for real money or sensitive financial data. A substantially different security design is required: authenticated user/device enrollment, key-to-account binding and revocation, relay authentication, encrypted transport, authenticated end-to-end receipts, BLE fragmentation/reassembly, sender-visible delivery status, database migrations, rate limits, audit logs, monitoring, and independent security review.
