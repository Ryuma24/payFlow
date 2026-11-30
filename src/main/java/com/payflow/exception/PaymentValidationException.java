package com.payflow.exception;

public class PaymentValidationException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public PaymentValidationException(String message) {
    super(message);
  }

  public PaymentValidationException(String message, Throwable cause) {
    super(message, cause);
  }
}
