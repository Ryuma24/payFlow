package com.payflow.routing;

import java.util.UUID;
import lombok.Data;

@Data
public class PaymentVerificationResponse {

  private boolean verified;
  private UUID paymentId;
  private String providerReference;
  private String providerPaymentId;
  private String status;
  private String message;
}
