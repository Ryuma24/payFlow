package com.payflow.service;

import com.payflow.dto.PaymentResponse;
import com.payflow.entity.ProviderDetails;
import com.payflow.exception.PaymentProviderException;
import com.payflow.exception.PaymentRoutingException;
import com.payflow.exception.UnsupportedPaymentException;
import com.payflow.request.PaymentRequest;
import com.payflow.routing.PaymentAdapter;
import com.payflow.routing.PaymentBeansFactory;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PaymentsRoutingService {

  private final ProviderEligibilityService eligibilityService;
  private final ProviderRankingService rankingService;
  private final PaymentBeansFactory paymentBeansFactory;

  public PaymentsRoutingService(
      ProviderEligibilityService eligibilityService,
      ProviderRankingService rankingService,
      PaymentBeansFactory paymentBeansFactory) {
    this.eligibilityService = eligibilityService;
    this.rankingService = rankingService;
    this.paymentBeansFactory = paymentBeansFactory;
  }

  public PaymentResponse routeToAdapter(PaymentRequest request) {
    List<ProviderDetails> eligibleProviders = eligibilityService.findEligibleProviders(request);
    if (eligibleProviders.isEmpty()) {
      throw new UnsupportedPaymentException("No payment provider supports this payment request");
    }

    List<Long> rankedProviderIds = rankingService.rankProviders(request, eligibleProviders);
    if (rankedProviderIds.isEmpty()) {
      throw new PaymentRoutingException("No payment providers have routing performance data");
    }

    PaymentProviderException lastFailure = null;
    for (Long providerId : rankedProviderIds) {
      PaymentAdapter adapter = paymentBeansFactory.getPaymentAdapter(providerId);
      try {
        return adapter.initiatePayment(request);
      } catch (PaymentProviderException exception) {
        lastFailure = exception;
        if (!exception.isFailoverSafe()) {
          throw exception;
        }
      }
    }

    throw new PaymentRoutingException("All ranked payment providers are unavailable", lastFailure);
  }
}
