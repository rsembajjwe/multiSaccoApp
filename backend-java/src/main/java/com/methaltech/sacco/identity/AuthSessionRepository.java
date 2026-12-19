package com.methaltech.sacco.identity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface AuthSessionRepository extends JpaRepository<AuthSession, String> {
    Optional<AuthSession> findByTokenHashAndRevokedAtIsNullAndExpiresAtAfter(String tokenHash, Instant now);
    List<AuthSession> findByUserIdAndRevokedAtIsNull(String userId);
    List<AuthSession> findByTenantIdAndUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
            String tenantId, String userId, Instant now);
    Optional<AuthSession> findByIdAndTenantIdAndUserIdAndRevokedAtIsNullAndExpiresAtAfter(
            String id, String tenantId, String userId, Instant now);

    // Housekeeping: remove sessions that expired before the given cutoff.
    long deleteByExpiresAtBefore(Instant cutoff);
}
