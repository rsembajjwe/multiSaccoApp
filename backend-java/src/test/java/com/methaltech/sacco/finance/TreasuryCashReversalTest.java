package com.methaltech.sacco.finance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.methaltech.sacco.identity.AuditService;
import com.methaltech.sacco.identity.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class TreasuryCashReversalTest {
    private final TreasuryCashEntryRepository entries = mock(TreasuryCashEntryRepository.class);
    private final TreasuryCashPostingService cash = new TreasuryCashPostingService(entries, mock(AuditService.class));
    private final User treasurer = mock(User.class);

    @Test
    void withdrawalReversalRecordsOnlyTheOriginalCashPayout() {
        var payout = new BigDecimal("75.00");
        var original = new FinancialTransaction("tx", "tenant", "branch", "member",
                "withdrawal", "cash", payout, "REF", "", "treasurer");
        original.recordWithdrawalAuthorization("FORM", new BigDecimal("5.00"));
        var reversal = FinancialTransaction.reversalOf(original, "rev", "REF-REV", "Incorrect payout", "treasurer");
        when(entries.findByTenantIdAndMemberIdAndReferenceAndPurpose("tenant", "member", "REF", "member_payout"))
                .thenReturn(List.of(new TreasuryCashEntry("cash", "tenant", "out", "member_payout", payout,
                        "REF", "", "member", LocalDate.now(), "treasurer")));
        when(entries.save(any(TreasuryCashEntry.class))).thenAnswer(call -> call.getArgument(0));
        when(treasurer.getId()).thenReturn("treasurer");

        assertTrue(cash.recordTransactionReversal(original, reversal, treasurer, ""));

        var captured = ArgumentCaptor.forClass(TreasuryCashEntry.class);
        verify(entries).save(captured.capture());
        assertEquals("in", captured.getValue().getDirection());
        assertEquals(payout, captured.getValue().getAmount());
        assertEquals("REF-REV", captured.getValue().getReference());
    }

    @Test
    void legacyTransactionWithoutCashEntryDoesNotInventCashMovement() {
        var original = new FinancialTransaction("tx", "tenant", "branch", "member",
                "savings_deposit", "cash", BigDecimal.TEN, "REF", "", "treasurer");
        var reversal = FinancialTransaction.reversalOf(original, "rev", "REF-REV", "Incorrect deposit", "treasurer");

        assertFalse(cash.recordTransactionReversal(original, reversal, treasurer, ""));

        verify(entries, never()).save(any());
    }

    @Test
    void scheduledShareReversalRequiresAndCorrectsItsOriginalCashEntry() {
        when(entries.findByTenantIdAndMemberIdAndReferenceAndPurpose(
                "tenant", "member", "SPLIT-REF-S2", "collection"))
                .thenReturn(List.of(new TreasuryCashEntry(
                        "cash", "tenant", "in", "collection", new BigDecimal("5000.00"),
                        "SPLIT-REF-S2", "Scheduled share", "member", LocalDate.now(), "treasurer")));
        when(entries.save(any(TreasuryCashEntry.class))).thenAnswer(call -> call.getArgument(0));
        when(treasurer.getId()).thenReturn("treasurer");

        assertTrue(cash.recordCollectionReversal(
                "tenant", "member", "SPLIT-REF-S2", "SPLIT-REF-S2-REV", treasurer, ""));
        var captured = ArgumentCaptor.forClass(TreasuryCashEntry.class);
        verify(entries).save(captured.capture());
        assertEquals("out", captured.getValue().getDirection());
        assertEquals("transaction_reversal", captured.getValue().getPurpose());
        assertEquals("SPLIT-REF-S2-REV", captured.getValue().getReference());
    }

    @Test
    void scheduledShareReversalFailsClosedWhenTheCashEntryIsMissing() {
        assertFalse(cash.recordCollectionReversal(
                "tenant", "member", "SPLIT-REF-S2", "SPLIT-REF-S2-REV", treasurer, ""));
        verify(entries, never()).save(any());
    }
}
