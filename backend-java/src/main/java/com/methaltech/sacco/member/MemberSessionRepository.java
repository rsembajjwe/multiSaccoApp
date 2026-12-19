package com.methaltech.sacco.member;

import java.time.Instant;
import java.util.Optional;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface MemberSessionRepository extends JpaRepository<MemberSession, String> {
    Optional<MemberSession> findByTokenHashAndRevokedAtIsNullAndExpiresAtAfter(String tokenHash, Instant now);

    List<MemberSession> findByTenantIdAndMemberIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
            String tenantId, String memberId, Instant now);

    Optional<MemberSession> findByIdAndTenantIdAndMemberIdAndRevokedAtIsNullAndExpiresAtAfter(
            String id, String tenantId, String memberId, Instant now);
}
