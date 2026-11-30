package com.payflow.repository;

import com.payflow.domain.model.CurrencyCode;
import com.payflow.domain.model.PaymentMethod;
import com.payflow.entity.ProviderDetails;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProviderRepository extends JpaRepository<ProviderDetails, Long> {

  @Query(
      """
            SELECT p FROM ProviderDetails p
            WHERE p.enabled = true
              AND :currency MEMBER OF p.supportedCurrencies
              AND p.minAmount <= :amount
              AND p.maxAmount >= :amount
              AND :paymentMethod MEMBER OF p.supportedPaymentMethods
            """)
  List<ProviderDetails> findEligibleProviders(
      @Param("amount") BigDecimal amount,
      @Param("currency") CurrencyCode currency,
      @Param("paymentMethod") PaymentMethod paymentMethod);
}
