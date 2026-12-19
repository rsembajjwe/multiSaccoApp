package com.methaltech.sacco.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "auth_sessions")
class AuthSession {

    @Id
    private String id;

    @Column(name = "user_id")
    private String userId;

    @Column(name = "tenant_id")
    private String tenantId;

    @Column(name = "token_hash")
    private String tokenHash;

    @Column(name = "ip_address")
    private String ipAddress;

    @Column(name = "user_agent")
    private String userAgent;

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

    protected AuthSession() {
    }

    AuthSession(String id, String userId, String tenantId, String tokenHash, Instant expiresAt) {
        this(id, userId, tenantId, tokenHash, expiresAt, null, null);
    }

    AuthSession(String id, String userId, String tenantId, String tokenHash, Instant expiresAt, String ipAddress, String userAgent) {
        this(id, userId, tenantId, tokenHash, expiresAt, ipAddress, userAgent, "Unknown device", "unknown");
    }

    AuthSession(String id, String userId, String tenantId, String tokenHash, Instant expiresAt,
            String ipAddress, String userAgent, String deviceLabel, String platform) {
        this.id = id;
        this.userId = userId;
        this.tenantId = tenantId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
        this.createdAt = Instant.now();
        this.deviceLabel = deviceLabel;
        this.platform = platform;
    }

    String getId() {
        return id;
    }

    String getUserId() {
        return userId;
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

    String getIpAddress() {
        return ipAddress;
    }

    String getUserAgent() {
        return userAgent;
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
