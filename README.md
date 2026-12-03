# Offline Payment — Android BLE relay + Spring Boot simulation

An educational prototype for creating a signed payment intent while offline, transferring it from a sender Android phone to a nearby relay phone over Bluetooth Low Energy (BLE), and forwarding it to a Spring Boot API when the relay has network access.

> **Not UPI and not a payment system.** There is no bank integration, settlement, or real money movement. Do not enter payment credentials or sensitive personal data.

## Repository modules

- `android/`: sender app. Creates ECDSA-signed intents using an Android Keystore key and stores them locally in SharedPreferences. It can send an intent over BLE or submit queued intents directly to the API.
- `android-relay/`: relay app. Accepts BLE writes up to 480 bytes, commits them to a local SQLite outbox, and uses WorkManager to upload when network connectivity is available. Transient failures are retried with exponential backoff.
- `backend/`: Spring Boot REST API. Validates requests, verifies ECDSA signatures, pins each sender ID to its first-use public key, stores intents, and handles identical retries idempotently.
- `protocol/`: JSON Schema for the signed intent payload.
- `docs/`: architecture, security limitations, and test plan.

## Run the backend

Requires JDK 17+ and Maven.

```bash
cd backend
mvn spring-boot:run
```

The default profile uses an in-memory H2 database at `http://localhost:8080`. Flyway applies versioned SQL migrations; Hibernate validates the schema instead of modifying it automatically. H2 console is disabled by default. To enable it for local development only:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

The optional PostgreSQL profile requires `DB_URL`, `DB_USER`, and `DB_PASSWORD` environment variables and runs the same Flyway migrations. For an existing database created before Flyway was added, inspect its schema and baseline it deliberately before enabling the production profile.

## Two-phone BLE demo

1. Open `android/` in Android Studio and install the sender app on phone A.
2. Open `android-relay/` and install the relay app on phone B.
3. Start the backend on a computer reachable from phone B.
4. In the relay app, set the URL to `http://YOUR_COMPUTER_LAN_IP:8080/api/v1/payments/relay`.
5. Start relay advertising on phone B and keep the screen open.
6. Create an intent on phone A and choose BLE transfer.
7. The sender requests a 512-byte ATT MTU before writing. A 480-byte application payload needs an MTU of at least 483 bytes; the actual one-write limit is the negotiated MTU minus 3. If the device negotiates less, the app fails safely and retains the sender copy because fragmentation is not implemented.
8. The relay stores the payload locally before acknowledging the GATT write. The sender then removes its local copy. Upload runs asynchronously when network connectivity is available. A BLE acknowledgement is not backend acceptance.

Debug builds permit cleartext HTTP for a controlled local demonstration. Release builds disallow cleartext traffic and require HTTPS. Do not expose the demo API publicly.

## Signature and key continuity

The sender signs these UTF-8 fields joined by newline, in this exact order: `id`, `senderId`, `recipientId`, `amount`, `createdAt`, `expiresAt`. The algorithm is ECDSA P-256 with SHA-256 (`SHA256withECDSA`). The private key is generated in Android Keystore. The request carries the Base64-encoded X.509 public key and signature. By default, the app derives its suggested sender ID from a fingerprint of that public key, so separate device keys do not accidentally share the demo ID.

The backend pins a sender ID to the first public key that submits a valid signature; subsequent key changes for that sender ID are rejected. **This is trust-on-first-use, not authenticated identity**: the first claimant can still claim an arbitrary sender ID, and the editable sender ID is not account enrollment.

## Delivery guarantees and limitations

The relay outbox provides at-least-once upload attempts. Backend idempotency makes identical retries safe. Transient network/server failures, including HTTP 408, 425, 429, and 5xx, are retried by WorkManager; other 4xx responses are retained locally as FAILED. Failed-item management, BLE fragmentation, relay authentication, and a signed end-to-end backend receipt are not implemented.

See [architecture](docs/ARCHITECTURE.md), [security assessment](docs/SECURITY.md), and [test plan](docs/TESTING.md). This prototype must not be used for real money or sensitive financial data.
