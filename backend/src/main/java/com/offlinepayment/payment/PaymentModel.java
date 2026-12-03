package com.offlinepayment.payment;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_intents")
class PaymentEntity {
    @Id
    UUID id;

    @Column(nullable = false, length = 80)
    String senderId;

    @Column(nullable = false, length = 80)
    String recipientId;

    @Column(nullable = false, precision = 12, scale = 2)
    BigDecimal amount;

    @Column(nullable = false)
    Instant createdAt;

    @Column(nullable = false)
    Instant expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    PaymentStatus status;

    @Column(nullable = false, length = 512)
    String signerPublicKey;

    @Column(nullable = false, length = 256)
    String signature;

    protected PaymentEntity() {}

    PaymentEntity(PaymentRequest request, PaymentStatus status) {
        id = request.id();
        senderId = request.senderId();
        recipientId = request.recipientId();
        amount = request.amount();
        createdAt = request.createdAt();
        expiresAt = request.expiresAt();
        this.status = status;
        signerPublicKey = request.signerPublicKey();
        signature = request.signature();
    }

    PaymentResponse response() {
        return new PaymentResponse(id, senderId, recipientId, amount, createdAt, expiresAt, status);
    }
}

enum PaymentStatus {
    PENDING_RELAY,
    ACCEPTED,
    EXPIRED
}

record PaymentRequest(
    @NotNull UUID id,
    @NotBlank @Size(max = 80) String senderId,
    @NotBlank @Size(max = 80) String recipientId,
    @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
    @NotNull Instant createdAt,
    @NotNull Instant expiresAt,
    @NotBlank @Size(max = 512) String signerPublicKey,
    @NotBlank @Size(max = 256) String signature
) {}

record PaymentResponse(
    UUID id,
    String senderId,
    String recipientId,
    BigDecimal amount,
    Instant createdAt,
    Instant expiresAt,
    PaymentStatus status
) {}
