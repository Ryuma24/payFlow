package com.payflow.exception;

public class PaymentRoutingException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public PaymentRoutingException(String message) {
    super(message);
  }

  public PaymentRoutingException(String message, Throwable cause) {
    super(message, cause);
  }
}
