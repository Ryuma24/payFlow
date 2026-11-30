package com.payflow.service;

import com.payflow.dto.ClientRoutingPreference;
import com.payflow.entity.ProviderDetails;
import com.payflow.entity.ProviderPerformance;
import com.payflow.exception.PaymentValidationException;
import com.payflow.repository.PerformanceRepository;
import com.payflow.request.PaymentRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.stereotype.Service;

@Service
public class ProviderRankingService {

  private final PerformanceRepository performanceRepository;

  public ProviderRankingService(PerformanceRepository performanceRepository) {
    this.performanceRepository = performanceRepository;
  }

  public List<Long> rankProviders(PaymentRequest request, List<ProviderDetails> eligibleProviders) {
    if (request == null) {
      throw new PaymentValidationException("Payment request is required");
    }
    if (eligibleProviders == null || eligibleProviders.isEmpty()) {
      return List.of();
    }

    ClientRoutingPreference preference =
        request.getClientPreference() == null
            ? ClientRoutingPreference.balanced()
            : request.getClientPreference();
    validatePreferences(preference);

    List<Long> providerIds =
        eligibleProviders.stream().map(ProviderDetails::getProviderId).distinct().toList();
    List<ProviderPerformance> performances = performanceRepository.findByProviderIdIn(providerIds);
    if (performances == null || performances.isEmpty()) {
      return List.of();
    }

    Map<Long, BigDecimal> scores = scoreProviders(performances, preference);
    return scores.entrySet().stream()
        .sorted(
            (left, right) -> {
              int scoreOrder = right.getValue().compareTo(left.getValue());
              return scoreOrder != 0 ? scoreOrder : left.getKey().compareTo(right.getKey());
            })
        .map(Map.Entry::getKey)
        .toList();
  }

  private void validatePreferences(ClientRoutingPreference preference) {
    BigDecimal[] weights = {
      preference.getCost(),
      preference.getAvailability(),
      preference.getLatency(),
      preference.getRateOfSuccess()
    };
    BigDecimal total = BigDecimal.ZERO;

    for (BigDecimal weight : weights) {
      if (weight == null || weight.signum() < 0 || weight.compareTo(BigDecimal.valueOf(100)) > 0) {
        throw new PaymentValidationException("Routing weights must be between 0 and 100");
      }
      total = total.add(weight);
    }
    if (total.signum() == 0) {
      throw new PaymentValidationException(
          "At least one routing preference must have a positive weight");
    }
  }

  private Map<Long, BigDecimal> scoreProviders(
      List<ProviderPerformance> performances, ClientRoutingPreference preference) {
    Map<Long, BigDecimal> costs =
        normalize(performances, ProviderPerformance::getProcessingFees, false);
    Map<Long, BigDecimal> availability =
        normalize(performances, ProviderPerformance::getAvailability, true);
    Map<Long, BigDecimal> latency =
        normalize(performances, ProviderPerformance::getObservedLatency, false);
    Map<Long, BigDecimal> successRate =
        normalize(performances, ProviderPerformance::getSuccessRate, true);

    Map<Long, BigDecimal> scores = new HashMap<>();
    for (ProviderPerformance performance : performances) {
      Long providerId = performance.getProviderId();
      BigDecimal score =
          costs
              .get(providerId)
              .multiply(preference.getCost())
              .add(availability.get(providerId).multiply(preference.getAvailability()))
              .add(latency.get(providerId).multiply(preference.getLatency()))
              .add(successRate.get(providerId).multiply(preference.getRateOfSuccess()));
      scores.put(providerId, score);
    }
    return scores;
  }

  private Map<Long, BigDecimal> normalize(
      List<ProviderPerformance> performances,
      Function<ProviderPerformance, BigDecimal> metric,
      boolean higherIsBetter) {
    BigDecimal minimum = null;
    BigDecimal maximum = null;
    for (ProviderPerformance performance : performances) {
      BigDecimal value = metric.apply(performance);
      if (value == null) {
        throw new IllegalStateException(
            "Missing performance data for provider: " + performance.getProviderId());
      }
      minimum = minimum == null ? value : minimum.min(value);
      maximum = maximum == null ? value : maximum.max(value);
    }

    BigDecimal range = maximum.subtract(minimum);
    Map<Long, BigDecimal> normalized = new HashMap<>();
    for (ProviderPerformance performance : performances) {
      BigDecimal value = metric.apply(performance);
      BigDecimal score;
      if (range.signum() == 0) {
        score = BigDecimal.ONE;
      } else if (higherIsBetter) {
        score = value.subtract(minimum).divide(range, 4, RoundingMode.HALF_UP);
      } else {
        score = maximum.subtract(value).divide(range, 4, RoundingMode.HALF_UP);
      }
      normalized.put(performance.getProviderId(), score);
    }
    return normalized;
  }
}
