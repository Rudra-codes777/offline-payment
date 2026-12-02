# Offline Payment — Android BLE relay + Spring Boot simulation

An educational prototype for creating a signed payment intent while offline, transferring it from a sender Android phone to a nearby relay phone over Bluetooth Low Energy (BLE), and forwarding it to a Spring Boot API when the relay has network access.

> **Not UPI and not a payment system.** There is no bank integration, settlement, or real money movement. Do not enter payment credentials or sensitive personal data.

## Repository modules

- `android/`: sender app. Creates ECDSA-signed intents and stores them locally in SharedPreferences. It can send an intent over BLE or submit queued intents directly to the API.
- `android-relay/`: relay app. Advertises a GATT service, accepts one intent per GATT write, and forwards it to the backend over HTTP.
- `backend/`: Spring Boot REST API. Validates requests, verifies the supplied ECDSA signature, stores intents, and handles repeated identical intent IDs idempotently.
- `protocol/`: JSON Schema for the signed intent payload.
- `docs/`: architecture, security limitations, and manual test plan.

## Run the backend

Requires JDK 17+ and Maven.

```bash
cd backend
mvn spring-boot:run
```

The default profile uses an in-memory H2 database at `http://localhost:8080`. The H2 console is disabled by default. To enable it for local development only:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

The development H2 console is available at `http://localhost:8080/h2-console`.

## Two-phone BLE demo

1. Open `android/` in Android Studio and install the sender app on phone A.
2. Open `android-relay/` and install the relay app on phone B.
3. Start the backend on a computer reachable from phone B.
4. In the relay app, set the URL to `http://YOUR_COMPUTER_LAN_IP:8080/api/v1/payments/relay`.
5. Start relay advertising on phone B and keep the app in the foreground.
6. Create an intent on phone A and choose the BLE transfer action.
7. Check the relay app and backend response to confirm whether the backend accepted the intent.

The sample Android apps permit cleartext HTTP for a local demonstration. Use HTTPS for any remotely reachable deployment. Do not expose the demo API to the public internet.

## Signature format

The sender signs these UTF-8 fields joined by newline, in this exact order:

```text
id
senderId
recipientId
amount
createdAt
expiresAt
```

The signature algorithm is ECDSA P-256 with SHA-256 (`SHA256withECDSA`). The private key is generated in Android Keystore. The request carries the Base64-encoded X.509 public key and signature; the backend verifies that signature.

**This proves payload integrity, not sender identity.** The backend currently trusts the public key supplied with each request. There is no authenticated device enrollment or trusted binding between a sender account and its public key. Anyone can create a key pair and claim an arbitrary `senderId`.

## Known limitations

- BLE uses a single GATT write with a 480-byte application payload cap. There is no MTU negotiation or chunking.
- The relay sends the GATT write response before the backend request completes. A successful BLE write therefore means only that the relay received the bytes; it does **not** mean the backend accepted or persisted the intent.
- The relay does not have a durable outbox or automatic retry after process termination. If forwarding fails, the sender must retry.
- The sender's local queue uses SharedPreferences; it is not a transactional database-backed queue.
- BLE payloads are not encrypted at the application layer.
- Device enrollment, relay authentication, key revocation, and signed backend receipts are not implemented.
- Backend acceptance is not settlement and does not move money.

See [Architecture](docs/ARCHITECTURE.md), [Security](docs/SECURITY.md), and [Testing](docs/TESTING.md) before describing or demonstrating the project.