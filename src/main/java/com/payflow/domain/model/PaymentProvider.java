package com.payflow.domain.model;

public enum PaymentProvider {
  PAYPAL(101L, "PayPal"),
  RAZORPAY(102L, "Razorpay");

  private final Long id;
  private final String displayName;

  PaymentProvider(Long id, String displayName) {
    this.id = id;
    this.displayName = displayName;
  }

  public Long getId() {
    return id;
  }

  public String getDisplayName() {
    return displayName;
  }
}
