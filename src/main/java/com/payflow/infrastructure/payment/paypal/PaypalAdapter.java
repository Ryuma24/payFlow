package com.payflow.infrastructure.payment.paypal;

import com.payflow.domain.model.CurrencyCode;
import com.payflow.domain.model.PaymentProvider;
import com.payflow.dto.PaymentResponse;
import com.payflow.exception.PaymentProviderException;
import com.payflow.exception.PaymentValidationException;
import com.payflow.request.PaymentRequest;
import com.payflow.routing.PaymentAdapter;
import com.payflow.routing.PaymentVerificationRequest;
import com.payflow.routing.PaymentVerificationResponse;
import com.paypal.sdk.Environment;
import com.paypal.sdk.PaypalServerSdkClient;
import com.paypal.sdk.authentication.ClientCredentialsAuthModel;
import com.paypal.sdk.exceptions.ApiException;
import com.paypal.sdk.http.response.ApiResponse;
import com.paypal.sdk.models.AmountWithBreakdown;
import com.paypal.sdk.models.CaptureOrderInput;
import com.paypal.sdk.models.CaptureStatus;
import com.paypal.sdk.models.CheckoutPaymentIntent;
import com.paypal.sdk.models.CreateOrderInput;
import com.paypal.sdk.models.GetOrderInput;
import com.paypal.sdk.models.Order;
import com.paypal.sdk.models.OrderApplicationContext;
import com.paypal.sdk.models.OrderCaptureRequest;
import com.paypal.sdk.models.OrderRequest;
import com.paypal.sdk.models.OrderStatus;
import com.paypal.sdk.models.OrdersCapture;
import com.paypal.sdk.models.PurchaseUnit;
import com.paypal.sdk.models.PurchaseUnitRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PaypalAdapter implements PaymentAdapter {

  private final String clientId;
  private final String clientSecret;
  private final Environment environment;
  private final String returnUrl;
  private final String cancelUrl;

  public PaypalAdapter(
      @Value("${paypal.client-id:}") String clientId,
      @Value("${paypal.client-secret:}") String clientSecret,
      @Value("${paypal.environment:sandbox}") String environment,
      @Value("${paypal.return-url:http://localhost:8080/api/payments/paypal/return}")
          String returnUrl,
      @Value("${paypal.cancel-url:http://localhost:8080/api/payments/paypal/cancel}")
          String cancelUrl) {
    this.clientId = clientId;
    this.clientSecret = clientSecret;
    this.environment = parseEnvironment(environment);
    this.returnUrl = returnUrl;
    this.cancelUrl = cancelUrl;
  }

  @Override
  public Long getId() {
    return PaymentProvider.PAYPAL.getId();
  }

  @Override
  public String getName() {
    return PaymentProvider.PAYPAL.getDisplayName();
  }

  @Override
  public PaymentResponse initiatePayment(PaymentRequest paymentRequest) {
    validateRequest(paymentRequest);

    requireCredentials();

    try {
      PaypalServerSdkClient client = createClient();

      AmountWithBreakdown amount =
          new AmountWithBreakdown.Builder()
              .currencyCode(paymentRequest.getCurrency().name())
              .value(formatAmount(paymentRequest.getAmount()))
              .build();
      PurchaseUnitRequest purchaseUnit = new PurchaseUnitRequest.Builder().amount(amount).build();
      OrderRequest orderRequest =
          new OrderRequest.Builder()
              .intent(CheckoutPaymentIntent.CAPTURE)
              .purchaseUnits(List.of(purchaseUnit))
              .applicationContext(
                  new OrderApplicationContext.Builder()
                      .returnUrl(returnUrl)
                      .cancelUrl(cancelUrl)
                      .build())
              .build();
      CreateOrderInput input =
          new CreateOrderInput.Builder()
              .body(orderRequest)
              .prefer("return=representation")
              .paypalRequestId(UUID.randomUUID().toString())
              .build();

      ApiResponse<Order> apiResponse = client.getOrdersController().createOrder(input);
      Order order = apiResponse.getResult();
      if (order == null || order.getId() == null) {
        throw new IllegalStateException("PayPal returned an empty order response");
      }

      PaymentResponse response = new PaymentResponse();
      response.setProviderId(getId());
      response.setProviderReference(order.getId());
      response.setStatus(order.getStatus() == null ? "UNKNOWN" : order.getStatus().value());
      response.setMessage("PayPal order created; customer approval is required");
      if (order.getLinks() != null) {
        order.getLinks().stream()
            .filter(link -> "approve".equalsIgnoreCase(link.getRel()))
            .findFirst()
            .ifPresent(link -> response.setRedirectUrl(link.getHref()));
      }
      return response;
    } catch (ApiException | IOException | RuntimeException exception) {
      // The order may exist even if the response was lost, so callers
      // must not automatically retry with another provider.
      throw new PaymentProviderException("Unable to create PayPal order", exception, false);
    }
  }

  @Override
  public PaymentVerificationResponse verifyPayment(
      PaymentVerificationRequest request,
      BigDecimal expectedAmount,
      CurrencyCode expectedCurrency) {
    if (request == null
        || request.getProviderReference() == null
        || request.getProviderReference().isBlank()) {
      throw new PaymentValidationException("PayPal order reference is required");
    }
    if (expectedAmount == null || expectedCurrency == null) {
      throw new PaymentValidationException("Stored payment amount and currency are required");
    }
    requireCredentials();

    try {
      PaypalServerSdkClient client = createClient();
      String orderId = request.getProviderReference();
      Order order =
          client
              .getOrdersController()
              .getOrder(new GetOrderInput.Builder().id(orderId).build())
              .getResult();
      if (order == null) {
        throw new IllegalStateException("PayPal returned no order details");
      }

      validateOrderAmount(order, expectedAmount, expectedCurrency);

      if (order.getStatus() == null) {
        throw new IllegalStateException("PayPal order has no status");
      }
      if (order.getStatus() == OrderStatus.APPROVED) {
        CaptureOrderInput captureInput =
            new CaptureOrderInput.Builder()
                .id(orderId)
                .prefer("return=representation")
                .paypalRequestId(UUID.randomUUID().toString())
                .body(new OrderCaptureRequest.Builder().build())
                .build();
        order = client.getOrdersController().captureOrder(captureInput).getResult();
      }

      OrdersCapture capture = findCapture(order);
      boolean captured = capture != null && capture.getStatus() == CaptureStatus.COMPLETED;

      PaymentVerificationResponse response = new PaymentVerificationResponse();
      response.setVerified(captured);
      response.setProviderReference(orderId);
      response.setProviderPaymentId(capture == null ? null : capture.getId());
      response.setStatus(capture == null ? order.getStatus().name() : capture.getStatus().name());
      response.setMessage(
          captured
              ? "PayPal payment captured successfully"
              : "PayPal order is not yet captured successfully");
      return response;
    } catch (PaymentValidationException exception) {
      throw exception;
    } catch (ApiException | IOException | RuntimeException exception) {
      throw new PaymentProviderException(
          "Unable to verify or capture PayPal order", exception, false);
    }
  }

  private void validateOrderAmount(
      Order order, BigDecimal expectedAmount, CurrencyCode expectedCurrency) {
    if (order.getPurchaseUnits() == null || order.getPurchaseUnits().isEmpty()) {
      throw new PaymentValidationException("PayPal order has no purchase units");
    }
    PurchaseUnit unit = order.getPurchaseUnits().get(0);
    if (unit.getAmount() == null
        || !expectedCurrency.name().equals(unit.getAmount().getCurrencyCode())
        || new BigDecimal(unit.getAmount().getValue()).compareTo(expectedAmount) != 0) {
      throw new PaymentValidationException(
          "PayPal order amount or currency does not match the stored payment");
    }
  }

  private OrdersCapture findCapture(Order order) {
    if (order.getPurchaseUnits() == null) {
      return null;
    }
    return order.getPurchaseUnits().stream()
        .filter(unit -> unit.getPayments() != null && unit.getPayments().getCaptures() != null)
        .flatMap(unit -> unit.getPayments().getCaptures().stream())
        .findFirst()
        .orElse(null);
  }

  private PaypalServerSdkClient createClient() {
    return new PaypalServerSdkClient.Builder()
        .clientCredentialsAuth(
            new ClientCredentialsAuthModel.Builder(clientId, clientSecret).build())
        .environment(environment)
        .build();
  }

  private void requireCredentials() {
    if (clientId.isBlank()
        || clientSecret.isBlank()
        || clientId.matches("\\*+")
        || clientSecret.matches("\\*+")
        || clientId.startsWith("your_")
        || clientSecret.startsWith("your_")) {
      throw new PaymentProviderException(
          "PayPal credentials are missing or still set to placeholders", true);
    }
  }

  private void validateRequest(PaymentRequest request) {
    if (request == null || request.getAmount() == null || request.getCurrency() == null) {
      throw new PaymentValidationException("Payment request, amount, and currency are required");
    }
    if (request.getAmount().signum() <= 0) {
      throw new PaymentValidationException("Payment amount must be positive");
    }
    formatAmount(request.getAmount());
  }

  private String formatAmount(BigDecimal amount) {
    try {
      return amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    } catch (ArithmeticException exception) {
      throw new PaymentValidationException(
          "PayPal amount must have at most two decimal places", exception);
    }
  }

  private Environment parseEnvironment(String value) {
    if ("sandbox".equals(value.toLowerCase(Locale.ROOT))) {
      return Environment.SANDBOX;
    }
    if ("production".equals(value.toLowerCase(Locale.ROOT))) {
      return Environment.PRODUCTION;
    }
    throw new IllegalStateException("paypal.environment must be 'sandbox' or 'production'");
  }
}
