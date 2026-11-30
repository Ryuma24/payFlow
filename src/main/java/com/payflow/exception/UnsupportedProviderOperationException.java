package com.payflow.exception;

public class UnsupportedProviderOperationException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public UnsupportedProviderOperationException(String message) {
    super(message);
  }
}
