CREATE TABLE sender_signing_keys (
    sender_id VARCHAR(80) PRIMARY KEY,
    signer_public_key VARCHAR(512) NOT NULL,
    registered_at TIMESTAMP(6) WITH TIME ZONE NOT NULL
);
