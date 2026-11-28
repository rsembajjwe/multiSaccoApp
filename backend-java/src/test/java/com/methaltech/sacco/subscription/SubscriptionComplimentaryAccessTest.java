package com.methaltech.sacco.subscription;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class SubscriptionComplimentaryAccessTest {

    @Test
    void activeSaccoRemainsActiveAndExtendsFromItsCurrentExpiry() {
        LocalDate existingExpiry = LocalDate.now().plusDays(20);
        Subscription subscription = subscription("active", existingExpiry);

        subscription.grantComplimentaryAccess(30);

        assertEquals("active", subscription.getStatus());
        assertEquals(existingExpiry.plusDays(30), subscription.getExpiry());
    }

    @Test
    void expiredSaccoReceivesTrialAccessFromToday() {
        Subscription subscription = subscription("expired", LocalDate.now().minusDays(2));

        subscription.grantComplimentaryAccess(30);

        assertEquals("trial", subscription.getStatus());
        assertEquals(LocalDate.now().plusDays(30), subscription.getExpiry());
    }

    private Subscription subscription(String status, LocalDate expiry) {
        return new Subscription(
                "subscription_one",
                "tenant_one",
                "standard",
                status,
                "INV-1",
                BigDecimal.valueOf(100000),
                BigDecimal.ZERO,
                10,
                10,
                BigDecimal.valueOf(10000),
                "tier_one",
                "Tier one",
                "Test subscription",
                expiry);
    }
}
