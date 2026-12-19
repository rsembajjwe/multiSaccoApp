package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReferenceNumbersTest {

    @Test
    void createsCompactTypedReferencesWithoutAmbiguousCharacters() {
        String first = ReferenceNumbers.newShortReference("lr");
        String second = ReferenceNumbers.newShortReference("LR");

        assertTrue(first.matches("LR-" + ReferenceNumbers.SHORT_TOKEN_PATTERN));
        assertNotEquals(first, second);
        assertFalse(first.substring(3).matches(".*[01ILO].*"));
    }

    @Test
    void derivesStableShortLoanCodeFromInternalUuid() {
        String internalId = "loan_006dd9ab-f709-4c2f-bd89-5e8edbd51a2b";

        assertEquals("LN-006DD51A2B", ReferenceNumbers.loanCode(internalId));
        assertEquals("LN-006DD51A2B", ReferenceNumbers.loanCode(internalId));
        assertEquals("LN-GREENMINA1", ReferenceNumbers.loanCode("loan_green_amina_1"));
    }

    @Test
    void acceptsNewAndLegacySplitCashReferences() {
        assertTrue(ReferenceNumbers.isSplitCashReference("SPL-7K4M2P9Q6T"));
        assertTrue(ReferenceNumbers.isSplitCashReference("SPLIT-A1B2C3D4E5F60708"));
        assertFalse(ReferenceNumbers.isSplitCashReference("SPL-TOO-SHORT"));
    }

    @Test
    void rejectsUnsafePrefixes() {
        assertThrows(IllegalArgumentException.class,
                () -> ReferenceNumbers.newShortReference("LR-OTHER"));
    }
}
