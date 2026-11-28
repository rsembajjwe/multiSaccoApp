package com.methaltech.sacco.subscription;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PesapalMemberPurchaseOrderRepository extends JpaRepository<PesapalMemberPurchaseOrder, String> {
    Optional<PesapalMemberPurchaseOrder> findByIdempotencyKey(String key);
    Optional<PesapalMemberPurchaseOrder> findByMerchantReference(String reference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PesapalMemberPurchaseOrder o where o.merchantReference = :reference")
    Optional<PesapalMemberPurchaseOrder> findByMerchantReferenceForUpdate(@Param("reference") String reference);
}
