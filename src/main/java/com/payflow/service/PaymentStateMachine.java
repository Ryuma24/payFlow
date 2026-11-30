package com.payflow.service;

import com.payflow.domain.model.PaymentStatus;
import com.payflow.entity.PaymentRecord;
import com.payflow.exception.PaymentConflictException;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class PaymentStateMachine {

  private static final Map<PaymentStatus, Set<PaymentStatus>> TRANSITIONS = transitions();

  public void transition(PaymentRecord payment, PaymentStatus nextStatus) {
    PaymentStatus currentStatus = payment.getStatus();
    if (currentStatus == null) {
      if (nextStatus == PaymentStatus.CREATED) {
        payment.setStatus(nextStatus);
        return;
      }
      throw new PaymentConflictException("A payment must start in CREATED state");
    }
    if (currentStatus == nextStatus) {
      return;
    }
    if (!TRANSITIONS.getOrDefault(currentStatus, Set.of()).contains(nextStatus)) {
      throw new PaymentConflictException(
          "Invalid payment state transition: " + currentStatus + " -> " + nextStatus);
    }
    payment.setStatus(nextStatus);
  }

  private static Map<PaymentStatus, Set<PaymentStatus>> transitions() {
    Map<PaymentStatus, Set<PaymentStatus>> transitions = new EnumMap<>(PaymentStatus.class);
    transitions.put(
        PaymentStatus.CREATED, EnumSet.of(PaymentStatus.PROCESSING, PaymentStatus.FAILED));
    transitions.put(
        PaymentStatus.PROCESSING,
        EnumSet.of(
            PaymentStatus.PENDING,
            PaymentStatus.SUCCESS,
            PaymentStatus.FAILED,
            PaymentStatus.CANCELLED,
            PaymentStatus.UNKNOWN));
    transitions.put(
        PaymentStatus.PENDING,
        EnumSet.of(
            PaymentStatus.PROCESSING,
            PaymentStatus.SUCCESS,
            PaymentStatus.FAILED,
            PaymentStatus.CANCELLED,
            PaymentStatus.UNKNOWN));
    transitions.put(
        PaymentStatus.UNKNOWN,
        EnumSet.of(
            PaymentStatus.PROCESSING,
            PaymentStatus.PENDING,
            PaymentStatus.SUCCESS,
            PaymentStatus.FAILED,
            PaymentStatus.CANCELLED));
    return Map.copyOf(transitions);
  }
}
