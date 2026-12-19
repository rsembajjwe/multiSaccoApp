package com.methaltech.sacco.subscription;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionPaymentRepository extends JpaRepository<SubscriptionPayment, String> {
    List<SubscriptionPayment> findAllByOrderByTenantIdAscReceivedAtDesc();
    List<SubscriptionPayment> findByTenantIdOrderByReceivedAtDesc(String tenantId);
    Page<SubscriptionPayment> findByTenantIdAndExternalReferenceContainingIgnoreCase(
            String tenantId, String reference, Pageable pageable);
    Page<SubscriptionPayment> findByTenantId(String tenantId, Pageable pageable);
    Optional<SubscriptionPayment> findByExternalReferenceIgnoreCase(String externalReference);
}
