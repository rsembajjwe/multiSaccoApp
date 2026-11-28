package com.methaltech.sacco.accounting;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface AssetRepository extends JpaRepository<Asset, String> {
    List<Asset> findAllByOrderByTenantIdAscPurchaseDateDescCreatedAtDesc();
    List<Asset> findByTenantIdOrderByPurchaseDateDescCreatedAtDesc(String tenantId);
    boolean existsByTenantIdAndReferenceIgnoreCase(String tenantId, String reference);
    long countByTenantId(String tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select asset from Asset asset where asset.id = :id")
    Optional<Asset> findByIdForUpdate(@Param("id") String id);
}
