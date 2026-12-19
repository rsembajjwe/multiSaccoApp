package com.methaltech.sacco.member;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class MemberSessionTest {

    @Test
    void exposesScopedSessionMetadataAndCanBeRevoked() {
        Instant expiresAt = Instant.now().plusSeconds(3600);
        MemberSession session = new MemberSession(
                "member_session_1", "member_1", "tenant_1", "hash", expiresAt,
                "Samsung Galaxy A15", "android");

        assertEquals("member_session_1", session.getId());
        assertEquals("member_1", session.getMemberId());
        assertEquals("tenant_1", session.getTenantId());
        assertEquals(expiresAt, session.getExpiresAt());
        assertNotNull(session.getCreatedAt());
        assertEquals("Samsung Galaxy A15", session.getDeviceLabel());
        assertEquals("android", session.getPlatform());

        session.revoke();
    }
}
