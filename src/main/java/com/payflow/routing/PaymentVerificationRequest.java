package com.payflow.routing;

import lombok.Data;

@Data
public class PaymentVerificationRequest {

  private String providerReference;
  private String providerPaymentId;
  private String signature;
  private String paymentLinkReferenceId;
  private String paymentLinkStatus;
}
