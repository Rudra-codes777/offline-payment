# Offline Payment — Android BLE relay + Spring Boot simulation

An educational prototype for creating a signed payment intent while offline, transferring it from a sender Android phone to a nearby relay phone over Bluetooth Low Energy (BLE), and forwarding it to a Spring Boot API when the relay has network access.

> **Not UPI and not a payment system.** There is no bank integration, settlement, or real money movement. Do not enter payment credentials or sensitive personal data.

## Repository modules

- `android/`: sender app. Creates ECDSA-signed intents and stores them locally in SharedPreferences. It can send an intent over BLE or submit queued intents directly to the API.
- `android-relay/`: relay app. Accepts BLE writes up to 480 bytes, commits them to a local SQLite outbox, and uses WorkManager to upload when network connectivity is available. Transient failures are retried with exponential backoff.
- `backend/`: Spring Boot REST API. Validates requests, verifies the supplied ECDSA signature, stores intents, and handles repeated identical intent IDs idempotently.
- `protocol/`: JSON Schema for the signed intent payload.
- `docs/`: architecture, security limitations, and manual test plan.

## Run the backend

Requires JDK 17+ and Maven.

```bash
cd backend
mvn spring-boot:run
```

The default profile uses an in-memory H2 database at `http://localhost:8080`. H2 console is disabled by default. To enable it for local development only:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

## Two-phone BLE demo

1. Open `android/` in Android Studio and install the sender app on phone A.
2. Open `android-relay/` and install the relay app on phone B.
3. Start the backend on a computer reachable from phone B.
4. In the relay app, set the URL to `http://YOUR_COMPUTER_LAN_IP:8080/api/v1/payments/relay`.
5. Start relay advertising on phone B and keep the screen open.
6. Create an intent on phone A and choose BLE transfer.
7. The relay stores the payload locally before acknowledging the GATT write. Upload runs asynchronously when network connectivity is available. A BLE acknowledgement is not backend acceptance.

The sample Android apps permit cleartext HTTP for a controlled local demonstration. Use HTTPS for any remotely reachable deployment and do not expose the demo API publicly.

## Signature format

The sender signs these UTF-8 fields joined by newline, in this exact order: `id`, `senderId`, `recipientId`, `amount`, `createdAt`, `expiresAt`. The algorithm is ECDSA P-256 with SHA-256 (`SHA256withECDSA`). The private key is generated in Android Keystore. The request carries the Base64-encoded X.509 public key and signature.

**This proves payload integrity, not sender identity.** The backend currently trusts the public key supplied with each request. There is no authenticated enrollment or account-to-key binding.

## Delivery guarantees and limitations

The relay outbox provides at-least-once upload attempts. Backend idempotency handles repeated delivery of an identical intent. Transient connectivity and server errors are retried by WorkManager; permanent 4xx responses are retained locally as FAILED. The sender does not yet receive a signed end-to-end backend receipt, the relay has no management screen for failed items, and BLE fragmentation for payloads larger than 480 bytes is not implemented.

See [architecture](docs/ARCHITECTURE.md), [security assessment](docs/SECURITY.md), and [test plan](docs/TESTING.md). This prototype must not be used for real money or sensitive financial data.
