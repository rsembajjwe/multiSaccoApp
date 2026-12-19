package com.methaltech.sacco.finance;

import static com.methaltech.sacco.finance.FinancialSetupProgress.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;

class FinancialProductSetupServiceTest {

    private final FinancialProductSetupConfirmationRepository confirmationRepository =
            mock(FinancialProductSetupConfirmationRepository.class);
    private final FinancialSetupProgress progress = mock(FinancialSetupProgress.class);
    private final FinancialProductSetupService service =
            new FinancialProductSetupService(confirmationRepository, progress);

    @Test
    void confirmsWhenAllRequiredStepsAreComplete() {
        when(progress.savedSteps("tenant_one")).thenReturn(List.of(
                FUND_SOURCES, WITHDRAWAL_FEES, WITHDRAWAL_WINDOW, LOAN_CHARGE));

        service.confirm("tenant_one", "chairperson_one");

        verify(confirmationRepository).save(any(FinancialProductSetupConfirmation.class));
    }

    @Test
    void productCreationIsNotAFirstTimeSetupRequirement() {
        when(progress.savedSteps("tenant_one")).thenReturn(List.of(
                FUND_SOURCES, WITHDRAWAL_FEES, WITHDRAWAL_WINDOW, LOAN_CHARGE));

        assertEquals(List.of(), service.status("tenant_one").missingSteps());
    }

    @Test
    void reportsFirstIncompletePolicyWhenProductsAndEarlierStepsAreSaved() {
        when(progress.savedSteps("tenant_one")).thenReturn(List.of(FUND_SOURCES, WITHDRAWAL_FEES));

        assertEquals(List.of(WITHDRAWAL_WINDOW, LOAN_CHARGE), service.status("tenant_one").missingSteps());
        assertThrows(IllegalStateException.class,
                () -> service.confirm("tenant_one", "chairperson_one"));
    }

    @Test
    void previouslyConfirmedSaccoDoesNotNeedNewSetupRecords() {
        when(confirmationRepository.existsById("tenant_one")).thenReturn(true);

        service.confirm("tenant_one", "chairperson_one");

        verify(progress).lockTenant("tenant_one");
    }

    @Test
    void settingsStatusStillShowsUnverifiedPoliciesForPreviouslyConfirmedSacco() {
        when(confirmationRepository.existsById("tenant_one")).thenReturn(true);
        when(progress.savedSteps("tenant_one")).thenReturn(List.of(FUND_SOURCES, WITHDRAWAL_FEES, LOAN_CHARGE));

        assertEquals(new FinancialProductSetupService.SetupStatus(true, List.of(WITHDRAWAL_WINDOW)),
                service.status("tenant_one"));
    }
}
