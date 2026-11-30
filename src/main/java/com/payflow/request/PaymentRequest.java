package com.payflow.request;

import com.payflow.domain.model.CurrencyCode;
import com.payflow.domain.model.PaymentMethod;
import com.payflow.dto.ClientRoutingPreference;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import lombok.Data;

@Data
public class PaymentRequest {

  @NotNull
  @DecimalMin(value = "0.0", inclusive = false)
  @Digits(integer = 15, fraction = 2)
  private BigDecimal amount;

  @NotNull private CurrencyCode currency;

  @Valid private ClientRoutingPreference clientPreference;

  @NotNull private PaymentMethod paymentMethod;
}
