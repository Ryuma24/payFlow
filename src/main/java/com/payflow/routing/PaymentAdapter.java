package com.payflow.routing;

import com.payflow.domain.model.CurrencyCode;
import com.payflow.dto.PaymentResponse;
import com.payflow.exception.UnsupportedProviderOperationException;
import com.payflow.request.PaymentRequest;
import java.math.BigDecimal;

public interface PaymentAdapter {

  Long getId();

  String getName();

  PaymentResponse initiatePayment(PaymentRequest paymentRequest);

  default PaymentVerificationResponse verifyPayment(
      PaymentVerificationRequest request,
      BigDecimal expectedAmount,
      CurrencyCode expectedCurrency) {
    throw new UnsupportedProviderOperationException(
        "Payment verification is not implemented for this provider");
  }
}
