package com.offlinepayment.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * First-use public-key pin for a sender ID. This prevents silent key changes,
 * but does not authenticate the original owner of the sender ID.
 */
@Entity
@Table(name = "sender_signing_keys")
class SenderKeyEntity {
    @Id
    @Column(nullable = false, length = 80)
    String senderId;

    @Column(nullable = false, length = 512)
    String signerPublicKey;

    @Column(nullable = false)
    Instant registeredAt;

    protected SenderKeyEntity() {}

    SenderKeyEntity(String senderId, String signerPublicKey, Instant registeredAt) {
        this.senderId = senderId;
        this.signerPublicKey = signerPublicKey;
        this.registeredAt = registeredAt;
    }
}
