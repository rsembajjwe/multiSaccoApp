package com.methaltech.sacco.accounting;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface AssetLifecycleEventRepository extends JpaRepository<AssetLifecycleEvent, String> {
    java.util.Optional<AssetLifecycleEvent> findByTenantIdAndIdempotencyKey(String tenantId, String idempotencyKey);
    java.util.Optional<AssetLifecycleEvent> findTopByAssetIdAndTenantIdOrderByEffectiveDateDescCreatedAtDesc(String assetId, String tenantId);
    List<AssetLifecycleEvent> findByAssetIdAndTenantIdOrderByEffectiveDateDescCreatedAtDesc(String assetId, String tenantId);
    List<AssetLifecycleEvent> findByTenantIdOrderByEffectiveDateAscCreatedAtAsc(String tenantId);
    List<AssetLifecycleEvent> findAllByOrderByTenantIdAscEffectiveDateAscCreatedAtAsc();
}
