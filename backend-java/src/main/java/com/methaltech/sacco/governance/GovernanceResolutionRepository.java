package com.methaltech.sacco.governance;

import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface GovernanceResolutionRepository extends JpaRepository<GovernanceResolution, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GovernanceResolution> findByIdAndTenantIdAndMeetingId(String id, String tenantId, String meetingId);

    List<GovernanceResolution> findByMeetingIdOrderByCreatedAtDesc(String meetingId);
    List<GovernanceResolution> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    long countByTenantIdAndStatusNot(String tenantId, String status);
}
