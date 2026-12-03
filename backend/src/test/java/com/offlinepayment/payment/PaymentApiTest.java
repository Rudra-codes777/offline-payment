package com.offlinepayment.payment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentApiTest {
    @Autowired
    MockMvc mvc;

    private KeyPair keys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(256);
        return generator.generateKeyPair();
    }

    private String bodyAs(String sender, String id, String amount, KeyPair pair,
                          Instant createdAt, Instant expiresAt) throws Exception {
        String recipient = "bob";
        String created = createdAt.toString();
        String expires = expiresAt.toString();
        String canonical = id + "\n" + sender + "\n" + recipient + "\n" + amount
            + "\n" + created + "\n" + expires;

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(pair.getPrivate());
        signer.update(canonical.getBytes(StandardCharsets.UTF_8));

        return "{\"id\":\"" + id + "\",\"senderId\":\"" + sender
            + "\",\"recipientId\":\"" + recipient + "\",\"amount\":\"" + amount
            + "\",\"createdAt\":\"" + created + "\",\"expiresAt\":\"" + expires
            + "\",\"signerPublicKey\":\"" + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded())
            + "\",\"signature\":\"" + Base64.getEncoder().encodeToString(signer.sign()) + "\"}";
    }

    private String validBody(String id, String amount, KeyPair pair, Instant now) throws Exception {
        byte[] fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(pair.getPublic().getEncoded());
        String sender = "sender-" +
            Base64.getUrlEncoder().withoutPadding().encodeToString(fingerprint).substring(0, 16);
        return bodyAs(sender, id, amount, pair, now, now.plusSeconds(3600));
    }

    @Test
    void relayAcceptsAndIsIdempotent() throws Exception {
        String id = UUID.randomUUID().toString();
        String json = validBody(id, "10.25", keys(), Instant.now());

        mvc.perform(post("/api/v1/payments/relay")
                .contentType(MediaType.APPLICATION_JSON).content(json))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACCEPTED"));

        mvc.perform(post("/api/v1/payments/relay")
                .contentType(MediaType.APPLICATION_JSON).content(json))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(id));
    }

    @Test
    void concurrentIdenticalRetriesRemainIdempotent() throws Exception {
        String json = validBody(UUID.randomUUID().toString(), "12.50", keys(), Instant.now());

        mvc.perform(post("/api/v1/payments/relay")
                .contentType(MediaType.APPLICATION_JSON).content(json))
            .andExpect(status().isOk());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> retry = () -> mvc.perform(post("/api/v1/payments/relay")
                    .contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn().getResponse().getStatus();

            Future<Integer> first = pool.submit(retry);
            Future<Integer> second = pool.submit(retry);
            assertEquals(200, first.get(10, TimeUnit.SECONDS));
            assertEquals(200, second.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsSameIdWithDifferentPayload() throws Exception {
        String id = UUID.randomUUID().toString();
        KeyPair pair = keys();
        Instant now = Instant.now();

        mvc.perform(post("/api/v1/payments/relay")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody(id, "10.25", pair, now)))
            .andExpect(status().isOk());

        mvc.perform(post("/api/v1/payments/relay")
                .contentType(MediaType.APPLICATION_JSON)
                .content(validBody(id, "99.00", pair, now)))
            .andExpect(status().isConflict());
    }

    @Test
    void rejectsSenderKeyReplacement() throws Exception {
        String sender = "key-pinning-" + UUID.randomUUID();
        Instant now = Instant.now();

        mvc.perform(post("/api/v1/payments/relay")
                .contentType(MediaType.APPLICATION_JSON)
                .content(bodyAs(sender, UUID.randomUUID().toString(), "10.25",
                    keys(), now, now.plusSeconds(3600))))
            .andExpect(status().isOk());

        mvc.perform(post("/api/v1/payments/relay")
                .contentType(MediaType.APPLICATION_JSON)
                .content(bodyAs(sender, UUID.randomUUID().toString(), "10.25",
                    keys(), now.plusSeconds(1), now.plusSeconds(3601))))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsTamperedSignature() throws Exception {
        String json = validBody(UUID.randomUUID().toString(), "10.25", keys(), Instant.now())
            .replace("\"10.25\"", "\"90.00\"");

        mvc.perform(post("/api/v1/payments/relay")
                .contentType(MediaType.APPLICATION_JSON).content(json))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredRelayIntentIsPersistedAsExpired() throws Exception {
        String id = UUID.randomUUID().toString();
        Instant created = Instant.now().minusSeconds(7200);
        String json = bodyAs("expired-" + UUID.randomUUID(), id, "10.25",
            keys(), created, created.plusSeconds(3600));

        mvc.perform(post("/api/v1/payments/relay")
                .contentType(MediaType.APPLICATION_JSON).content(json))
            .andExpect(status().isGone());

        mvc.perform(get("/api/v1/payments/{id}", id))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("EXPIRED"));
    }
}
