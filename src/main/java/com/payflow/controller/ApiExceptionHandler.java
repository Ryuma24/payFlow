package com.payflow.controller;

import com.payflow.exception.PaymentConflictException;
import com.payflow.exception.PaymentNotFoundException;
import com.payflow.exception.PaymentProviderException;
import com.payflow.exception.PaymentRoutingException;
import com.payflow.exception.PaymentValidationException;
import com.payflow.exception.UnsupportedPaymentException;
import com.payflow.exception.UnsupportedProviderOperationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiExceptionHandler {

  private static final Logger logger = LoggerFactory.getLogger(ApiExceptionHandler.class);

  @ExceptionHandler(PaymentValidationException.class)
  public ResponseEntity<ApiError> handleValidation(
      PaymentValidationException exception, HttpServletRequest request) {
    return error(
        HttpStatus.BAD_REQUEST, "PAYMENT_VALIDATION_FAILED", exception.getMessage(), request);
  }

  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    ConstraintViolationException.class,
    MethodArgumentTypeMismatchException.class,
    MissingServletRequestParameterException.class,
    MissingRequestHeaderException.class,
    HttpMessageNotReadableException.class,
    IllegalArgumentException.class
  })
  public ResponseEntity<ApiError> handleBadRequest(
      Exception exception, HttpServletRequest request) {
    String message =
        exception instanceof MethodArgumentNotValidException invalid
            ? describeFieldErrors(invalid.getFieldErrors())
            : exception.getMessage();
    return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message, request);
  }

  @ExceptionHandler(PaymentNotFoundException.class)
  public ResponseEntity<ApiError> handleNotFound(
      PaymentNotFoundException exception, HttpServletRequest request) {
    return error(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", exception.getMessage(), request);
  }

  @ExceptionHandler(PaymentConflictException.class)
  public ResponseEntity<ApiError> handleConflict(
      PaymentConflictException exception, HttpServletRequest request) {
    return error(HttpStatus.CONFLICT, "PAYMENT_STATE_CONFLICT", exception.getMessage(), request);
  }

  @ExceptionHandler(UnsupportedProviderOperationException.class)
  public ResponseEntity<ApiError> handleUnsupportedOperation(
      UnsupportedProviderOperationException exception, HttpServletRequest request) {
    return error(
        HttpStatus.NOT_IMPLEMENTED,
        "PROVIDER_OPERATION_UNSUPPORTED",
        exception.getMessage(),
        request);
  }

  @ExceptionHandler(PaymentProviderException.class)
  public ResponseEntity<ApiError> handleProviderFailure(
      PaymentProviderException exception, HttpServletRequest request) {
    HttpStatus status =
        exception.isFailoverSafe() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY;
    String code =
        exception.isFailoverSafe() ? "PAYMENT_PROVIDER_UNAVAILABLE" : "PAYMENT_PROVIDER_FAILURE";
    return error(status, code, exception.getMessage(), request);
  }

  @ExceptionHandler(PaymentRoutingException.class)
  public ResponseEntity<ApiError> handleRoutingFailure(
      PaymentRoutingException exception, HttpServletRequest request) {
    return error(
        HttpStatus.SERVICE_UNAVAILABLE,
        "NO_PAYMENT_ROUTE_AVAILABLE",
        exception.getMessage(),
        request);
  }

  @ExceptionHandler(UnsupportedPaymentException.class)
  public ResponseEntity<ApiError> handleUnsupportedPayment(
      UnsupportedPaymentException exception, HttpServletRequest request) {
    return error(
        HttpStatus.UNPROCESSABLE_ENTITY, "PAYMENT_NOT_SUPPORTED", exception.getMessage(), request);
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  public ResponseEntity<ApiError> handleDataConflict(HttpServletRequest request) {
    return error(
        HttpStatus.CONFLICT,
        "PAYMENT_DATA_CONFLICT",
        "The payment conflicts with an existing record.",
        request);
  }

  @ExceptionHandler(DataAccessException.class)
  public ResponseEntity<ApiError> handleDatabaseFailure(HttpServletRequest request) {
    return error(
        HttpStatus.SERVICE_UNAVAILABLE,
        "DATABASE_UNAVAILABLE",
        "The payment service could not access its database.",
        request);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ApiError> handleUnexpectedFailure(
      Exception exception, HttpServletRequest request) {
    logger.error("Unhandled request failure for {}", request.getRequestURI(), exception);
    return error(
        HttpStatus.INTERNAL_SERVER_ERROR,
        "INTERNAL_ERROR",
        "An unexpected server error occurred.",
        request);
  }

  private String describeFieldErrors(List<FieldError> fieldErrors) {
    return fieldErrors.stream()
        .map(fieldError -> fieldError.getField() + ": " + fieldError.getDefaultMessage())
        .distinct()
        .collect(Collectors.joining("; "));
  }

  private ResponseEntity<ApiError> error(
      HttpStatus status, String code, String message, HttpServletRequest request) {
    ApiError response =
        new ApiError(
            Instant.now(),
            status.value(),
            status.getReasonPhrase(),
            code,
            message,
            request.getRequestURI());
    return ResponseEntity.status(status).body(response);
  }

  public record ApiError(
      Instant timestamp, int status, String error, String code, String message, String path) {}
}
