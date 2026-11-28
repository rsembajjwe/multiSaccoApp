package com.methaltech.sacco.subscription;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PesapalPaymentOrderRepository extends JpaRepository<PesapalPaymentOrder, String> {
    Optional<PesapalPaymentOrder> findByIdempotencyKey(String idempotencyKey);
    Optional<PesapalPaymentOrder> findByMerchantReference(String merchantReference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select paymentOrder from PesapalPaymentOrder paymentOrder where paymentOrder.merchantReference = :reference")
    Optional<PesapalPaymentOrder> findByMerchantReferenceForUpdate(@Param("reference") String merchantReference);
}
