package com.payflow.exception;

public class PaymentProviderException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final boolean failoverSafe;

  public PaymentProviderException(String message, boolean failoverSafe) {
    super(message);
    this.failoverSafe = failoverSafe;
  }

  public PaymentProviderException(String message, Throwable cause, boolean failoverSafe) {
    super(message, cause);
    this.failoverSafe = failoverSafe;
  }

  public boolean isFailoverSafe() {
    return failoverSafe;
  }
}
