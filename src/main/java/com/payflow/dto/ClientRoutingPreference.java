package com.payflow.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import lombok.Data;

@Data
public class ClientRoutingPreference {

  @NotNull
  @DecimalMin("0.0")
  @DecimalMax("100.0")
  @Digits(integer = 3, fraction = 2)
  private BigDecimal cost;

  @NotNull
  @DecimalMin("0.0")
  @DecimalMax("100.0")
  @Digits(integer = 3, fraction = 2)
  private BigDecimal latency;

  @NotNull
  @DecimalMin("0.0")
  @DecimalMax("100.0")
  @Digits(integer = 3, fraction = 2)
  private BigDecimal rateOfSuccess;

  @NotNull
  @DecimalMin("0.0")
  @DecimalMax("100.0")
  @Digits(integer = 3, fraction = 2)
  private BigDecimal availability;

  public static ClientRoutingPreference balanced() {
    ClientRoutingPreference preference = new ClientRoutingPreference();
    preference.setCost(BigDecimal.ONE);
    preference.setLatency(BigDecimal.ONE);
    preference.setRateOfSuccess(BigDecimal.ONE);
    preference.setAvailability(BigDecimal.ONE);
    return preference;
  }
}
