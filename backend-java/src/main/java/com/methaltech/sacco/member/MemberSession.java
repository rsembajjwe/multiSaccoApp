package com.methaltech.sacco.member;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "member_sessions")
class MemberSession {

    @Id
    private String id;

    @Column(name = "member_id")
    private String memberId;

    @Column(name = "tenant_id")
    private String tenantId;

    @Column(name = "token_hash")
    private String tokenHash;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "device_label", length = 80)
    private String deviceLabel;

    @Column(length = 20)
    private String platform;

    protected MemberSession() {
    }

    MemberSession(String id, String memberId, String tenantId, String tokenHash, Instant expiresAt) {
        this(id, memberId, tenantId, tokenHash, expiresAt, "Unknown device", "unknown");
    }

    MemberSession(String id, String memberId, String tenantId, String tokenHash, Instant expiresAt,
            String deviceLabel, String platform) {
        this.id = id;
        this.memberId = memberId;
        this.tenantId = tenantId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.createdAt = Instant.now();
        this.deviceLabel = deviceLabel;
        this.platform = platform;
    }

    String getId() {
        return id;
    }

    String getMemberId() {
        return memberId;
    }

    String getTenantId() {
        return tenantId;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    String getDeviceLabel() {
        return deviceLabel;
    }

    String getPlatform() {
        return platform;
    }

    void extendTo(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    void revoke() {
        this.revokedAt = Instant.now();
    }
}
