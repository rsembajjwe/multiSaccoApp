package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReceiptNumbersTest {

    @Test
    void transactionReceiptIsStableAndNeverDoublePrefixed() {
        assertEquals("RCT-GREE-TX-123", ReceiptNumbers.fromReference("GREE-TX-123"));
        assertEquals("RCT-GREE-TX-123", ReceiptNumbers.fromReference("RCT-GREE-TX-123"));
    }

    @Test
    void standaloneReceiptsAreTenantScopedAndNonRepeating() {
        String first = ReceiptNumbers.newStandalone("Green Valley", "dues");
        String second = ReceiptNumbers.newStandalone("Green Valley", "dues");

        assertTrue(first.matches("RCT-GREENVALLEY-DUES-[A-F0-9]{12}"));
        assertNotEquals(first, second);
    }
}
