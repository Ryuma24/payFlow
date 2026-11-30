package com.payflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "provider_performance")
@Getter
@Setter
public class ProviderPerformance {

  @Id
  @Column(name = "provider_id")
  private Long providerId;

  @Column(name = "observed_latency", nullable = false, precision = 19, scale = 4)
  private BigDecimal observedLatency;

  @Column(name = "success_rate", nullable = false, precision = 10, scale = 6)
  private BigDecimal successRate;

  @Column(name = "history_score", precision = 10, scale = 6)
  private BigDecimal historyScore;

  @Column(nullable = false, precision = 10, scale = 6)
  private BigDecimal availability;

  @Column(name = "processing_fees", nullable = false, precision = 10, scale = 6)
  private BigDecimal processingFees;
}
