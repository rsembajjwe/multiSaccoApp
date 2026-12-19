package com.methaltech.sacco.accounting;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class RelworxWebhookSignatureTest {
    private static final String URL = "https://globalntereka.com/api/v1/integrations/mobile-money/relworx/webhook?tenantId=tenant_hoima";
    private static final String HEADER = "t=1700000000,v=046a10b76af79fdbc7037ad598fa02f2e42c6483b8c49313f34d6cef4a448b54";
    private static final Instant NOW = Instant.ofEpochSecond(1700000010);

    @Test
    void bindsSignatureToTenantUrlReferencesAndStatus() {
        assertTrue(valid(URL, "reference0001", "success", NOW));
        assertFalse(valid(URL.replace("tenant_hoima", "tenant_other"), "reference0001", "success", NOW));
        assertFalse(valid(URL, "reference0002", "success", NOW));
        assertFalse(valid(URL, "reference0001", "failed", NOW));
    }

    @Test
    void rejectsExpiredSignature() {
        assertFalse(valid(URL, "reference0001", "success", NOW.plusSeconds(901)));
    }

    private boolean valid(String url, String reference, String status, Instant now) {
        return RelworxWebhookSignature.valid(HEADER, "test-webhook-key", url, reference, "provider0001", status, now);
    }
}
