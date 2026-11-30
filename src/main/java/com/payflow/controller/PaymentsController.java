package com.payflow.controller;

import com.payflow.domain.model.PaymentProvider;
import com.payflow.dto.PaymentResponse;
import com.payflow.dto.PaymentStatusResponse;
import com.payflow.request.PaymentRequest;
import com.payflow.routing.PaymentBeansFactory;
import com.payflow.routing.PaymentVerificationRequest;
import com.payflow.routing.PaymentVerificationResponse;
import com.payflow.service.PaymentFlowService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments", description = "Payment routing and provider operations")
public class PaymentsController {

  private final PaymentFlowService paymentFlowService;
  private final PaymentBeansFactory paymentBeansFactory;

  public PaymentsController(
      PaymentFlowService paymentFlowService, PaymentBeansFactory paymentBeansFactory) {
    this.paymentFlowService = paymentFlowService;
    this.paymentBeansFactory = paymentBeansFactory;
  }

  @GetMapping("/providers")
  @Operation(summary = "List configured payment providers")
  public List<ProviderSummary> getProviders() {
    return paymentBeansFactory.getPaymentAdapters().stream()
        .map(adapter -> new ProviderSummary(adapter.getId(), adapter.getName()))
        .toList();
  }

  @PostMapping
  @Operation(
      summary = "Route and initiate a payment",
      description =
          "Requires an Idempotency-Key. Selects an eligible provider using the configured routing"
              + " preferences, then initiates payment.")
  public ResponseEntity<PaymentResponse> initiateRoutedPayment(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @Valid @RequestBody PaymentRequest request) {
    PaymentResponse response = paymentFlowService.initiateRoutedPayment(request, idempotencyKey);
    return ResponseEntity.status(responseHttpStatus(response)).body(response);
  }

  @PostMapping("/providers/{providerId}")
  @Operation(
      summary = "Initiate payment with a specific provider",
      description =
          "Requires an Idempotency-Key. Starts checkout with a provider directly, bypassing"
              + " automatic provider ranking.")
  public ResponseEntity<PaymentResponse> initiateWithProvider(
      @PathVariable Long providerId,
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @Valid @RequestBody PaymentRequest request) {
    PaymentResponse response =
        paymentFlowService.initiateWithProvider(providerId, request, idempotencyKey);
    return ResponseEntity.status(responseHttpStatus(response)).body(response);
  }

  @PostMapping("/providers/{providerId}/verify")
  @Operation(summary = "Verify a payment with a specific provider")
  public PaymentVerificationResponse verifyPayment(
      @PathVariable Long providerId, @RequestBody PaymentVerificationRequest request) {
    return paymentFlowService.verifyPayment(providerId, request);
  }

  @GetMapping("/{paymentId}")
  @Operation(summary = "Get payment status")
  public PaymentStatusResponse getPaymentStatus(@PathVariable UUID paymentId) {
    return paymentFlowService.getPaymentStatus(paymentId);
  }

  @GetMapping("/paypal/return")
  @Operation(summary = "Handle PayPal customer approval and capture the order")
  public PaymentVerificationResponse paypalReturn(@RequestParam String token) {
    PaymentVerificationRequest request = new PaymentVerificationRequest();
    request.setProviderReference(token);
    return paymentFlowService.verifyPayment(PaymentProvider.PAYPAL.getId(), request);
  }

  @GetMapping("/paypal/cancel")
  @Operation(summary = "Record a PayPal customer cancellation")
  public PaymentVerificationResponse paypalCancel(@RequestParam String token) {
    return paymentFlowService.cancelPayment(PaymentProvider.PAYPAL.getId(), token);
  }

  @GetMapping("/razorpay/return")
  @Operation(summary = "Verify a Razorpay hosted payment-link callback")
  public PaymentVerificationResponse razorpayReturn(
      @RequestParam("razorpay_payment_link_id") String paymentLinkId,
      @RequestParam("razorpay_payment_link_reference_id") String referenceId,
      @RequestParam("razorpay_payment_link_status") String linkStatus,
      @RequestParam("razorpay_payment_id") String paymentId,
      @RequestParam("razorpay_signature") String signature) {
    PaymentVerificationRequest request = new PaymentVerificationRequest();
    request.setProviderReference(paymentLinkId);
    request.setPaymentLinkReferenceId(referenceId);
    request.setPaymentLinkStatus(linkStatus);
    request.setProviderPaymentId(paymentId);
    request.setSignature(signature);
    return paymentFlowService.verifyPayment(PaymentProvider.RAZORPAY.getId(), request);
  }

  public record ProviderSummary(Long id, String name) {}

  private HttpStatus responseHttpStatus(PaymentResponse response) {
    return "PROCESSING".equals(response.getStatus()) ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
  }
}
