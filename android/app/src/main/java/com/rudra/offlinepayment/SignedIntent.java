package com.rudra.offlinepayment;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import org.json.JSONObject;

final class SignedIntent {
    private static final String STORE = "AndroidKeyStore";
    private static final String ALIAS = "offline_payment_sender_signing_v1";

    private SignedIntent() {}

    private static KeyStore loadStore() throws Exception {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC, STORE);
            generator.initialize(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false)
                .build());
            generator.generateKeyPair();
        }
        return store;
    }

    /**
     * Default sender ID is derived from this device's signing public key.
     * This avoids multiple devices accidentally claiming the same demo ID.
     */
    static String defaultSenderId() throws Exception {
        PublicKey publicKey = loadStore().getCertificate(ALIAS).getPublicKey();
        byte[] fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(publicKey.getEncoded());
        String shortFingerprint = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(fingerprint).substring(0, 16);
        return "sender-" + shortFingerprint;
    }

    static JSONObject create(String id, String sender, String recipient,
                             String amount, String created, String expires) throws Exception {
        KeyStore store = loadStore();
        PublicKey publicKey = store.getCertificate(ALIAS).getPublicKey();
        PrivateKey privateKey = (PrivateKey) store.getKey(ALIAS, null);

        String canonical = id + "\n" + sender + "\n" + recipient + "\n" + amount
            + "\n" + created + "\n" + expires;
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(privateKey);
        signer.update(canonical.getBytes(StandardCharsets.UTF_8));

        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("senderId", sender);
        json.put("recipientId", recipient);
        json.put("amount", amount);
        json.put("createdAt", created);
        json.put("expiresAt", expires);
        json.put("signerPublicKey", Base64.getEncoder().encodeToString(publicKey.getEncoded()));
        json.put("signature", Base64.getEncoder().encodeToString(signer.sign()));
        return json;
    }
}
