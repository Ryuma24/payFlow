package com.payflow.service;

import com.payflow.exception.PaymentProviderException;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ProviderCircuitBreaker {

  private final int failureThreshold;
  private final long openDurationMillis;
  private final ConcurrentMap<Long, Circuit> circuits = new ConcurrentHashMap<>();

  public ProviderCircuitBreaker(
      @Value("${payflow.routing.circuit-breaker.failure-threshold:3}") int failureThreshold,
      @Value("${payflow.routing.circuit-breaker.open-duration:PT30S}") Duration openDuration) {
    if (failureThreshold < 1 || openDuration.isNegative() || openDuration.isZero()) {
      throw new IllegalArgumentException("Invalid provider circuit-breaker configuration");
    }
    this.failureThreshold = failureThreshold;
    this.openDurationMillis = openDuration.toMillis();
  }

  public <T> T execute(Long providerId, Supplier<T> operation) {
    Circuit circuit = circuits.computeIfAbsent(providerId, ignored -> new Circuit());
    if (!circuit.acquire(System.currentTimeMillis(), openDurationMillis)) {
      throw new PaymentProviderException(
          "Provider circuit breaker is open for provider " + providerId, true);
    }

    try {
      T result = operation.get();
      circuit.recordSuccess();
      return result;
    } catch (PaymentProviderException exception) {
      circuit.recordFailure(failureThreshold);
      throw exception;
    } catch (RuntimeException exception) {
      circuit.recordNeutralResult();
      throw exception;
    }
  }

  private static final class Circuit {
    private State state = State.CLOSED;
    private int consecutiveFailures;
    private long openedAtMillis;
    private boolean halfOpenProbeInFlight;

    synchronized boolean acquire(long now, long openDurationMillis) {
      if (state == State.OPEN) {
        if (now - openedAtMillis < openDurationMillis) {
          return false;
        }
        state = State.HALF_OPEN;
        halfOpenProbeInFlight = false;
      }
      if (state == State.HALF_OPEN) {
        if (halfOpenProbeInFlight) {
          return false;
        }
        halfOpenProbeInFlight = true;
      }
      return true;
    }

    synchronized void recordSuccess() {
      if (state == State.OPEN) {
        return;
      }
      state = State.CLOSED;
      consecutiveFailures = 0;
      halfOpenProbeInFlight = false;
    }

    synchronized void recordFailure(int threshold) {
      halfOpenProbeInFlight = false;
      if (state == State.HALF_OPEN || ++consecutiveFailures >= threshold) {
        state = State.OPEN;
        openedAtMillis = System.currentTimeMillis();
      }
    }

    synchronized void recordNeutralResult() {
      if (state == State.HALF_OPEN) {
        state = State.OPEN;
        openedAtMillis = System.currentTimeMillis();
        halfOpenProbeInFlight = false;
      }
    }
  }

  private enum State {
    CLOSED,
    OPEN,
    HALF_OPEN
  }
}
