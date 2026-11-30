package com.payflow.dto;

import java.util.UUID;
import lombok.Data;

@Data
public class PaymentResponse {

  private UUID paymentId;
  private Long providerId;
  private String providerReference;
  private String merchantReference;
  private String status;
  private String message;
  private String redirectUrl;
}
