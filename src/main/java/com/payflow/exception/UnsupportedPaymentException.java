package com.payflow.exception;

public class UnsupportedPaymentException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public UnsupportedPaymentException(String message) {
    super(message);
  }
}
