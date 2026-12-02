package com.offlinepayment.payment;

import jakarta.validation.Valid;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.UUID;

interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {}

@Service
class PaymentService {
    private final PaymentRepository repo;

    PaymentService(PaymentRepository repo) {
        this.repo = repo;
    }

    // Persist EXPIRED before returning HTTP 410. Other ResponseStatusExceptions
    // are thrown before any mutation or after a read-only comparison.
    @Transactional(noRollbackFor = ResponseStatusException.class)
    PaymentResponse create(PaymentRequest request, boolean relay) {
        validate(request);
        if (!IntentSignatureVerifier.verify(request)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid sender signature");
        }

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

    private void validate(PaymentRequest request) {
        if (request.senderId().equals(request.recipientId())
            || request.createdAt().isAfter(Instant.now().plusSeconds(60))
            || !request.expiresAt().isAfter(request.createdAt())
            || request.expiresAt().isAfter(request.createdAt().plusSeconds(86400))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid intent");
        }
    }

    private void assertSamePayload(PaymentEntity payment, PaymentRequest request) {
        if (!payment.senderId.equals(request.senderId())
            || !payment.recipientId.equals(request.recipientId())
            || payment.amount.compareTo(request.amount()) != 0
            || !payment.createdAt.equals(request.createdAt())
            || !payment.expiresAt.equals(request.expiresAt())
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
