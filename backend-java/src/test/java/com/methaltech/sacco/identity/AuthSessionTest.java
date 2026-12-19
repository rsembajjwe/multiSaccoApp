package com.methaltech.sacco.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class AuthSessionTest {

    @Test
    void storesScopedDeviceMetadata() {
        Instant expiresAt = Instant.now().plusSeconds(3600);
        AuthSession session = new AuthSession(
                "session_1", "user_1", "tenant_1", "hash", expiresAt,
                "127.0.0.1", "Dio", "Samsung Galaxy A15", "android");

        assertEquals("session_1", session.getId());
        assertEquals("user_1", session.getUserId());
        assertEquals("tenant_1", session.getTenantId());
        assertEquals("Samsung Galaxy A15", session.getDeviceLabel());
        assertEquals("android", session.getPlatform());
        assertNotNull(session.getCreatedAt());
    }
}
