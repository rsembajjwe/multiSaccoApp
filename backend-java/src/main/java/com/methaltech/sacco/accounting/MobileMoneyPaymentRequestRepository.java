package com.methaltech.sacco.accounting;

import java.util.List;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface MobileMoneyPaymentRequestRepository extends JpaRepository<MobileMoneyPaymentRequestEntity, String> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select request from MobileMoneyPaymentRequestEntity request where request.id = :id")
    Optional<MobileMoneyPaymentRequestEntity> lockById(@org.springframework.data.repository.query.Param("id") String id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<MobileMoneyPaymentRequestEntity> findLockedByTenantIdAndExternalReferenceIgnoreCase(
            String tenantId, String externalReference);

    List<MobileMoneyPaymentRequestEntity> findAllByOrderByTenantIdAscRequestedAtDesc();
    List<MobileMoneyPaymentRequestEntity> findByTenantIdOrderByRequestedAtDesc(String tenantId);
    List<MobileMoneyPaymentRequestEntity> findByMemberIdOrderByRequestedAtDesc(String memberId);
    List<MobileMoneyPaymentRequestEntity> findByStatusInOrderByRequestedAtAsc(Collection<String> statuses, Pageable pageable);
    Optional<MobileMoneyPaymentRequestEntity> findByTenantIdAndExternalReferenceIgnoreCase(String tenantId, String externalReference);
    boolean existsByTenantIdAndExternalReferenceIgnoreCase(String tenantId, String externalReference);
    boolean existsByTenantIdAndProviderAndStatusIn(String tenantId, String provider, Collection<String> statuses);
}
