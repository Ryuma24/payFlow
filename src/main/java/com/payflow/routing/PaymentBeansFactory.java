package com.payflow.routing;

import com.payflow.exception.PaymentNotFoundException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class PaymentBeansFactory {

  private final Map<Long, PaymentAdapter> adaptersById;

  public PaymentBeansFactory(List<PaymentAdapter> adapters) {
    Map<Long, PaymentAdapter> registeredAdapters = new HashMap<>();
    for (PaymentAdapter adapter : adapters) {
      PaymentAdapter previous = registeredAdapters.putIfAbsent(adapter.getId(), adapter);
      if (previous != null) {
        throw new IllegalStateException("Duplicate payment adapter ID: " + adapter.getId());
      }
    }
    this.adaptersById = Map.copyOf(registeredAdapters);
  }

  public PaymentAdapter getPaymentAdapter(Long providerId) {
    PaymentAdapter adapter = adaptersById.get(providerId);
    if (adapter == null) {
      throw new PaymentNotFoundException("No payment provider configured for ID: " + providerId);
    }
    return adapter;
  }

  public List<PaymentAdapter> getPaymentAdapters() {
    return adaptersById.values().stream()
        .sorted(Comparator.comparing(PaymentAdapter::getId))
        .toList();
  }
}
