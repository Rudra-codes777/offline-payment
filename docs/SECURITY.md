# Security assessment — educational prototype

## Implemented integrity control

The sender creates a P-256 ECDSA key pair in Android Keystore. Each intent is signed with `SHA256withECDSA` over this canonical UTF-8 message:

```text
id
senderId
recipientId
amount
createdAt
expiresAt
```

The public key and signature travel with the intent. The backend verifies the signature before accepting or storing the intent. Altering a signed field without a matching private key causes verification to fail. On supported devices, the private key is held by Android Keystore and is not exported by this application.

## Critical trust limitation

The public key is self-presented inside the intent. The backend verifies possession of the corresponding private key, but does **not** prove that the key belongs to the claimed `senderId`. A client can generate its own key pair and submit a request claiming another sender ID.

There is currently no authenticated enrollment flow, server-side public-key registry, account-to-key binding, device revocation, or key rotation. Do not describe the current signature check as sender authentication.

## Transport and relay limitations

- The sample Android manifests allow cleartext HTTP to support a local LAN demo. Use HTTPS for any non-local deployment and do not expose this API publicly.
- The BLE characteristic is writable without an application-layer encryption protocol. A signature detects payload modification but does not provide confidentiality.
- The relay endpoint has no authentication or device authorization.
- The relay acknowledges the BLE GATT write before backend forwarding finishes. BLE acknowledgement is not proof of backend acceptance.
- The relay has no durable outbox, retry scheduler, or end-to-end receipt path to the sender.
- The sender queue is stored in SharedPreferences rather than a transactional local database.

## Required work before any real sensitive use

1. Add authenticated sender enrollment and bind registered public keys to authenticated sender accounts. Reject unregistered, revoked, or mismatched keys.
2. Define key rotation and revocation; consider Android hardware-backed key attestation only as one input to a reviewed enrollment protocol.
3. Authenticate relay devices and protect relay-to-backend traffic with HTTPS and short-lived credentials.
4. Add a durable relay outbox, retry/backoff policy, idempotent delivery, and an authenticated end-to-end backend receipt.
5. Define replay/expiry policy and rate limits; add audit logs and monitoring.
6. Review BLE pairing/bonding and an application-layer confidentiality protocol. Do not assume a signature encrypts data.
7. Remove development-only cleartext networking and H2 console access from deployed builds.
8. Complete security testing and obtain an independent review.

This repository is an educational simulation only. Never use real payment credentials, real financial data, or real money with it.