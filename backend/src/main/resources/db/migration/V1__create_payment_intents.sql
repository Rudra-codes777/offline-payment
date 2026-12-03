CREATE TABLE payment_intents (
    id UUID PRIMARY KEY,
    sender_id VARCHAR(80) NOT NULL,
    recipient_id VARCHAR(80) NOT NULL,
    amount NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    status VARCHAR(24) NOT NULL,
    signer_public_key VARCHAR(512) NOT NULL,
    signature VARCHAR(256) NOT NULL,
    CONSTRAINT chk_payment_distinct_parties CHECK (sender_id <> recipient_id),
    CONSTRAINT chk_payment_expiry CHECK (expires_at > created_at),
    CONSTRAINT chk_payment_status CHECK (status IN ('PENDING_RELAY', 'ACCEPTED', 'EXPIRED'))
);

CREATE INDEX idx_payment_intents_sender ON payment_intents(sender_id);
CREATE INDEX idx_payment_intents_expiry ON payment_intents(expires_at);
