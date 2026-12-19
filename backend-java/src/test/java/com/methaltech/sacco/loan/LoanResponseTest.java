package com.methaltech.sacco.loan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class LoanResponseTest {

    @Test
    void exposesShortApplicationNumberWithoutReplacingInternalId() {
        Loan loan = new Loan(
                "loan_006dd9ab-f709-4c2f-bd89-5e8edbd51a2b",
                "tenant_green",
                "member_green_amina",
                "General Loan",
                new BigDecimal("100000"),
                35,
                12,
                "Working capital",
                "cash",
                "member_green_amina");

        LoanResponse response = LoanResponse.from(loan);

        assertEquals("loan_006dd9ab-f709-4c2f-bd89-5e8edbd51a2b", response.id());
        assertEquals("LN-006DD51A2B", response.applicationNo());
    }
}
