package com.payflow.repository;

import com.payflow.entity.PaymentRecord;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentsRepository extends JpaRepository<PaymentRecord, UUID> {

  Optional<PaymentRecord> findByProviderIdAndProviderReference(
      Long providerId, String providerReference);

  Optional<PaymentRecord> findByIdempotencyKey(String idempotencyKey);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select payment from PaymentRecord payment "
          + "where payment.providerId = :providerId "
          + "and payment.providerReference = :providerReference")
  Optional<PaymentRecord> findForUpdateByProviderAndReference(
      @Param("providerId") Long providerId,
      @Param("providerReference") String providerReference);
}
