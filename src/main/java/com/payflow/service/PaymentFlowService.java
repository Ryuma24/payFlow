package com.payflow.service;

import com.payflow.domain.model.PaymentStatus;
import com.payflow.dto.ClientRoutingPreference;
import com.payflow.dto.PaymentResponse;
import com.payflow.dto.PaymentStatusResponse;
import com.payflow.entity.PaymentRecord;
import com.payflow.exception.PaymentConflictException;
import com.payflow.exception.PaymentNotFoundException;
import com.payflow.exception.PaymentProviderException;
import com.payflow.exception.PaymentRoutingException;
import com.payflow.exception.PaymentValidationException;
import com.payflow.exception.UnsupportedProviderOperationException;
import com.payflow.exception.UnsupportedPaymentException;
import com.payflow.repository.PaymentsRepository;
import com.payflow.request.PaymentRequest;
import com.payflow.routing.PaymentAdapter;
import com.payflow.routing.PaymentBeansFactory;
import com.payflow.routing.PaymentVerificationRequest;
import com.payflow.routing.PaymentVerificationResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentFlowService {

  private final PaymentsRoutingService paymentsRoutingService;
  private final PaymentBeansFactory paymentBeansFactory;
  private final PaymentsRepository paymentsRepository;
  private final PaymentStateMachine paymentStateMachine;
  private final ProviderCircuitBreaker circuitBreaker;

  public PaymentFlowService(
      PaymentsRoutingService paymentsRoutingService,
      PaymentBeansFactory paymentBeansFactory,
      PaymentsRepository paymentsRepository,
      PaymentStateMachine paymentStateMachine,
      ProviderCircuitBreaker circuitBreaker) {
    this.paymentsRoutingService = paymentsRoutingService;
    this.paymentBeansFactory = paymentBeansFactory;
    this.paymentsRepository = paymentsRepository;
    this.paymentStateMachine = paymentStateMachine;
    this.circuitBreaker = circuitBreaker;
  }

  public PaymentResponse initiateRoutedPayment(PaymentRequest request, String idempotencyKey) {
    Reservation reservation = reservePayment(request, idempotencyKey, "routed");
    if (!reservation.created()) {
      return responseFor(reservation.payment());
    }
    AtomicReference<PaymentRecord> paymentReference =
        new AtomicReference<>(reservation.payment());
    try {
      PaymentResponse providerResponse =
          paymentsRoutingService.routeToAdapter(
              request,
              providerId -> {
                PaymentRecord payment = paymentReference.get();
                payment.setProviderId(providerId);
                paymentReference.set(paymentsRepository.saveAndFlush(payment));
              });
      return completeInitiation(paymentReference.get(), providerResponse);
    } catch (RuntimeException exception) {
      persistInitiationFailure(paymentReference.get(), exception);
      throw exception;
    }
  }

  public PaymentResponse initiateWithProvider(
      Long providerId, PaymentRequest request, String idempotencyKey) {
    Reservation reservation = reservePayment(request, idempotencyKey, "provider:" + providerId);
    if (!reservation.created()) {
      return responseFor(reservation.payment());
    }
    PaymentRecord payment = reservation.payment();
    try {
      PaymentAdapter adapter = paymentBeansFactory.getPaymentAdapter(providerId);
      payment.setProviderId(providerId);
      payment = paymentsRepository.saveAndFlush(payment);
      PaymentResponse providerResponse =
          circuitBreaker.execute(providerId, () -> adapter.initiatePayment(request));
      return completeInitiation(payment, providerResponse);
    } catch (RuntimeException exception) {
      persistInitiationFailure(payment, exception);
      throw exception;
    }
  }

  @Transactional
  public PaymentVerificationResponse verifyPayment(
      Long providerId, PaymentVerificationRequest request) {
    if (request == null
        || request.getProviderReference() == null
        || request.getProviderReference().isBlank()) {
      throw new PaymentValidationException("Provider reference is required");
    }

    PaymentRecord payment =
        paymentsRepository
            .findForUpdateByProviderAndReference(providerId, request.getProviderReference())
            .orElseThrow(
                () ->
                    new PaymentNotFoundException(
                        "No payment found for provider reference: "
                            + request.getProviderReference()));

    if (payment.getMerchantReference() != null
        && !payment.getMerchantReference().equals(request.getPaymentLinkReferenceId())) {
      throw new PaymentValidationException(
          "Provider callback reference does not match the stored payment");
    }
    if (payment.getStatus() == PaymentStatus.SUCCESS) {
      return verificationResponse(payment, true, "Payment has already been verified");
    }
    if (payment.getStatus() == PaymentStatus.CANCELLED
        || payment.getStatus() == PaymentStatus.FAILED) {
      throw new PaymentConflictException(
          "A " + payment.getStatus().name().toLowerCase(Locale.ROOT) + " payment cannot be verified");
    }
    if (payment.getStatus() == PaymentStatus.PROCESSING) {
      throw new PaymentConflictException("Payment processing is already in progress");
    }
    if (payment.getStatus() != PaymentStatus.PENDING && payment.getStatus() != PaymentStatus.UNKNOWN) {
      throw new PaymentConflictException("Payment is not ready for verification");
    }

    paymentStateMachine.transition(payment, PaymentStatus.PROCESSING);
    paymentsRepository.saveAndFlush(payment);
    PaymentAdapter adapter = paymentBeansFactory.getPaymentAdapter(providerId);
    PaymentVerificationResponse response =
        circuitBreaker.execute(
            providerId,
            () -> adapter.verifyPayment(request, payment.getAmount(), payment.getCurrency()));
    if (response == null) {
      throw new PaymentProviderException(
          "Payment provider returned an empty verification response", false);
    }

    PaymentStatus status = toPaymentStatus(response);
    paymentStateMachine.transition(payment, status);
    payment.setProviderPaymentId(response.getProviderPaymentId());
    payment.setStatusMessage(response.getMessage());
    paymentsRepository.saveAndFlush(payment);

    response.setPaymentId(payment.getId());
    response.setProviderReference(payment.getProviderReference());
    response.setVerified(status == PaymentStatus.SUCCESS);
    response.setStatus(status.name());
    return response;
  }

  @Transactional(readOnly = true)
  public PaymentStatusResponse getPaymentStatus(UUID paymentId) {
    PaymentRecord payment =
        paymentsRepository
            .findById(paymentId)
            .orElseThrow(() -> new PaymentNotFoundException("Payment not found: " + paymentId));
    return toStatusResponse(payment);
  }

  @Transactional
  public PaymentVerificationResponse cancelPayment(Long providerId, String providerReference) {
    if (providerReference == null || providerReference.isBlank()) {
      throw new PaymentValidationException("Provider reference is required");
    }
    PaymentRecord payment =
        paymentsRepository
            .findForUpdateByProviderAndReference(providerId, providerReference)
            .orElseThrow(
                () ->
                    new PaymentNotFoundException(
                        "No payment found for provider reference: " + providerReference));
    if (payment.getStatus() == PaymentStatus.CANCELLED) {
      return verificationResponse(payment, false, "Payment was already cancelled");
    }
    if (payment.getStatus() == PaymentStatus.SUCCESS
        || payment.getStatus() == PaymentStatus.FAILED) {
      throw new PaymentConflictException(
          "A " + payment.getStatus().name().toLowerCase(Locale.ROOT) + " payment cannot be cancelled");
    }

    paymentStateMachine.transition(payment, PaymentStatus.CANCELLED);
    payment.setStatusMessage("Payment was cancelled by the customer");
    paymentsRepository.saveAndFlush(payment);
    PaymentVerificationResponse response =
        verificationResponse(payment, false, "Payment was cancelled by the customer");
    response.setStatus(PaymentStatus.CANCELLED.name());
    return response;
  }

  private Reservation reservePayment(
      PaymentRequest request, String idempotencyKey, String operation) {
    validatePaymentRequest(request);
    String normalizedKey = normalizeIdempotencyKey(idempotencyKey);
    String fingerprint = requestFingerprint(request, operation);

    PaymentRecord existing = paymentsRepository.findByIdempotencyKey(normalizedKey).orElse(null);
    if (existing != null) {
      return new Reservation(validateAndReturnExisting(existing, fingerprint), false);
    }

    PaymentRecord payment = new PaymentRecord();
    payment.setAmount(request.getAmount());
    payment.setCurrency(request.getCurrency());
    payment.setPaymentMethod(request.getPaymentMethod());
    payment.setIdempotencyKey(normalizedKey);
    payment.setRequestFingerprint(fingerprint);
    paymentStateMachine.transition(payment, PaymentStatus.CREATED);
    paymentStateMachine.transition(payment, PaymentStatus.PROCESSING);

    try {
      return new Reservation(paymentsRepository.saveAndFlush(payment), true);
    } catch (DataIntegrityViolationException exception) {
      PaymentRecord concurrentPayment =
          paymentsRepository.findByIdempotencyKey(normalizedKey).orElse(null);
      if (concurrentPayment != null) {
        return new Reservation(validateAndReturnExisting(concurrentPayment, fingerprint), false);
      }
      throw exception;
    }
  }

  private PaymentRecord validateAndReturnExisting(PaymentRecord existing, String fingerprint) {
    if (!fingerprint.equals(existing.getRequestFingerprint())) {
      throw new PaymentConflictException(
          "Idempotency-Key was already used with a different payment request");
    }
    return existing;
  }

  private PaymentResponse completeInitiation(PaymentRecord payment, PaymentResponse response) {
    if (response == null
        || response.getProviderId() == null
        || response.getProviderReference() == null
        || response.getProviderReference().isBlank()
        || response.getRedirectUrl() == null
        || response.getRedirectUrl().isBlank()) {
      throw new PaymentProviderException(
          "Payment provider returned incomplete checkout details", false);
    }

    payment.setProviderId(response.getProviderId());
    payment.setProviderReference(response.getProviderReference());
    payment.setMerchantReference(response.getMerchantReference());
    payment.setRedirectUrl(response.getRedirectUrl());
    payment.setStatusMessage(response.getMessage());
    paymentStateMachine.transition(payment, PaymentStatus.PENDING);
    paymentsRepository.saveAndFlush(payment);

    response.setPaymentId(payment.getId());
    response.setStatus(PaymentStatus.PENDING.name());
    return response;
  }

  private void persistInitiationFailure(PaymentRecord payment, RuntimeException exception) {
    if (payment.getStatus() != PaymentStatus.PROCESSING) {
      return;
    }
    boolean uncertainProviderResult =
        exception instanceof PaymentProviderException providerException
            && !providerException.isFailoverSafe();
    PaymentStatus failureStatus =
        uncertainProviderResult
                || !(exception instanceof PaymentRoutingException
                    || exception instanceof UnsupportedPaymentException
                    || exception instanceof UnsupportedProviderOperationException
                    || exception instanceof PaymentProviderException
                    || exception instanceof PaymentValidationException
                    || exception instanceof PaymentNotFoundException)
            ? PaymentStatus.UNKNOWN
            : PaymentStatus.FAILED;
    try {
      paymentStateMachine.transition(payment, failureStatus);
      payment.setStatusMessage(
          failureStatus == PaymentStatus.UNKNOWN
              ? "Provider outcome is unknown; do not retry with a new idempotency key"
              : "Payment initiation failed before checkout was created");
      paymentsRepository.saveAndFlush(payment);
    } catch (RuntimeException persistenceException) {
      exception.addSuppressed(persistenceException);
    }
  }

  private void validatePaymentRequest(PaymentRequest request) {
    if (request == null
        || request.getAmount() == null
        || request.getCurrency() == null
        || request.getPaymentMethod() == null) {
      throw new PaymentValidationException(
          "Payment request, amount, currency, and payment method are required");
    }
    if (request.getAmount().signum() <= 0) {
      throw new PaymentValidationException("Payment amount must be positive");
    }
  }

  private String normalizeIdempotencyKey(String idempotencyKey) {
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      throw new PaymentValidationException("Idempotency-Key header is required");
    }
    String normalizedKey = idempotencyKey.trim();
    if (normalizedKey.length() > 255) {
      throw new PaymentValidationException("Idempotency-Key must be at most 255 characters");
    }
    return normalizedKey;
  }

  private String requestFingerprint(PaymentRequest request, String operation) {
    ClientRoutingPreference preference = request.getClientPreference();
    String canonicalRequest =
        String.join(
            "|",
            operation,
            request.getAmount().stripTrailingZeros().toPlainString(),
            request.getCurrency().name(),
            request.getPaymentMethod().name(),
            preference == null ? "default" : canonical(preference.getCost()),
            preference == null ? "default" : canonical(preference.getAvailability()),
            preference == null ? "default" : canonical(preference.getLatency()),
            preference == null ? "default" : canonical(preference.getRateOfSuccess()));
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(canonicalRequest.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 is unavailable", exception);
    }
  }

  private String canonical(java.math.BigDecimal value) {
    return value == null ? "null" : value.stripTrailingZeros().toPlainString();
  }

  private PaymentResponse responseFor(PaymentRecord payment) {
    PaymentResponse response = new PaymentResponse();
    response.setPaymentId(payment.getId());
    response.setProviderId(payment.getProviderId());
    response.setProviderReference(payment.getProviderReference());
    response.setMerchantReference(payment.getMerchantReference());
    response.setRedirectUrl(payment.getRedirectUrl());
    response.setStatus(payment.getStatus().name());
    response.setMessage(
        payment.getStatusMessage() == null && payment.getStatus() == PaymentStatus.PROCESSING
            ? "Payment initiation is in progress"
            : payment.getStatusMessage());
    return response;
  }

  private PaymentVerificationResponse verificationResponse(
      PaymentRecord payment, boolean verified, String message) {
    PaymentVerificationResponse response = new PaymentVerificationResponse();
    response.setVerified(verified);
    response.setPaymentId(payment.getId());
    response.setProviderReference(payment.getProviderReference());
    response.setProviderPaymentId(payment.getProviderPaymentId());
    response.setStatus(payment.getStatus().name());
    response.setMessage(message);
    return response;
  }

  private PaymentStatus toPaymentStatus(PaymentVerificationResponse response) {
    if (response.isVerified()) {
      return PaymentStatus.SUCCESS;
    }

    String providerStatus =
        response.getStatus() == null ? "" : response.getStatus().toLowerCase(Locale.ROOT);
    if (providerStatus.contains("failed")
        || providerStatus.contains("declined")
        || providerStatus.contains("cancelled")
        || providerStatus.contains("expired")
        || providerStatus.contains("voided")) {
      return PaymentStatus.FAILED;
    }
    return PaymentStatus.PENDING;
  }

  private PaymentStatusResponse toStatusResponse(PaymentRecord payment) {
    return new PaymentStatusResponse(
        payment.getId(),
        payment.getProviderId(),
        payment.getProviderReference(),
        payment.getProviderPaymentId(),
        payment.getAmount(),
        payment.getCurrency(),
        payment.getPaymentMethod(),
        payment.getStatus(),
        payment.getCreatedAt(),
        payment.getUpdatedAt());
  }

  private record Reservation(PaymentRecord payment, boolean created) {}
}
