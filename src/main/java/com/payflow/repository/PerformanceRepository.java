package com.payflow.repository;

import com.payflow.entity.ProviderPerformance;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PerformanceRepository extends JpaRepository<ProviderPerformance, Long> {

  List<ProviderPerformance> findByProviderIdIn(List<Long> providerIds);
}
