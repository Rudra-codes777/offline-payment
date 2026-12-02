# Architecture and limitations

## Current flow

1. The sender app creates an intent, signs its canonical representation with an ECDSA P-256 key held by Android Keystore, and stores the JSON in SharedPreferences.
2. The sender can either POST queued intents directly to the backend or scan for the relay's BLE GATT service and write one JSON payload to its payment characteristic.
3. The relay app accepts a single GATT write (maximum 480 bytes) and then forwards the JSON to `POST /api/v1/payments/relay` over HTTP.
4. The Spring Boot API validates fields, verifies the signature against the public key included in the request, and persists the intent in JPA.
5. Repeated identical intent IDs return the stored response; reusing an ID with a different payload returns HTTP 409.

## Components

- `android/`: sender UI, local SharedPreferences queue, Keystore signing, BLE scanner/client, direct HTTP sync.
- `android-relay/`: foreground Activity hosting a GATT server/advertiser and an HTTP forwarding client.
- `backend/`: Spring Boot REST API, JPA entity/repository, signature verification, H2 default database. PostgreSQL driver is included for a separately configured deployment.
- `protocol/`: JSON Schema for the actual signed request body.

## Delivery semantics — important

The relay currently acknowledges a GATT write before attempting the backend HTTP request. This is a transport-level receipt only. The sender does not receive an end-to-end backend receipt over BLE. If the backend is unavailable or rejects the request, the relay displays an error, but the received payload is not stored in a durable relay outbox and will not automatically retry after the app/process stops.

The sender's local queue is SharedPreferences-based. Direct HTTP sync removes an item after a successful 2xx response; the BLE path does not currently remove the sender's queued item based on a backend receipt.

## Security and trust boundaries

The backend verifies that the request was signed by the private key corresponding to the public key included in that same request. Because no authenticated enrollment or server-side sender-key registry exists, this does not authenticate the claimed `senderId`. The relay endpoint is also not authenticated. The BLE payload is not application-layer encrypted.

## Non-goals

This project is a learning simulation, not UPI, a wallet, a payment processor, or a settlement system. Backend `ACCEPTED` means only that the demo API accepted and stored an intent. It does not represent authorization by a bank, transfer of funds, or settlement.

## Before production-like use

Do not use this prototype for real money or sensitive financial data. A substantially different security and reliability design would be required, including authenticated sender enrollment and key binding/revocation, authenticated relay-to-backend communication, end-to-end receipts, a durable relay outbox with retries, replay controls, encrypted transport, database migrations, rate limiting, auditability, operational monitoring, and independent security review.