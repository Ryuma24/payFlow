package com.payflow.dto;

import com.payflow.domain.model.CurrencyCode;
import com.payflow.domain.model.PaymentMethod;
import com.payflow.domain.model.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentStatusResponse(
    UUID paymentId,
    Long providerId,
    String providerReference,
    String providerPaymentId,
    BigDecimal amount,
    CurrencyCode currency,
    PaymentMethod paymentMethod,
    PaymentStatus status,
    Instant createdAt,
    Instant updatedAt) {}
