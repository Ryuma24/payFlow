package com.payflow.entity;

import com.payflow.domain.model.CurrencyCode;
import com.payflow.domain.model.PaymentMethod;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "payment_providers")
@Getter
@Setter
public class ProviderDetails {

  @Id
  @Column(name = "provider_id")
  private Long providerId;

  @Column(name = "provider_name", nullable = false)
  private String providerName;

  @Column(nullable = false)
  private boolean enabled;

  @Column(name = "min_amount", nullable = false, precision = 19, scale = 4)
  private BigDecimal minAmount;

  @Column(name = "max_amount", nullable = false, precision = 19, scale = 4)
  private BigDecimal maxAmount;

  @ElementCollection(fetch = FetchType.LAZY)
  @CollectionTable(name = "provider_currencies", joinColumns = @JoinColumn(name = "provider_id"))
  @Enumerated(EnumType.STRING)
  @Column(name = "currency", nullable = false, length = 3)
  private Set<CurrencyCode> supportedCurrencies = new HashSet<>();

  @ElementCollection(fetch = FetchType.LAZY)
  @CollectionTable(
      name = "provider_payment_methods",
      joinColumns = @JoinColumn(name = "provider_id"))
  @Enumerated(EnumType.STRING)
  @Column(name = "payment_method", nullable = false)
  private Set<PaymentMethod> supportedPaymentMethods = new HashSet<>();
}
