package com.offlinepayment.payment;

import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {}

interface SenderKeyRepository extends JpaRepository<SenderKeyEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select k from SenderKeyEntity k where k.senderId = :senderId")
    Optional<SenderKeyEntity> findBySenderIdForUpdate(@Param("senderId") String senderId);
}

@Service
class PaymentService {
    private final PaymentWriteService writer;

    PaymentService(PaymentWriteService writer) {
        this.writer = writer;
    }

    PaymentResponse create(PaymentRequest request, boolean relay) {
        try {
            return writer.create(request, relay);
        } catch (DataIntegrityViolationException concurrentInsert) {
            // A concurrent request may have inserted this intent or sender key first.
            return writer.create(request, relay);
        }
    }

    PaymentResponse get(UUID id) {
        return writer.get(id);
    }
}

@Service
class PaymentWriteService {
    private final PaymentRepository repo;
    private final SenderKeyRepository senderKeys;

    PaymentWriteService(PaymentRepository repo, SenderKeyRepository senderKeys) {
        this.repo = repo;
        this.senderKeys = senderKeys;
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    PaymentResponse create(PaymentRequest request, boolean relay) {
        validate(request);
        if (!IntentSignatureVerifier.verify(request)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid sender signature");
        }
        verifyAndPinSenderKey(request);

        PaymentEntity payment = repo.findById(request.id()).orElse(null);
        if (payment != null) {
            assertSamePayload(payment, request);
            if (payment.status == PaymentStatus.ACCEPTED) {
                return payment.response();
            }
        } else {
            payment = new PaymentEntity(request, PaymentStatus.PENDING_RELAY);
        }

        if (relay) {
            if (!payment.expiresAt.isAfter(Instant.now())) {
                payment.status = PaymentStatus.EXPIRED;
                repo.saveAndFlush(payment);
                throw new ResponseStatusException(HttpStatus.GONE, "Intent expired");
            }
            payment.status = PaymentStatus.ACCEPTED;
        }

        return repo.save(payment).response();
    }

    @Transactional(readOnly = true)
    PaymentResponse get(UUID id) {
        return repo.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND))
            .response();
    }

    /*
     * First valid signature pins a senderId to one public key. This is TOFU,
     * not proof that the first claimant owns the senderId.
     */
    private void verifyAndPinSenderKey(PaymentRequest request) {
        SenderKeyEntity registered = senderKeys.findBySenderIdForUpdate(request.senderId())
            .orElse(null);
        if (registered == null) {
            senderKeys.saveAndFlush(new SenderKeyEntity(
                request.senderId(), request.signerPublicKey(), Instant.now()));
        } else if (!registered.signerPublicKey.equals(request.signerPublicKey())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                "Sender signing key does not match the key pinned for this sender ID");
        }
    }

    private void validate(PaymentRequest request) {
        if (request.senderId().equals(request.recipientId())
            || request.createdAt().isAfter(Instant.now().plusSeconds(60))
            || !request.expiresAt().isAfter(request.createdAt())
            || request.expiresAt().isAfter(request.createdAt().plusSeconds(86400))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid intent");
        }
    }

    /*
     * The signature is verified against the exact canonical request before this
     * comparison. Matching key + signature therefore proves that all signed
     * fields match, without comparing timestamps after database precision loss.
     */
    private void assertSamePayload(PaymentEntity payment, PaymentRequest request) {
        if (!payment.senderId.equals(request.senderId())
            || !payment.signerPublicKey.equals(request.signerPublicKey())
            || !payment.signature.equals(request.signature())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Intent ID reused with different payload");
        }
    }
}

@RestController
@RequestMapping("/api/v1/payments")
class PaymentController {
    private final PaymentService service;

    PaymentController(PaymentService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PaymentResponse create(@Valid @RequestBody PaymentRequest request) {
        return service.create(request, false);
    }

    @PostMapping("/relay")
    PaymentResponse relay(@Valid @RequestBody PaymentRequest request) {
        return service.create(request, true);
    }

    @GetMapping("/{id}")
    PaymentResponse get(@PathVariable UUID id) {
        return service.get(id);
    }
}
