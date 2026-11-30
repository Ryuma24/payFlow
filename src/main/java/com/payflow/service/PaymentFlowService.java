package com.payflow.service;

import com.payflow.domain.model.PaymentStatus;
import com.payflow.dto.PaymentResponse;
import com.payflow.dto.PaymentStatusResponse;
import com.payflow.entity.PaymentRecord;
import com.payflow.exception.PaymentConflictException;
import com.payflow.exception.PaymentNotFoundException;
import com.payflow.exception.PaymentProviderException;
import com.payflow.exception.PaymentValidationException;
import com.payflow.repository.PaymentsRepository;
import com.payflow.request.PaymentRequest;
import com.payflow.routing.PaymentAdapter;
import com.payflow.routing.PaymentBeansFactory;
import com.payflow.routing.PaymentVerificationRequest;
import com.payflow.routing.PaymentVerificationResponse;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentFlowService {

  private final PaymentsRoutingService paymentsRoutingService;
  private final PaymentBeansFactory paymentBeansFactory;
  private final PaymentsRepository paymentsRepository;

  public PaymentFlowService(
      PaymentsRoutingService paymentsRoutingService,
      PaymentBeansFactory paymentBeansFactory,
      PaymentsRepository paymentsRepository) {
    this.paymentsRoutingService = paymentsRoutingService;
    this.paymentBeansFactory = paymentBeansFactory;
    this.paymentsRepository = paymentsRepository;
  }

  public PaymentResponse initiateRoutedPayment(PaymentRequest request) {
    return saveInitiatedPayment(request, paymentsRoutingService.routeToAdapter(request));
  }

  public PaymentResponse initiateWithProvider(Long providerId, PaymentRequest request) {
    PaymentAdapter adapter = paymentBeansFactory.getPaymentAdapter(providerId);
    return saveInitiatedPayment(request, adapter.initiatePayment(request));
  }

  public PaymentVerificationResponse verifyPayment(
      Long providerId, PaymentVerificationRequest request) {
    if (request == null
        || request.getProviderReference() == null
        || request.getProviderReference().isBlank()) {
      throw new PaymentValidationException("Provider reference is required");
    }

    PaymentRecord payment =
        paymentsRepository
            .findByProviderIdAndProviderReference(providerId, request.getProviderReference())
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
    if (payment.getStatus() == PaymentStatus.SUCCEEDED) {
      return verificationResponse(payment, true, "Payment has already been verified");
    }
    if (payment.getStatus() == PaymentStatus.CANCELLED) {
      throw new PaymentConflictException("A cancelled payment cannot be verified");
    }

    PaymentAdapter adapter = paymentBeansFactory.getPaymentAdapter(providerId);
    PaymentVerificationResponse response =
        adapter.verifyPayment(request, payment.getAmount(), payment.getCurrency());
    if (response == null) {
      throw new PaymentProviderException(
          "Payment provider returned an empty verification response", false);
    }

    PaymentStatus status = toPaymentStatus(response);
    payment.setStatus(status);
    payment.setProviderPaymentId(response.getProviderPaymentId());
    paymentsRepository.save(payment);

    response.setPaymentId(payment.getId());
    response.setProviderReference(payment.getProviderReference());
    response.setVerified(status == PaymentStatus.SUCCEEDED);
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
            .findByProviderIdAndProviderReference(providerId, providerReference)
            .orElseThrow(
                () ->
                    new PaymentNotFoundException(
                        "No payment found for provider reference: " + providerReference));
    if (payment.getStatus() == PaymentStatus.SUCCEEDED) {
      throw new PaymentConflictException("A completed payment cannot be cancelled");
    }

    payment.setStatus(PaymentStatus.CANCELLED);
    paymentsRepository.save(payment);

    PaymentVerificationResponse response =
        verificationResponse(payment, false, "Payment was cancelled by the customer");
    response.setStatus(PaymentStatus.CANCELLED.name());
    return response;
  }

  private PaymentResponse saveInitiatedPayment(PaymentRequest request, PaymentResponse response) {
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
    if (response == null
        || response.getProviderId() == null
        || response.getProviderReference() == null
        || response.getProviderReference().isBlank()
        || response.getRedirectUrl() == null
        || response.getRedirectUrl().isBlank()) {
      throw new PaymentProviderException(
          "Payment provider returned incomplete checkout details", false);
    }

    PaymentRecord payment = new PaymentRecord();
    payment.setProviderId(response.getProviderId());
    payment.setProviderReference(response.getProviderReference());
    payment.setMerchantReference(response.getMerchantReference());
    payment.setAmount(request.getAmount());
    payment.setCurrency(request.getCurrency());
    payment.setPaymentMethod(request.getPaymentMethod());
    payment.setStatus(PaymentStatus.CREATED);
    payment = paymentsRepository.save(payment);

    response.setPaymentId(payment.getId());
    response.setStatus(PaymentStatus.CREATED.name());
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
      return PaymentStatus.SUCCEEDED;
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
}
