ALTER TABLE payments ALTER COLUMN provider_id DROP NOT NULL;
ALTER TABLE payments ALTER COLUMN provider_reference DROP NOT NULL;
ALTER TABLE payments ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(255);
ALTER TABLE payments ADD COLUMN IF NOT EXISTS request_fingerprint VARCHAR(64);
ALTER TABLE payments ADD COLUMN IF NOT EXISTS redirect_url TEXT;
ALTER TABLE payments ADD COLUMN IF NOT EXISTS status_message VARCHAR(500);
ALTER TABLE payments ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

UPDATE payments SET status = 'PENDING' WHERE status = 'CREATED';
UPDATE payments SET status = 'SUCCESS' WHERE status = 'SUCCEEDED';

CREATE UNIQUE INDEX IF NOT EXISTS uk_payments_idempotency_key
    ON payments (idempotency_key);
