package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class TreasuryCashEntryResponseTest {

    @Test
    void hidesInternalLoanIdBehindShortDisplayCode() {
        TreasuryCashEntry entry = new TreasuryCashEntry(
                "cash_1",
                "tenant_green",
                "out",
                "loan_disbursement",
                new BigDecimal("100000"),
                "loan_006dd9ab-f709-4c2f-bd89-5e8edbd51a2b",
                "Cash loan disbursement",
                "member_green_amina",
                LocalDate.of(2026, 12, 19),
                "user_green_treasurer");

        TreasuryCashEntryResponse response = TreasuryCashEntryResponse.from(entry);

        assertEquals("LN-006DD51A2B", response.reference());
        assertEquals("loan_006dd9ab-f709-4c2f-bd89-5e8edbd51a2b", entry.getReference());
    }

    @Test
    void keepsOtherFinancialReferencesUnchanged() {
        TreasuryCashEntry entry = new TreasuryCashEntry(
                "cash_2",
                "tenant_green",
                "in",
                "collection",
                new BigDecimal("5000"),
                "LR-7K4M2P9Q6T",
                "Cash loan repayment",
                "member_green_amina",
                LocalDate.of(2026, 12, 19),
                "user_green_treasurer");

        assertEquals("LR-7K4M2P9Q6T", TreasuryCashEntryResponse.from(entry).reference());
    }
}
