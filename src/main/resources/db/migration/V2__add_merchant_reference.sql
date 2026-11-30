ALTER TABLE payments
    ADD COLUMN IF NOT EXISTS merchant_reference VARCHAR(255);
