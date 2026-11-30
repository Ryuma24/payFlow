package com.payflow.service;

import com.payflow.entity.ProviderDetails;
import com.payflow.exception.PaymentValidationException;
import com.payflow.repository.ProviderRepository;
import com.payflow.request.PaymentRequest;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ProviderEligibilityService {

  private final ProviderRepository providerRepository;

  public ProviderEligibilityService(ProviderRepository providerRepository) {
    this.providerRepository = providerRepository;
  }

  public List<ProviderDetails> findEligibleProviders(PaymentRequest request) {
    if (request == null
        || request.getAmount() == null
        || request.getCurrency() == null
        || request.getPaymentMethod() == null) {
      throw new PaymentValidationException("Amount, currency, and payment method are required");
    }
    if (request.getAmount().signum() <= 0) {
      throw new PaymentValidationException("Payment amount must be greater than zero");
    }

    return providerRepository.findEligibleProviders(
        request.getAmount(), request.getCurrency(), request.getPaymentMethod());
  }
}
