# Security assessment — educational prototype

## Implemented integrity and key-continuity controls

The sender creates a P-256 ECDSA key pair in Android Keystore. Each intent is signed with `SHA256withECDSA` over this canonical UTF-8 message:

```text
id
senderId
recipientId
amount
createdAt
expiresAt
```

The app suggests a sender ID derived from a SHA-256 fingerprint of its Android Keystore public key. This reduces accidental sender-ID collisions between separately installed demo clients, but the field remains editable and is not an identity credential.

The backend verifies the signature before storing or accepting an intent. The first valid signed request for a `senderId` pins that ID to its public key in the `sender_signing_keys` table. Later requests using a different key for the same ID are rejected. The backend locks an existing sender-key row while checking it, which serializes key checks for an already registered sender.

This is a **trust-on-first-use (TOFU) continuity check**, not full sender authentication.

## Critical trust limitation

The first claimant can still generate a key pair and claim an arbitrary `senderId`. There is no authenticated account enrollment, identity proof, operator approval workflow, key rotation endpoint, or revocation workflow. A database administrator would currently need to manage a sender-key row to replace or revoke a pinned key.

Do not describe the current mechanism as verified real-world identity or account ownership. It prevents silent key replacement after first use, but cannot establish who was entitled to claim the ID initially.

## Transport and relay controls / limitations

- The relay stores received payloads in a SQLite outbox before acknowledging a GATT write (for write-with-response clients).
- The sender requests an ATT MTU of 512; the actual single-write capacity is the negotiated MTU minus 3, capped at 480 application bytes. If the negotiated capacity is too small, the sender refuses the transfer and keeps its local copy. Fragmentation is not implemented.
- WorkManager uploads pending rows when network connectivity is available. Delivery is at-least-once; backend idempotency is required to make retries safe.
- HTTP 408, 425, 429, 5xx, and I/O failures are retried with WorkManager backoff. Other 4xx responses are retained as FAILED.
- Failed outbox rows have no management or retry UI yet.
- The sample Android debug manifests allow cleartext HTTP to support a local LAN demo. Release manifests disallow cleartext traffic; use HTTPS for any non-local deployment.
- BLE has no application-layer encryption. A signature detects modification but does not provide confidentiality.
- The relay endpoint has no relay-device authentication or authorization.
- The sender does not receive a signed end-to-end backend receipt. A GATT acknowledgement means the relay stored the bytes locally, not that the backend accepted the intent.
- The sender queue is stored in SharedPreferences rather than a transactional local database.

## Required work before any real sensitive use

1. Add authenticated sender enrollment with account-to-key binding; do not rely on TOFU as identity.
2. Add controlled key rotation and revocation, with audit history.
3. Authenticate relay devices and protect relay-to-backend traffic with HTTPS and short-lived credentials.
4. Add an authenticated end-to-end backend receipt and a sender acknowledgement path.
5. Add rate limits, replay policy, audit logs, monitoring, and abuse controls.
6. Review BLE pairing/bonding and an application-layer confidentiality protocol.
7. Add a production-specific network security configuration and verify certificate trust/rotation while keeping cleartext disabled in release builds.
8. Complete concurrency, persistence, device interoperability, and independent security testing.

This repository is an educational simulation only. Never use real payment credentials, real financial data, or real money with it.
