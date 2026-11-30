package com.payflow.repository;

import com.payflow.entity.PaymentRecord;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentsRepository extends JpaRepository<PaymentRecord, UUID> {

  Optional<PaymentRecord> findByProviderIdAndProviderReference(
      Long providerId, String providerReference);
}
