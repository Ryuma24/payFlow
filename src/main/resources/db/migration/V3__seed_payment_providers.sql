INSERT INTO payment_providers
    (provider_id, provider_name, enabled, min_amount, max_amount)
VALUES
    (101, 'PayPal', TRUE, 0.01, 1000000.00),
    (102, 'Razorpay', TRUE, 0.01, 1000000.00)
ON CONFLICT (provider_id) DO UPDATE SET
    provider_name = EXCLUDED.provider_name,
    enabled = EXCLUDED.enabled,
    min_amount = EXCLUDED.min_amount,
    max_amount = EXCLUDED.max_amount;

INSERT INTO provider_currencies (provider_id, currency)
VALUES
    (101, 'USD'), (101, 'EUR'), (101, 'GBP'),
    (102, 'INR'), (102, 'USD'), (102, 'EUR'), (102, 'GBP')
ON CONFLICT (provider_id, currency) DO NOTHING;

INSERT INTO provider_payment_methods (provider_id, payment_method)
VALUES
    (101, 'CREDIT_CARD'), (101, 'DEBIT_CARD'), (101, 'DIGITAL_WALLET'),
    (102, 'CREDIT_CARD'), (102, 'DEBIT_CARD'), (102, 'UPI'),
    (102, 'NET_BANKING'), (102, 'BANK_TRANSFER'),
    (102, 'DIGITAL_WALLET'), (102, 'BUY_NOW_PAY_LATER')
ON CONFLICT (provider_id, payment_method) DO NOTHING;

INSERT INTO provider_performance
    (provider_id, observed_latency, success_rate, history_score, availability, processing_fees)
VALUES
    (101, 250.0, 0.960000, 0.960000, 0.990000, 2.900000),
    (102, 210.0, 0.970000, 0.970000, 0.995000, 2.000000)
ON CONFLICT (provider_id) DO UPDATE SET
    observed_latency = EXCLUDED.observed_latency,
    success_rate = EXCLUDED.success_rate,
    history_score = EXCLUDED.history_score,
    availability = EXCLUDED.availability,
    processing_fees = EXCLUDED.processing_fees;
