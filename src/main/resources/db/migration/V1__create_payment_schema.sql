CREATE TABLE IF NOT EXISTS payment_providers (
    provider_id BIGINT PRIMARY KEY,
    provider_name VARCHAR(255) NOT NULL,
    enabled BOOLEAN NOT NULL,
    min_amount NUMERIC(19, 4) NOT NULL,
    max_amount NUMERIC(19, 4) NOT NULL
);

CREATE TABLE IF NOT EXISTS provider_currencies (
    provider_id BIGINT NOT NULL REFERENCES payment_providers (provider_id),
    currency VARCHAR(3) NOT NULL,
    PRIMARY KEY (provider_id, currency)
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_provider_currencies_provider_currency
    ON provider_currencies (provider_id, currency);
ALTER TABLE provider_currencies
    ALTER COLUMN currency TYPE VARCHAR(3);

CREATE TABLE IF NOT EXISTS provider_payment_methods (
    provider_id BIGINT NOT NULL REFERENCES payment_providers (provider_id),
    payment_method VARCHAR(255) NOT NULL,
    PRIMARY KEY (provider_id, payment_method)
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_provider_payment_methods_provider_method
    ON provider_payment_methods (provider_id, payment_method);

CREATE TABLE IF NOT EXISTS provider_performance (
    provider_id BIGINT PRIMARY KEY REFERENCES payment_providers (provider_id),
    observed_latency NUMERIC(19, 4) NOT NULL,
    success_rate NUMERIC(10, 6) NOT NULL,
    history_score NUMERIC(10, 6),
    availability NUMERIC(10, 6) NOT NULL,
    processing_fees NUMERIC(10, 6) NOT NULL
);

CREATE TABLE IF NOT EXISTS payments (
    id UUID PRIMARY KEY,
    provider_id BIGINT NOT NULL REFERENCES payment_providers (provider_id),
    provider_reference VARCHAR(255) NOT NULL,
    provider_payment_id VARCHAR(255),
    amount NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    payment_method VARCHAR(255),
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_payments_provider_reference
    ON payments (provider_id, provider_reference);
