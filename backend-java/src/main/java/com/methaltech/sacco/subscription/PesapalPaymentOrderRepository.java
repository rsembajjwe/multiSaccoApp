package com.methaltech.sacco.subscription;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PesapalPaymentOrderRepository extends JpaRepository<PesapalPaymentOrder, String> {
    Optional<PesapalPaymentOrder> findByIdempotencyKey(String idempotencyKey);
    Optional<PesapalPaymentOrder> findByMerchantReference(String merchantReference);
    Page<PesapalPaymentOrder> findByTenantId(String tenantId, Pageable pageable);

    @Query("""
            select o from PesapalPaymentOrder o
            where o.tenantId = :tenantId and
              (locate(:reference, lower(o.merchantReference)) > 0
                or locate(:reference, lower(o.orderTrackingId)) > 0
                or locate(:reference, lower(o.confirmationCode)) > 0)
            """)
    Page<PesapalPaymentOrder> findByTenantAndReference(String tenantId, String reference, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select paymentOrder from PesapalPaymentOrder paymentOrder where paymentOrder.merchantReference = :reference")
    Optional<PesapalPaymentOrder> findByMerchantReferenceForUpdate(@Param("reference") String merchantReference);
}
