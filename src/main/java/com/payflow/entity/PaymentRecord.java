package com.payflow.entity;

import com.payflow.domain.model.CurrencyCode;
import com.payflow.domain.model.PaymentMethod;
import com.payflow.domain.model.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(
    name = "payments",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_payments_provider_reference",
          columnNames = {"provider_id", "provider_reference"}),
      @UniqueConstraint(name = "uk_payments_idempotency_key", columnNames = "idempotency_key")
    })
@Getter
@Setter
public class PaymentRecord {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "provider_id")
  private Long providerId;

  @Column(name = "provider_reference")
  private String providerReference;

  @Column(name = "merchant_reference")
  private String merchantReference;

  @Column(name = "idempotency_key", length = 255)
  private String idempotencyKey;

  @Column(name = "request_fingerprint", length = 64)
  private String requestFingerprint;

  @Column(name = "redirect_url", columnDefinition = "TEXT")
  private String redirectUrl;

  @Column(name = "status_message", length = 500)
  private String statusMessage;

  @Column(name = "provider_payment_id")
  private String providerPaymentId;

  @Column(nullable = false, precision = 19, scale = 4)
  private BigDecimal amount;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 3)
  private CurrencyCode currency;

  @Enumerated(EnumType.STRING)
  @Column(name = "payment_method")
  private PaymentMethod paymentMethod;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private PaymentStatus status;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(name = "version", nullable = false)
  private long version;

  @PrePersist
  void beforeInsert() {
    Instant now = Instant.now();
    createdAt = now;
    updatedAt = now;
  }

  @PreUpdate
  void beforeUpdate() {
    updatedAt = Instant.now();
  }
}
