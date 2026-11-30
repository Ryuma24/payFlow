package com.payflow.infrastructure.payment.razorpay;

import com.payflow.domain.model.CurrencyCode;
import com.payflow.domain.model.PaymentProvider;
import com.payflow.dto.PaymentResponse;
import com.payflow.exception.PaymentProviderException;
import com.payflow.exception.PaymentValidationException;
import com.payflow.request.PaymentRequest;
import com.payflow.routing.PaymentAdapter;
import com.payflow.routing.PaymentVerificationRequest;
import com.payflow.routing.PaymentVerificationResponse;
import com.razorpay.PaymentLink;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Utils;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class RazorpayAdapter implements PaymentAdapter {

  private static final Logger logger = LoggerFactory.getLogger(RazorpayAdapter.class);

  private final String keyId;
  private final String keySecret;
  private final String callbackUrl;

  public RazorpayAdapter(
      @Value("${razorpay.key-id:}") String keyId,
      @Value("${razorpay.key-secret:}") String keySecret,
      @Value("${razorpay.callback-url:http://localhost:8080/api/payments/razorpay/return}")
          String callbackUrl) {
    this.keyId = keyId;
    this.keySecret = keySecret;
    this.callbackUrl = callbackUrl;
    logger.info(
        "Razorpay credential configuration: key ID {}, key secret {}",
        isConfiguredCredential(keyId) ? "present" : "missing or placeholder",
        isConfiguredCredential(keySecret) ? "present" : "missing or placeholder");
  }

  @Override
  public Long getId() {
    return PaymentProvider.RAZORPAY.getId();
  }

  @Override
  public String getName() {
    return PaymentProvider.RAZORPAY.getDisplayName();
  }

  @Override
  public PaymentResponse initiatePayment(PaymentRequest paymentRequest) {
    int amountInMinorUnits = validateRequest(paymentRequest);

    if (!isConfiguredCredential(keyId) || !isConfiguredCredential(keySecret)) {
      throw new PaymentProviderException(
          "Razorpay credentials are missing or still set to placeholders. "
              + "Configure RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET.",
          true);
    }

    try {
      RazorpayClient client = new RazorpayClient(keyId, keySecret);
      String merchantReference = UUID.randomUUID().toString();
      JSONObject paymentLinkRequest =
          new JSONObject()
              .put("amount", amountInMinorUnits)
              .put("currency", paymentRequest.getCurrency().name())
              .put("accept_partial", false)
              .put("reference_id", merchantReference)
              .put("description", "PayFlow payment")
              .put("callback_url", callbackUrl)
              .put("callback_method", "get");

      PaymentLink paymentLink = client.paymentLink.create(paymentLinkRequest);
      String paymentLinkId = paymentLink.get("id");

      PaymentResponse response = new PaymentResponse();
      response.setProviderId(getId());
      response.setProviderReference(paymentLinkId);
      response.setMerchantReference(merchantReference);
      response.setStatus(paymentLink.get("status"));
      response.setMessage("Razorpay hosted payment link created");
      response.setRedirectUrl(paymentLink.get("short_url"));
      return response;
    } catch (RazorpayException exception) {
      // The provider may have created a link before a network failure;
      // avoid automatic retries that could create a duplicate link.
      logger.error("Razorpay payment-link creation failed: {}", exception.getMessage(), exception);
      throw new PaymentProviderException(
          "Unable to create Razorpay payment link", exception, false);
    } catch (RuntimeException exception) {
      logger.error("Unexpected error while creating Razorpay payment link", exception);
      throw new PaymentProviderException(
          "Unexpected error while creating Razorpay payment link", exception, false);
    }
  }

  @Override
  public PaymentVerificationResponse verifyPayment(
      PaymentVerificationRequest request,
      BigDecimal expectedAmount,
      CurrencyCode expectedCurrency) {
    if (request == null
        || isBlank(request.getProviderReference())
        || isBlank(request.getProviderPaymentId())
        || isBlank(request.getSignature())
        || isBlank(request.getPaymentLinkReferenceId())
        || isBlank(request.getPaymentLinkStatus())) {
      throw new PaymentValidationException(
          "Razorpay payment-link ID, reference ID, status, payment ID, and signature are required");
    }
    if (expectedAmount == null || expectedCurrency == null) {
      throw new PaymentValidationException("Stored payment amount and currency are required");
    }
    if (!isConfiguredCredential(keyId) || !isConfiguredCredential(keySecret)) {
      throw new PaymentProviderException(
          "Razorpay credentials are missing or still set to placeholders. "
              + "Configure RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET.",
          true);
    }

    JSONObject signatureAttributes =
        new JSONObject()
            .put("payment_link_id", request.getProviderReference())
            .put("payment_link_reference_id", request.getPaymentLinkReferenceId())
            .put("payment_link_status", request.getPaymentLinkStatus())
            .put("razorpay_payment_id", request.getProviderPaymentId())
            .put("razorpay_signature", request.getSignature());
    try {
      if (!Utils.verifyPaymentLink(signatureAttributes, keySecret)) {
        throw new PaymentValidationException("Razorpay payment-link signature is invalid");
      }
    } catch (RazorpayException exception) {
      throw new PaymentValidationException("Razorpay payment-link signature is invalid", exception);
    }

    int expectedMinorUnits = toMinorUnits(expectedAmount);
    try {
      RazorpayClient client = new RazorpayClient(keyId, keySecret);
      PaymentLink link = client.paymentLink.fetch(request.getProviderReference());

      assertPaymentLinkMatches(link, request, expectedMinorUnits, expectedCurrency);

      String status = link.get("status");
      boolean verified =
          "paid".equalsIgnoreCase(status)
              && containsCapturedPayment(
                  link.get("payments"), request.getProviderPaymentId(), expectedMinorUnits);

      PaymentVerificationResponse response = new PaymentVerificationResponse();
      response.setProviderReference(request.getProviderReference());
      response.setProviderPaymentId(request.getProviderPaymentId());
      response.setStatus(status == null ? "UNKNOWN" : status.toUpperCase(Locale.ROOT));
      response.setVerified(verified);
      response.setMessage(
          response.isVerified()
              ? "Razorpay payment link is paid and verified"
              : "Razorpay payment link is not paid");
      return response;
    } catch (RazorpayException exception) {
      logger.error(
          "Razorpay payment-link verification failed: {}", exception.getMessage(), exception);
      throw new PaymentProviderException(
          "Unable to verify Razorpay payment link", exception, false);
    } catch (PaymentValidationException exception) {
      throw exception;
    } catch (RuntimeException exception) {
      logger.error("Unexpected error while verifying Razorpay payment link", exception);
      throw new PaymentProviderException(
          "Unexpected error while verifying Razorpay payment link", exception, false);
    }
  }

  private int validateRequest(PaymentRequest request) {
    if (request == null || request.getAmount() == null || request.getCurrency() == null) {
      throw new PaymentValidationException("Payment request, amount, and currency are required");
    }
    if (request.getAmount().signum() <= 0) {
      throw new PaymentValidationException("Payment amount must be positive");
    }
    return toMinorUnits(request.getAmount());
  }

  private int toMinorUnits(BigDecimal amount) {
    try {
      return amount.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).intValueExact();
    } catch (ArithmeticException exception) {
      throw new PaymentValidationException(
          "Amount must have at most two decimal places and fit in the supported range", exception);
    }
  }

  private void assertPaymentLinkMatches(
      PaymentLink link,
      PaymentVerificationRequest request,
      int expectedAmount,
      CurrencyCode expectedCurrency) {
    if (link == null
        || !request.getProviderReference().equals(link.get("id"))
        || !request.getPaymentLinkReferenceId().equals(link.get("reference_id"))
        || !request.getPaymentLinkStatus().equalsIgnoreCase(link.get("status"))
        || asMinorUnits(link.get("amount")) != expectedAmount
        || asMinorUnits(link.get("amount_paid")) != expectedAmount
        || !expectedCurrency.name().equals(link.get("currency"))) {
      throw new PaymentValidationException(
          "Razorpay payment-link details do not match the stored payment");
    }
  }

  private boolean containsCapturedPayment(
      Object paymentsValue, String expectedPaymentId, int expectedAmount) {
    if (!(paymentsValue instanceof JSONArray payments)) {
      return false;
    }
    for (int index = 0; index < payments.length(); index++) {
      JSONObject payment = payments.optJSONObject(index);
      if (payment != null
          && expectedPaymentId.equals(payment.optString("payment_id"))
          && "captured".equalsIgnoreCase(payment.optString("status"))
          && asMinorUnits(payment.opt("amount")) == expectedAmount) {
        return true;
      }
    }
    return false;
  }

  private int asMinorUnits(Object value) {
    try {
      return new BigDecimal(String.valueOf(value)).intValueExact();
    } catch (ArithmeticException | NumberFormatException exception) {
      throw new IllegalStateException("Razorpay returned an invalid payment amount", exception);
    }
  }

  private boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private static boolean isConfiguredCredential(String value) {
    return value != null
        && !value.isBlank()
        && !value.matches("\\*+")
        && !value.startsWith("your_");
  }
}
